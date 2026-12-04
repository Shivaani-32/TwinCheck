package com.twincheck.scenario;

import com.fasterxml.jackson.databind.JsonNode;
import com.twincheck.app.RunningApp;
import com.twincheck.compare.Difference;
import com.twincheck.compare.IgnoredEvidence;
import com.twincheck.compare.NormalizationRules;
import com.twincheck.compare.ResponseComparator;
import com.twincheck.config.RunnerConfig;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Replays one scenario against both versions with the same resolved variables. */
@Component
public final class ScenarioExecutor {
    private final HttpCaller caller;
    private final TemplateRenderer renderer;
    private final JsonPointerResolver resolver;
    private final ResponseComparator comparator;

    public ScenarioExecutor(HttpCaller caller, TemplateRenderer renderer,
                            JsonPointerResolver resolver, ResponseComparator comparator) {
        this.caller = caller;
        this.renderer = renderer;
        this.resolver = resolver;
        this.comparator = comparator;
    }

    public ScenarioResult execute(Scenario scenario, RunningApp oldApp, RunningApp newApp,
                                  RunnerConfig config, NormalizationRules rules) {
        if (scenario.getConcurrency() > 1) {
            return executeConcurrent(scenario, oldApp, newApp, config, rules);
        }
        boolean hasTarget = scenario.getSteps().stream().anyMatch(s -> s.getTarget() != null && !s.getTarget().isBlank());
        if (hasTarget) {
            return executeTargeted(scenario, oldApp, newApp, config, rules);
        }
        Map<String, String> variables = new HashMap<>();
        List<StepResult> steps = new ArrayList<>();
        java.net.CookieManager oldCookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        java.net.CookieManager newCookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        for (Scenario.ScenarioStep step : scenario.getSteps()) {
            Scenario.HttpRequestSpec request = step.getRequest();
            String path = renderer.render(request.getPath(), variables);
            Map<String, String> headers = new LinkedHashMap<>();
            request.getHeaders().forEach((key, value) -> headers.put(key, renderer.render(value, variables)));
            JsonNode body = renderer.render(caller.toJson(request.getBody()), variables);

            RecordedExchange oldExchange = caller.call(oldApp, step.getName(), request.getMethod(),
                    path, headers, body, config.getHttpTimeoutSeconds(), oldCookies);
            RecordedExchange newExchange = caller.call(newApp, step.getName(), request.getMethod(),
                    path, headers, body, config.getHttpTimeoutSeconds(), newCookies);

            ResponseComparator.Comparison comparison = comparator.compare(
                    scenario.getName(), oldExchange, newExchange, rules);
            List<Difference> differences = new ArrayList<>(comparison.differences());
            capture(scenario.getName(), step, oldExchange, newExchange, variables, differences);

            steps.add(new StepResult(step.getName(), oldExchange, newExchange,
                    List.copyOf(differences), comparison.ignored()));
        }
        return new ScenarioResult(scenario.getName(), scenario.getDescription(), List.copyOf(steps));
    }

