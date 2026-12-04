package com.twincheck.statecompat;

import com.fasterxml.jackson.databind.JsonNode;
import com.twincheck.app.RunningApp;
import com.twincheck.config.RunnerConfig;
import com.twincheck.db.RedisFixture;
import com.twincheck.scenario.HttpCaller;
import com.twincheck.scenario.JsonPointerResolver;
import com.twincheck.scenario.RecordedExchange;
import com.twincheck.scenario.Scenario;
import com.twincheck.scenario.TemplateRenderer;
import org.springframework.stereotype.Component;
import redis.clients.jedis.Jedis;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public final class StateCompatibilityExecutor {
    private final HttpCaller caller;
    private final TemplateRenderer renderer;
    private final JsonPointerResolver resolver;

    public StateCompatibilityExecutor(HttpCaller caller, TemplateRenderer renderer, JsonPointerResolver resolver) {
        this.caller = caller;
        this.renderer = renderer;
        this.resolver = resolver;
    }

    public List<StateCompatibilityReport.Entry> execute(Scenario scenario, RunningApp oldApp, RunningApp newApp,
                                                        RunnerConfig config, RedisFixture redis) {
        boolean hasWriterReader = scenario.getSteps().stream()
                .anyMatch(s -> "writer".equals(s.getTarget()) || "reader".equals(s.getTarget()));
        if (hasWriterReader) {
            return executeWriterReaderScenario(scenario, oldApp, newApp, config, redis);
        }
        return executeExplicitScenario(scenario, oldApp, newApp, config, redis);
    }

    private List<StateCompatibilityReport.Entry> executeWriterReaderScenario(Scenario scenario, RunningApp oldApp,
                                                                             RunningApp newApp, RunnerConfig config,
                                                                             RedisFixture redis) {
        DirectionResult controlOld = runDirection(scenario, oldApp, newApp, config, redis, "old", "old");
        DirectionResult controlNew = runDirection(scenario, oldApp, newApp, config, redis, "new", "new");
        DirectionResult forward = runDirection(scenario, oldApp, newApp, config, redis, "old", "new");
        DirectionResult reverse = runDirection(scenario, oldApp, newApp, config, redis, "new", "old");

        List<StateCompatibilityReport.Entry> entries = new ArrayList<>();
        entries.add(toEntry(scenario, "OLD_WRITES_NEW_READS", "old", "new", forward, controlOld));
        entries.add(toEntry(scenario, "NEW_WRITES_OLD_READS", "new", "old", reverse, controlNew));
        return entries;
    }

    private List<StateCompatibilityReport.Entry> executeExplicitScenario(Scenario scenario, RunningApp oldApp,
                                                                         RunningApp newApp, RunnerConfig config,
                                                                         RedisFixture redis) {
        String writer = inferWriter(scenario);
        String reader = inferReader(scenario);
        String direction = "old".equals(writer) && "new".equals(reader) ? "OLD_WRITES_NEW_READS"
                : "new".equals(writer) && "old".equals(reader) ? "NEW_WRITES_OLD_READS"
                : "EXPLICIT";

        DirectionResult control = runDirection(scenario, oldApp, newApp, config, redis, writer, writer);
        DirectionResult cross = runExplicitDirection(scenario, oldApp, newApp, config, redis);

        StateCompatibilityReport.Entry entry = toEntry(scenario, direction, writer, reader, cross, control);
        // For explicit same-direction scenarios, control is same as cross; mark appropriately.
        if (writer.equals(reader)) {
            entry.setControl(null);
            entry.setDirection("SAME_VERSION_" + writer.toUpperCase());
        }
        return List.of(entry);
    }

    private StateCompatibilityReport.Entry toEntry(Scenario scenario, String direction, String writer, String reader,
                                                  DirectionResult cross, DirectionResult control) {
        StateCompatibilityReport.Entry entry = new StateCompatibilityReport.Entry();
        entry.setScenario(scenario.getName());
        entry.setStateType(scenario.getStateType() == null ? "redis-state" : scenario.getStateType());
        entry.setDirection(direction);
        entry.setWriterVersion(writer);
        entry.setReaderVersion(reader);
        entry.setSteps(cross.steps);
        entry.setObservations(cross.observations);
        entry.setDifferences(cross.differences);
        entry.setEvidence(cross.evidence);

        StateCompatibilityReport.ControlOutcome controlOutcome = new StateCompatibilityReport.ControlOutcome();
        controlOutcome.setDirection("SAME_VERSION_" + writer.toUpperCase());
        controlOutcome.setVerdict(control.verdict);
        controlOutcome.setReasonCodes(control.reasonCodes);
        controlOutcome.setDetail(control.detail);
        entry.setControl(controlOutcome);

        if ("FAIL".equals(control.verdict)) {
            entry.setVerdict("INCONCLUSIVE");
            List<String> codes = new ArrayList<>(List.of("CONTROL_TEST_FAILED"));
            codes.addAll(cross.reasonCodes);
            entry.setReasonCodes(codes);
            entry.setDetail("Control test failed for writer version '" + writer + "'; cross-version result is inconclusive. "
                    + control.detail + (cross.detail == null ? "" : " Cross-version evidence: " + cross.detail));
        } else {
            entry.setVerdict(cross.verdict);
            entry.setReasonCodes(cross.reasonCodes);
            entry.setDetail(cross.detail);
        }
        return entry;
    }

    private DirectionResult runDirection(Scenario scenario, RunningApp oldApp, RunningApp newApp,
                                         RunnerConfig config, RedisFixture redis,
                                         String writerRole, String readerRole) {
        redis.reset();
        Map<String, String> variables = new HashMap<>();
        List<StateCompatibilityReport.StepEvidence> steps = new ArrayList<>();
        List<String> differences = new ArrayList<>();
        List<String> evidence = new ArrayList<>();
        List<String> reasonCodes = new ArrayList<>();
        java.net.CookieManager oldCookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        java.net.CookieManager newCookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);

        RunningApp writerApp = "old".equals(writerRole) ? oldApp : newApp;
        RunningApp readerApp = "old".equals(readerRole) ? oldApp : newApp;

        boolean ok = true;
        String detail = null;

        for (Scenario.ScenarioStep step : scenario.getSteps()) {
            String logicalTarget = step.getTarget() == null ? "writer" : step.getTarget().toLowerCase();
            String resolvedTarget = resolveTarget(logicalTarget, writerRole, readerRole);
            RunningApp app = "old".equals(resolvedTarget) ? oldApp : newApp;
            java.net.CookieHandler cookies = "old".equals(resolvedTarget) ? oldCookies : newCookies;
            RecordedExchange exchange = executeStep(step, app, variables, config, cookies);
            boolean stepOk = exchange.status() < 400;
            if (!stepOk) ok = false;
            steps.add(stepEvidence(step, resolvedTarget, exchange, stepOk, null));
            try {
                capture(step, exchange, variables);
            } catch (RuntimeException e) {
                ok = false;
                reasonCodes.add("MISSING_STATE");
                String msg = "Capture failed at step '" + step.getName() + "': " + e.getMessage();
                differences.add(msg);
                detail = detail == null ? msg : detail + "; " + msg;
                steps.get(steps.size() - 1).setOutcome("FAIL");
                steps.get(steps.size() - 1).setDetail(e.getMessage());
            }
            if (exchange.status() >= 500) {
                reasonCodes.add("DESERIALIZATION_ERROR");
            }
        }

        List<StateCompatibilityReport.StateObservation> observations = observeRedis(redis, scenario, writerRole, readerRole, config);
        for (StateCompatibilityReport.StateObservation obs : observations) {
            if ("MISSING".equals(obs.getStatus())) {
                ok = false;
                if (!reasonCodes.contains("MISSING_STATE")) reasonCodes.add("MISSING_STATE");
                differences.add("Missing Redis key: " + obs.getKey());
            }
            if ("UNREADABLE".equals(obs.getStatus())) {
                ok = false;
                if (!reasonCodes.contains("DESERIALIZATION_ERROR")) reasonCodes.add("DESERIALIZATION_ERROR");
                differences.add("Unreadable Redis key: " + obs.getKey());
            }
        }

        // TTL tolerance check
        checkTtlTolerance(observations, config, differences, reasonCodes);

        if (detail == null && !differences.isEmpty()) {
            detail = String.join(" | ", differences);
        }
        if (detail == null) {
            detail = ok ? "All targeted steps succeeded and observed state was readable." : "State compatibility check failed.";
        }

        String verdict = ok ? "PASS" : "FAIL";
        if (!ok && reasonCodes.isEmpty()) reasonCodes.add("FORMAT_MISMATCH");
        boolean onlyAmbiguousTtl = !ok && !reasonCodes.isEmpty()
                && reasonCodes.stream().allMatch("TTL_MISMATCH"::equals)
                && observations.stream().anyMatch(o -> "true".equals(o.getMetadata().get("ttlAmbiguous")));
        if (onlyAmbiguousTtl) {
            verdict = "INCONCLUSIVE";
        }
        DirectionResult result = new DirectionResult();
        result.verdict = verdict;
        result.reasonCodes = dedupe(reasonCodes);
        result.detail = detail;
        result.steps = steps;
        result.observations = observations;
        result.differences = differences;
        result.evidence = evidence;
        return result;
    }

    private DirectionResult runExplicitDirection(Scenario scenario, RunningApp oldApp, RunningApp newApp,
                                                RunnerConfig config, RedisFixture redis) {
        redis.reset();
        Map<String, String> variables = new HashMap<>();
        List<StateCompatibilityReport.StepEvidence> steps = new ArrayList<>();
        List<String> differences = new ArrayList<>();
        List<String> evidence = new ArrayList<>();
        List<String> reasonCodes = new ArrayList<>();
        java.net.CookieManager oldCookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        java.net.CookieManager newCookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        boolean ok = true;
        String detail = null;

        for (Scenario.ScenarioStep step : scenario.getSteps()) {
            String target = step.getTarget() == null ? "old" : step.getTarget().toLowerCase();
            RunningApp app = "old".equals(target) ? oldApp : newApp;
            java.net.CookieHandler cookies = "old".equals(target) ? oldCookies : newCookies;
            RecordedExchange exchange = executeStep(step, app, variables, config, cookies);
            boolean stepOk = exchange.status() < 400;
            if (!stepOk) ok = false;
            steps.add(stepEvidence(step, target, exchange, stepOk, null));
            try {
                capture(step, exchange, variables);
            } catch (RuntimeException e) {
                ok = false;
                if (!reasonCodes.contains("MISSING_STATE")) reasonCodes.add("MISSING_STATE");
                String msg = "Capture failed at step '" + step.getName() + "': " + e.getMessage();
                differences.add(msg);
                detail = detail == null ? msg : detail + "; " + msg;
                steps.get(steps.size() - 1).setOutcome("FAIL");
                steps.get(steps.size() - 1).setDetail(e.getMessage());
            }
            if (exchange.status() >= 500) {
                if (!reasonCodes.contains("DESERIALIZATION_ERROR")) reasonCodes.add("DESERIALIZATION_ERROR");
            }
        }

        String writer = inferWriter(scenario);
        String reader = inferReader(scenario);
        List<StateCompatibilityReport.StateObservation> observations = observeRedis(redis, scenario, writer, reader, config);
        for (StateCompatibilityReport.StateObservation obs : observations) {
            if ("MISSING".equals(obs.getStatus())) { ok = false; if (!reasonCodes.contains("MISSING_STATE")) reasonCodes.add("MISSING_STATE"); }
            if ("UNREADABLE".equals(obs.getStatus())) { ok = false; if (!reasonCodes.contains("DESERIALIZATION_ERROR")) reasonCodes.add("DESERIALIZATION_ERROR"); }
        }
        checkTtlTolerance(observations, config, differences, reasonCodes);
        if (detail == null && !differences.isEmpty()) detail = String.join(" | ", differences);
        if (detail == null) detail = ok ? "Explicit targeted scenario succeeded." : "Explicit targeted scenario failed.";
        String verdict = ok ? "PASS" : "FAIL";
        if (!ok && reasonCodes.isEmpty()) reasonCodes.add("FORMAT_MISMATCH");
        boolean onlyAmbiguousTtl = !ok && !reasonCodes.isEmpty()
                && reasonCodes.stream().allMatch("TTL_MISMATCH"::equals)
                && observations.stream().anyMatch(o -> "true".equals(o.getMetadata().get("ttlAmbiguous")));
        if (onlyAmbiguousTtl) verdict = "INCONCLUSIVE";
        DirectionResult result = new DirectionResult();
        result.verdict = verdict;
        result.reasonCodes = dedupe(reasonCodes);
        result.detail = detail;
        result.steps = steps;
        result.observations = observations;
        result.differences = differences;
        result.evidence = evidence;
        return result;
    }

    private RecordedExchange executeStep(Scenario.ScenarioStep step, RunningApp app, Map<String, String> variables,
                                         RunnerConfig config) {
        return executeStep(step, app, variables, config, null);
    }

    private RecordedExchange executeStep(Scenario.ScenarioStep step, RunningApp app, Map<String, String> variables,
                                         RunnerConfig config, java.net.CookieHandler cookieHandler) {
        Scenario.HttpRequestSpec request = step.getRequest();
        String path = renderer.render(request.getPath(), variables);
        Map<String, String> headers = new LinkedHashMap<>();
        request.getHeaders().forEach((k, v) -> headers.put(k, renderer.render(v, variables)));
        JsonNode body = renderer.render(caller.toJson(request.getBody()), variables);
        return caller.call(app, step.getName(), request.getMethod(), path, headers, body, config.getHttpTimeoutSeconds(), cookieHandler);
    }

    private void capture(Scenario.ScenarioStep step, RecordedExchange exchange, Map<String, String> variables) {
        for (Map.Entry<String, String> entry : step.getCaptures().entrySet()) {
            variables.put(entry.getKey(), resolveCapture(exchange, entry.getValue()));
        }
    }

    String resolveCapture(RecordedExchange exchange, String expression) {
        String expr = expression.trim();
        if (expr.regionMatches(true, 0, "header:", 0, "header:".length())) {
            String headerName = expr.substring("header:".length()).trim();
            List<String> values = exchange.responseHeaders().get(headerName);
            if (values == null || values.isEmpty()) throw new IllegalArgumentException("Captured header not found: " + headerName);
            return String.join(",", values);
        }
        if (expr.regionMatches(true, 0, "set-cookie:", 0, "set-cookie:".length())
                || expr.regionMatches(true, 0, "cookie:", 0, "cookie:".length())) {
            String prefix = expr.regionMatches(true, 0, "set-cookie:", 0, "set-cookie:".length()) ? "set-cookie:" : "cookie:";
            String cookieName = expr.substring(prefix.length()).trim();
            String value = extractSetCookie(exchange, cookieName);
            if (value == null) throw new IllegalArgumentException("Captured cookie not found: " + cookieName);
            return value;
        }
        if (expr.regionMatches(true, 0, "regex:", 0, "regex:".length())) {
            String pattern = expr.substring("regex:".length()).trim();
            String body = exchange.responseBody() == null ? "" : exchange.responseBody();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(pattern, java.util.regex.Pattern.DOTALL).matcher(body);
            if (!m.find()) throw new IllegalArgumentException("Regex capture did not match: " + pattern);
            return m.groupCount() >= 1 && m.group(1) != null ? m.group(1) : m.group(0);
        }
        return resolver.resolve(exchange.responseJson(), expr);
    }

    static String extractSetCookie(RecordedExchange exchange, String cookieName) {
        List<String> setCookies = exchange.responseHeaders().get("Set-Cookie");
        if (setCookies == null) return null;
        for (String header : setCookies) {
            if (header == null) continue;
            int semi = header.indexOf(';');
            String pair = semi >= 0 ? header.substring(0, semi) : header;
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String name = pair.substring(0, eq).trim();
            if (name.equalsIgnoreCase(cookieName)) return pair.substring(eq + 1).trim();
        }
        return null;
    }

    private List<StateCompatibilityReport.StateObservation> observeRedis(RedisFixture redis, Scenario scenario,
                                                                         String writerRole, String readerRole,
                                                                         RunnerConfig config) {
        List<StateCompatibilityReport.StateObservation> observations = new ArrayList<>();
        try (Jedis jedis = redis.jedis()) {
            Set<String> keys;
            if (scenario.getObservedKeys() != null && !scenario.getObservedKeys().isEmpty()) {
                keys = new java.util.LinkedHashSet<>(scenario.getObservedKeys());
            } else {
                keys = jedis.keys("*");
            }
            for (String key : keys) {
                if (key.startsWith("__twincheck:")) continue;
                StateCompatibilityReport.StateObservation obs = new StateCompatibilityReport.StateObservation();
                obs.setKey(key);
                obs.setWriterVersion(writerRole);
                obs.setReaderVersion(readerRole);
                try {
                    String type = jedis.type(key);
                    Long ttl = jedis.ttl(key);
                    byte[] raw = jedis.dump(key);
                    obs.setDataType(type);
                    obs.setTtlSeconds(ttl);
                    obs.setSizeBytes(raw == null ? null : (long) raw.length);
                    obs.setValueHash(raw == null ? null : sha256(raw));
                    obs.setStatus(raw == null ? "MISSING" : "PRESENT");
                    Map<String, String> meta = new LinkedHashMap<>();
                    meta.put("encoding", "redis-dump");
                    if (ttl != null && ttl >= 0) meta.put("expires", "true");
                    obs.setMetadata(meta);
                } catch (Exception e) {
                    obs.setStatus("UNREADABLE");
                    obs.setDetail("Redis observation failed: " + e.getClass().getSimpleName());
                }
                observations.add(obs);
            }
        } catch (Exception e) {
            StateCompatibilityReport.StateObservation obs = new StateCompatibilityReport.StateObservation();
            obs.setKey("*");
            obs.setWriterVersion(writerRole);
            obs.setReaderVersion(readerRole);
            obs.setStatus("UNREADABLE");
            obs.setDetail("Redis observation failed: " + e.getClass().getSimpleName());
            observations.add(obs);
        }
        return observations;
    }

    private void checkTtlTolerance(List<StateCompatibilityReport.StateObservation> observations, RunnerConfig config,
                                   List<String> differences, List<String> reasonCodes) {
        int tolerance = Math.max(0, config.getRedisTtlToleranceSeconds());
        for (StateCompatibilityReport.StateObservation obs : observations) {
            Long ttl = obs.getTtlSeconds();
            if (ttl == null) continue;
            if (ttl == -1) continue; // no expiry
            if (ttl == -2) {
                differences.add("TTL indicates missing/expired key during observation: " + obs.getKey());
                obs.getMetadata().put("ttlAmbiguous", "true");
                if (!reasonCodes.contains("TTL_MISMATCH")) reasonCodes.add("TTL_MISMATCH");
                continue;
            }
            if (ttl < -2) {
                differences.add("TTL anomaly for key " + obs.getKey() + ": " + ttl);
                if (!reasonCodes.contains("TTL_MISMATCH")) reasonCodes.add("TTL_MISMATCH");
                continue;
            }
            if (ttl <= tolerance) {
                obs.getMetadata().put("ttlWithinTolerance", "true");
                // Small timing differences within tolerance are acceptable.
            }
        }
    }

    private StateCompatibilityReport.StepEvidence stepEvidence(Scenario.ScenarioStep step, String target,
                                                               RecordedExchange exchange, boolean ok, String detail) {
        StateCompatibilityReport.StepEvidence e = new StateCompatibilityReport.StepEvidence();
        e.setName(step.getName());
        e.setTarget(target);
        e.setMethod(step.getRequest().getMethod());
        e.setPath(exchange.path());
        e.setStatus(exchange.status());
        e.setOutcome(ok ? "PASS" : "FAIL");
        e.setDetail(detail);
        return e;
    }

    private String resolveTarget(String logicalTarget, String writerRole, String readerRole) {
        return switch (logicalTarget) {
            case "writer" -> writerRole;
            case "reader" -> readerRole;
            case "old", "new" -> logicalTarget;
            default -> writerRole;
        };
    }

    private String inferWriter(Scenario scenario) {
        for (Scenario.ScenarioStep step : scenario.getSteps()) {
            if ("old".equals(step.getTarget())) return "old";
            if ("new".equals(step.getTarget())) return "new";
        }
        return "old";
    }

    private String inferReader(Scenario scenario) {
        for (int i = scenario.getSteps().size() - 1; i >= 0; i--) {
            String t = scenario.getSteps().get(i).getTarget();
            if ("old".equals(t)) return "old";
            if ("new".equals(t)) return "new";
        }
        return inferWriter(scenario);
    }

    private static List<String> dedupe(List<String> codes) {
        return new ArrayList<>(new java.util.LinkedHashSet<>(codes));
    }

    private static String sha256(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            return Base64.getEncoder().encodeToString(digest);
        } catch (Exception e) {
            return "<hash-unavailable>";
        }
    }

    private static final class DirectionResult {
        String verdict;
        List<String> reasonCodes = new ArrayList<>();
        String detail;
        List<StateCompatibilityReport.StepEvidence> steps = new ArrayList<>();
        List<StateCompatibilityReport.StateObservation> observations = new ArrayList<>();
        List<String> differences = new ArrayList<>();
        List<String> evidence = new ArrayList<>();
    }
}
