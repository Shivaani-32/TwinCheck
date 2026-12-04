package com.twincheck.operational;

import com.fasterxml.jackson.databind.JsonNode;
import com.twincheck.app.RunningApp;
import com.twincheck.config.RunnerConfig;
import com.twincheck.scenario.HttpCaller;
import com.twincheck.scenario.Scenario;
import com.twincheck.scenario.TemplateRenderer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

public final class OperationalWorkloadRunner {
    private final HttpCaller caller;
    private final TemplateRenderer renderer;

    public OperationalWorkloadRunner(HttpCaller caller, TemplateRenderer renderer) {
        this.caller = caller;
        this.renderer = renderer;
    }

    public OperationalResilienceReport.RunMeasurement run(String version, int runIndex, RunningApp app,
                                                          List<Scenario> scenarios, RunnerConfig config) throws Exception {
        OperationalResilienceReport.RunMeasurement m = new OperationalResilienceReport.RunMeasurement();
        m.setRunIndex(runIndex);
        m.setVersion(version);
        m.setStartedAtEpochMs(System.currentTimeMillis());

        int concurrency = Math.max(1, config.getOperationalConcurrency());
        int warmupSeconds = Math.max(0, config.getOperationalWarmupSeconds());
        int measurementSeconds = Math.max(1, config.getOperationalMeasurementSeconds());
        int rate = Math.max(0, config.getOperationalRequestRatePerSecond());
        int timeoutSeconds = Math.max(1, config.getOperationalTimeoutSeconds());

        List<Scenario> workload = scenarios.isEmpty() ? List.of(defaultScenario()) : scenarios;
        AtomicLong warmupCount = new AtomicLong();
        AtomicLong warmupSuccess = new AtomicLong();
        AtomicLong warmupFail = new AtomicLong();

        if (warmupSeconds > 0) {
            List<WorkloadSample> warmupSamples = executeWindow(app, workload, concurrency, rate, warmupSeconds, timeoutSeconds, true);
            for (WorkloadSample s : warmupSamples) {
                warmupCount.incrementAndGet();
                if (s.success) warmupSuccess.incrementAndGet(); else warmupFail.incrementAndGet();
            }
        }
        m.setWarmupRequests(warmupCount.get());

        List<WorkloadSample> samples = executeWindow(app, workload, concurrency, rate, measurementSeconds, timeoutSeconds, false);
        m.setMeasuredRequests(samples.size());
        long success = samples.stream().filter(s -> s.success).count();
        long fail = samples.size() - success;
        m.setSuccessfulOperations(success);
        m.setFailedOperations(fail);
        m.setHttp(toHttpMetrics(samples, measurementSeconds));
        m.setFinishedAtEpochMs(System.currentTimeMillis());
        m.getNotes().add("workloadScenarios=" + workload.size() + ", concurrency=" + concurrency + ", rate=" + rate + "/s");
        return m;
    }

    private List<WorkloadSample> executeWindow(RunningApp app, List<Scenario> scenarios, int concurrency,
                                               int ratePerSecond, int seconds, int timeoutSeconds, boolean warmup) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        List<Future<?>> futures = new ArrayList<>();
        List<WorkloadSample> samples = Collections.synchronizedList(new ArrayList<>());
        long endNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        AtomicLong submitted = new AtomicLong();
        long intervalNanos = ratePerSecond > 0 ? TimeUnit.SECONDS.toNanos(1) / ratePerSecond : 0;

        for (int i = 0; i < concurrency; i++) {
            final int worker = i;
            futures.add(pool.submit(() -> {
                int idx = worker;
                while (System.nanoTime() < endNanos) {
                    if (intervalNanos > 0) {
                        long ticket = submitted.getAndIncrement();
                        long target = System.nanoTime(); // simple spacing per worker approximation
                        // coarse rate control: sleep if we're ahead
                        long expected = ticket * intervalNanos;
                        // skip complex global pacing; use per-worker pacing
                    }
                    Scenario scenario = scenarios.get(idx % scenarios.size());
                    idx++;
                    WorkloadSample sample = executeScenario(app, scenario, timeoutSeconds);
                    samples.add(sample);
                    if (ratePerSecond > 0) {
                        long sleepNanos = Math.max(0, (TimeUnit.SECONDS.toNanos(concurrency) / Math.max(1, ratePerSecond)) - sample.durationNanos);
                        if (sleepNanos > 0) {
                            try { TimeUnit.NANOSECONDS.sleep(Math.min(sleepNanos, TimeUnit.MILLISECONDS.toNanos(100))); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
                        }
                    }
                }
            }));
        }
        pool.shutdown();
        pool.awaitTermination(seconds + timeoutSeconds + 10L, TimeUnit.SECONDS);
        pool.shutdownNow();
        return samples;
    }