    public ScenarioResult executeTargeted(Scenario scenario, RunningApp oldApp, RunningApp newApp,
                                          RunnerConfig config, NormalizationRules rules) {
        Map<String, String> variables = new HashMap<>();
        List<StepResult> steps = new ArrayList<>();
        java.net.CookieManager oldCookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        java.net.CookieManager newCookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        for (Scenario.ScenarioStep step : scenario.getSteps()) {
            Scenario.HttpRequestSpec request = step.getRequest();
            String path = renderer.render(request.getPath(), variables);
            Map<String, String> headers = new LinkedHashMap<>();
            request.getHeaders().forEach((key, value) -> headers.put(key, renderer.render(value, variables)));
            JsonNode body = renderer.render(caller.toJson(request.getBody()), variables);
            String target = step.getTarget() == null ? "" : step.getTarget().toLowerCase();
            if ("old".equals(target) || "new".equals(target)) {
                RunningApp app = "old".equals(target) ? oldApp : newApp;
                java.net.CookieManager cookies = "old".equals(target) ? oldCookies : newCookies;
                RecordedExchange exchange = caller.call(app, step.getName(), request.getMethod(), path, headers, body, config.getHttpTimeoutSeconds(), cookies);
                RecordedExchange other = placeholderExchange(step.getName(), request.getMethod(), path, headers, body, "not executed (target=" + target + ")");
                RecordedExchange oldExchange = "old".equals(target) ? exchange : other;
                RecordedExchange newExchange = "new".equals(target) ? exchange : other;
                List<Difference> differences = new ArrayList<>();
                captureTargeted(step, exchange, variables, differences, scenario.getName());
                steps.add(new StepResult(step.getName(), oldExchange, newExchange, List.copyOf(differences), List.of()));
            } else {
                RecordedExchange oldExchange = caller.call(oldApp, step.getName(), request.getMethod(), path, headers, body, config.getHttpTimeoutSeconds(), oldCookies);
                RecordedExchange newExchange = caller.call(newApp, step.getName(), request.getMethod(), path, headers, body, config.getHttpTimeoutSeconds(), newCookies);
                ResponseComparator.Comparison comparison = comparator.compare(scenario.getName(), oldExchange, newExchange, rules);
                List<Difference> differences = new ArrayList<>(comparison.differences());
                capture(scenario.getName(), step, oldExchange, newExchange, variables, differences);
                steps.add(new StepResult(step.getName(), oldExchange, newExchange, List.copyOf(differences), comparison.ignored()));
            }
        }
        return new ScenarioResult(scenario.getName(), scenario.getDescription(), List.copyOf(steps));
    }

    private void captureTargeted(Scenario.ScenarioStep step, RecordedExchange exchange, Map<String, String> variables,
                                 List<Difference> differences, String scenarioName) {
        for (Map.Entry<String, String> entry : step.getCaptures().entrySet()) {
            String variable = entry.getKey();
            try {
                variables.put(variable, resolveCapture(exchange, entry.getValue()));
            } catch (RuntimeException e) {
                differences.add(new Difference(scenarioName + "/" + step.getName() + "/CAPTURE_MISMATCH/" + variable,
                        scenarioName, step.getName(), "CAPTURE_MISMATCH", "$." + variable,
                        "Capture failed: " + e.getMessage(), "<missing>", "<missing>", "MAJOR"));
            }
        }
    }

    private RecordedExchange placeholderExchange(String stepName, String method, String path,
                                                 Map<String, String> headers, JsonNode body, String bodyText) {
        return new RecordedExchange(stepName, method, path, headers, body == null ? "" : body.toString(),
                0, Map.of(), bodyText, 0);
    }

    private ScenarioResult executeConcurrent(Scenario scenario, RunningApp oldApp, RunningApp newApp,
                                             RunnerConfig config, NormalizationRules rules) {
        if (scenario.getSteps().isEmpty()) {
            return new ScenarioResult(scenario.getName(), scenario.getDescription(), List.of());
        }
        Scenario.ScenarioStep step = scenario.getSteps().get(0);
        Scenario.HttpRequestSpec request = step.getRequest();
        Map<String, String> variables = new HashMap<>();
        String path = renderer.render(request.getPath(), variables);
        Map<String, String> headers = new LinkedHashMap<>();
        request.getHeaders().forEach((key, value) -> headers.put(key, renderer.render(value, variables)));
        JsonNode body = renderer.render(caller.toJson(request.getBody()), variables);

        int concurrency = Math.max(1, scenario.getConcurrency());
        int iterations = Math.max(1, scenario.getIterations());
        List<StepResult> steps = new ArrayList<>();
        List<Integer> oldStatuses = new ArrayList<>();
        List<Integer> newStatuses = new ArrayList<>();
        java.net.CookieManager oldCookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        java.net.CookieManager newCookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);