    private WorkloadSample executeScenario(RunningApp app, Scenario scenario, int timeoutSeconds) {
        long start = System.nanoTime();
        boolean allOk = true;
        int lastStatus = 0;
        boolean transportError = false;
        Map<String, String> vars = new HashMap<>();
        java.net.CookieManager cookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL);
        try {
            for (Scenario.ScenarioStep step : scenario.getSteps()) {
                Scenario.HttpRequestSpec req = step.getRequest();
                String path = renderer.render(req.getPath(), vars);
                Map<String, String> headers = new LinkedHashMap<>();
                if (req.getHeaders() != null) req.getHeaders().forEach((k, v) -> headers.put(k, renderer.render(v, vars)));
                JsonNode body = renderer.render(caller.toJson(req.getBody()), vars);
                var exchange = caller.call(app, step.getName(), req.getMethod(), path, headers, body, timeoutSeconds, cookies);
                lastStatus = exchange.status();
                // capture variables for subsequent steps
                if (step.getCaptures() != null) {
                    for (var cap : step.getCaptures().entrySet()) {
                        try { vars.put(cap.getKey(), resolveCapture(exchange, cap.getValue())); } catch (Exception ignored) {}
                    }
                }
                if (exchange.status() >= 500 || exchange.status() == 0) {
                    allOk = false;
                }
            }
        } catch (Exception e) {
            allOk = false;
            transportError = true;
        }
        return new WorkloadSample(System.nanoTime() - start, allOk, transportError, lastStatus);
    }

    private String resolveCapture(com.twincheck.scenario.RecordedExchange exchange, String expression) {
        String expr = expression == null ? "" : expression.trim();
        if (expr.regionMatches(true, 0, "header:", 0, 7)) {
            String name = expr.substring(7).trim();
            var vals = exchange.responseHeaders().get(name);
            return vals == null || vals.isEmpty() ? "" : String.join(",", vals);
        }
        if (expr.regionMatches(true, 0, "set-cookie:", 0, 11) || expr.regionMatches(true, 0, "cookie:", 0, 7)) {
            String cookieName = expr.contains(":") ? expr.substring(expr.indexOf(':') + 1).trim() : expr;
            String v = com.twincheck.scenario.ScenarioExecutor.extractSetCookie(exchange, cookieName);
            return v == null ? "" : v;
        }
        if (expr.regionMatches(true, 0, "regex:", 0, 6)) {
            String pattern = expr.substring(6).trim();
            String body = exchange.responseBody() == null ? "" : exchange.responseBody();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(pattern, java.util.regex.Pattern.DOTALL).matcher(body);
            if (!m.find()) return "";
            return m.groupCount() >= 1 && m.group(1) != null ? m.group(1) : m.group(0);
        }
        com.fasterxml.jackson.databind.JsonNode json = exchange.responseJson();
        if (json == null) return "";
        com.twincheck.scenario.JsonPointerResolver r = new com.twincheck.scenario.JsonPointerResolver();
        return r.resolve(json, expr);
    }

    private OperationalResilienceReport.HttpMetrics toHttpMetrics(List<WorkloadSample> samples, int measurementSeconds) {
        OperationalResilienceReport.HttpMetrics http = new OperationalResilienceReport.HttpMetrics();
        if (samples.isEmpty()) {
            http.setStatus("UNAVAILABLE");
            http.setDetail("No samples collected during measurement window.");
            return http;
        }
        List<Long> latencies = new ArrayList<>();
        long success = 0, errors = 0;
        for (WorkloadSample s : samples) {
            latencies.add(TimeUnit.NANOSECONDS.toMillis(s.durationNanos));
            if (s.success) success++; else errors++;
        }
        Collections.sort(latencies);
        http.setSuccessCount(success);
        http.setErrorCount(errors);
        http.setErrorRate(samples.size() == 0 ? null : (double) errors / samples.size());
        http.setThroughputPerSecond(measurementSeconds <= 0 ? null : (double) samples.size() / measurementSeconds);
        http.setP50LatencyMs(percentile(latencies, 50));
        http.setP95LatencyMs(percentile(latencies, 95));
        http.setP99LatencyMs(percentile(latencies, 99));
        http.setMeanLatencyMs(latencies.stream().mapToLong(Long::longValue).average().orElse(Double.NaN));
        http.setMaxLatencyMs((double) latencies.get(latencies.size() - 1));
        http.setStatus("AVAILABLE");
        return http;
    }

    private static double percentile(List<Long> sorted, int p) {
        if (sorted.isEmpty()) return Double.NaN;
        if (sorted.size() == 1) return sorted.get(0);
        double rank = (p / 100.0) * (sorted.size() - 1);
        int lower = (int) Math.floor(rank);
        int upper = (int) Math.ceil(rank);
        if (lower == upper) return sorted.get(lower);
        double weight = rank - lower;
        return sorted.get(lower) * (1 - weight) + sorted.get(upper) * weight;
    }

    private Scenario defaultScenario() {
        Scenario s = new Scenario();
        s.setName("operational-health-probe");
        Scenario.ScenarioStep step = new Scenario.ScenarioStep();
        step.setName("health");
        Scenario.HttpRequestSpec req = new Scenario.HttpRequestSpec();
        req.setMethod("GET");
        req.setPath("/actuator/health");
        step.setRequest(req);
        s.setSteps(List.of(step));
        return s;
    }
}