        for (int iter = 0; iter < iterations; iter++) {
            List<RecordedExchange> oldBatch = runBatch(oldApp, step.getName(), request.getMethod(), path,
                    headers, body, config.getHttpTimeoutSeconds(), concurrency, iter, oldCookies);
            List<RecordedExchange> newBatch = runBatch(newApp, step.getName(), request.getMethod(), path,
                    headers, body, config.getHttpTimeoutSeconds(), concurrency, iter, newCookies);
            for (int i = 0; i < concurrency; i++) {
                RecordedExchange oldEx = oldBatch.get(i);
                RecordedExchange newEx = newBatch.get(i);
                oldStatuses.add(oldEx.status());
                newStatuses.add(newEx.status());
                // For concurrent scenarios, pairwise comparison is not meaningful due to interleaving.
                // We record evidence but report distribution differences at scenario level.
                steps.add(new StepResult(oldEx.stepName(), oldEx, newEx, List.of(), List.of()));
            }
        }

        List<Difference> differences = new ArrayList<>();
        String oldDist = distribution(oldStatuses);
        String newDist = distribution(newStatuses);
        if (!oldDist.equals(newDist)) {
            String id = scenario.getName() + "/CONCURRENT_DISTRIBUTION";
            differences.add(new Difference(id, scenario.getName(), step.getName(),
                    "CONCURRENT_DISTRIBUTION", "$", "Concurrent response status distribution differs",
                    oldDist, newDist, "MAJOR"));
        }
        // Attach scenario-level difference to first step for visibility
        if (!differences.isEmpty() && !steps.isEmpty()) {
            StepResult first = steps.get(0);
            List<Difference> merged = new ArrayList<>(first.differences());
            merged.addAll(differences);
            steps.set(0, new StepResult(first.name(), first.oldExchange(), first.newExchange(),
                    List.copyOf(merged), first.ignored()));
        }
        return new ScenarioResult(scenario.getName(), scenario.getDescription(), List.copyOf(steps));
    }

    private List<RecordedExchange> runBatch(RunningApp app, String stepName, String method, String path,
                                            Map<String, String> headers, JsonNode body, int timeoutSeconds,
                                            int concurrency, int iteration, java.net.CookieHandler cookieHandler) {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(concurrency);
        try {
            List<java.util.concurrent.Future<RecordedExchange>> futures = new ArrayList<>();
            for (int i = 0; i < concurrency; i++) {
                final int idx = i;
                String name = stepName + "#" + (iteration * concurrency + idx + 1);
                futures.add(pool.submit(() -> caller.call(app, name, method, path, headers, body, timeoutSeconds, cookieHandler)));
            }
            List<RecordedExchange> results = new ArrayList<>();
            for (java.util.concurrent.Future<RecordedExchange> future : futures) {
                try {
                    results.add(future.get(timeoutSeconds + 10L, java.util.concurrent.TimeUnit.SECONDS));
                } catch (Exception e) {
                    String name = stepName + "#" + (iteration * concurrency + results.size() + 1);
                    results.add(errorExchange(name, method, path, headers, body, e));
                }
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private RecordedExchange errorExchange(String name, String method, String path,
                                           Map<String, String> headers, JsonNode body, Exception e) {
        String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return new RecordedExchange(name, method, path, headers,
                body == null ? "" : body.toString(), 599, Map.of(), msg, 0);
    }

    private String distribution(List<Integer> statuses) {
        Map<Integer, Long> counts = new java.util.TreeMap<>();
        for (Integer status : statuses) {
            counts.merge(status, 1L, Long::sum);
        }
        StringBuilder sb = new StringBuilder();
        counts.forEach((status, count) -> {
            if (sb.length() > 0) sb.append(", ");
            sb.append(status).append("x").append(count);
        });
        sb.append(" (total=").append(statuses.size()).append(")");
        return sb.toString();
    }

    private void capture(String scenarioName, Scenario.ScenarioStep step, RecordedExchange oldExchange,
                         RecordedExchange newExchange, Map<String, String> variables,
                         List<Difference> differences) {
        for (Map.Entry<String, String> entry : step.getCaptures().entrySet()) {
            String variable = entry.getKey();
            String expression = entry.getValue();
            String oldValue = resolveCapture(oldExchange, expression);
            variables.put(variable, oldValue);
            String newValue;
            try {
                newValue = resolveCapture(newExchange, expression);
            } catch (RuntimeException e) {
                newValue = "<unavailable: " + e.getMessage() + ">";
            }
            if (!Objects.equals(oldValue, newValue)) {
                String id = scenarioName + "/" + step.getName() + "/CAPTURE_MISMATCH/" + variable;
                differences.add(new Difference(id, scenarioName, step.getName(), "CAPTURE_MISMATCH",
                        expression, "Captured variable differs between versions",
                        oldValue, newValue, "MAJOR"));
            }
        }
    }

    String resolveCapture(RecordedExchange exchange, String expression) {
        if (expression == null) {
            throw new IllegalArgumentException("Capture expression must not be null");
        }
        String expr = expression.trim();
        if (expr.regionMatches(true, 0, "header:", 0, "header:".length())) {
            String headerName = expr.substring("header:".length()).trim();
            List<String> values = exchange.responseHeaders().get(headerName);
            if (values == null || values.isEmpty()) {
                throw new IllegalArgumentException("Captured header not found: " + headerName);
            }
            return String.join(",", values);
        }
        if (expr.regionMatches(true, 0, "set-cookie:", 0, "set-cookie:".length())) {
            String cookieName = expr.substring("set-cookie:".length()).trim();
            String value = extractSetCookie(exchange, cookieName);
            if (value == null) {
                throw new IllegalArgumentException("Captured Set-Cookie not found: " + cookieName);
            }
            return value;
        }
        if (expr.regionMatches(true, 0, "cookie:", 0, "cookie:".length())) {
            String cookieName = expr.substring("cookie:".length()).trim();
            String value = extractSetCookie(exchange, cookieName);
            if (value == null) {
                throw new IllegalArgumentException("Captured cookie not found: " + cookieName);
            }
            return value;
        }
        if (expr.regionMatches(true, 0, "regex:", 0, "regex:".length())) {
            String pattern = expr.substring("regex:".length()).trim();
            String body = exchange.responseBody() == null ? "" : exchange.responseBody();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(pattern, java.util.regex.Pattern.DOTALL).matcher(body);
            if (!m.find()) {
                throw new IllegalArgumentException("Regex capture did not match: " + pattern);
            }
            return m.groupCount() >= 1 && m.group(1) != null ? m.group(1) : m.group(0);
        }
        return resolver.resolve(exchange.responseJson(), expr);
    }

    public static String extractSetCookie(RecordedExchange exchange, String cookieName) {
        if (exchange == null || exchange.responseHeaders() == null) return null;
        List<String> setCookies = exchange.responseHeaders().get("Set-Cookie");
        if (setCookies == null) return null;
        for (String header : setCookies) {
            if (header == null) continue;
            int semi = header.indexOf(';');
            String pair = semi >= 0 ? header.substring(0, semi) : header;
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String name = pair.substring(0, eq).trim();
            if (name.equalsIgnoreCase(cookieName)) {
                return pair.substring(eq + 1).trim();
            }
        }
        return null;
    }

    public record ScenarioResult(String name, String description, List<StepResult> steps) {
        public List<Difference> differences() {
            return steps.stream().flatMap(step -> step.differences().stream()).toList();
        }

        public List<IgnoredEvidence> ignored() {
            return steps.stream().flatMap(step -> step.ignored().stream()).toList();
        }
    }
}
