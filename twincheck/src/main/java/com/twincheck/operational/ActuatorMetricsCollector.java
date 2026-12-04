package com.twincheck.operational;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.twincheck.app.RunningApp;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ActuatorMetricsCollector {
    private final ObjectMapper mapper;
    private final HttpClient client;

    public ActuatorMetricsCollector(ObjectMapper mapper) {
        this.mapper = mapper;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    public Snapshot snapshot(RunningApp app) {
        Snapshot s = new Snapshot();
        s.metricsAvailable = probeMetrics(app);
        if (s.metricsAvailable) {
            s.processCpu = readMetricValue(app, "process.cpu.usage");
            s.systemCpu = readMetricValue(app, "system.cpu.usage");
            s.heapUsed = readMetricValue(app, "jvm.memory.used", "area", "heap");
            s.heapMax = readMetricValue(app, "jvm.memory.max", "area", "heap");
            s.nonHeapUsed = readMetricValue(app, "jvm.memory.used", "area", "nonheap");
            s.gcPauseCount = readMetricValue(app, "jvm.gc.pause", null, null, "COUNT");
            s.gcPauseTotalSeconds = readMetricValue(app, "jvm.gc.pause", null, null, "TOTAL_TIME");
            s.liveThreads = readMetricValue(app, "jvm.threads.live");
            s.peakThreads = readMetricValue(app, "jvm.threads.peak");
            s.hikariActive = readMetricValue(app, "hikaricp.connections.active");
            s.hikariPending = readMetricValue(app, "hikaricp.connections.pending");
            s.hikariMax = readMetricValue(app, "hikaricp.connections.max");
            s.hikariAcquireCount = readMetricValue(app, "hikaricp.connections.acquire", null, null, "COUNT");
            s.hikariAcquireTotalSeconds = readMetricValue(app, "hikaricp.connections.acquire", null, null, "TOTAL_TIME");
            s.hikariUsageCount = readMetricValue(app, "hikaricp.connections.usage", null, null, "COUNT");
            s.hikariUsageTotalSeconds = readMetricValue(app, "hikaricp.connections.usage", null, null, "TOTAL_TIME");
            s.httpServerRequestsCount = readMetricValue(app, "http.server.requests", null, null, "COUNT");
            s.httpServerRequestsTotalSeconds = readMetricValue(app, "http.server.requests", null, null, "TOTAL_TIME");
        }
        return s;
    }

    private boolean probeMetrics(RunningApp app) {
        try {
            JsonNode node = getJson(app.baseUri().resolve("/actuator/metrics"));
            return node != null && node.has("names");
        } catch (Exception e) {
            return false;
        }
    }

    private Double readMetricValue(RunningApp app, String name) {
        return readMetricValue(app, name, null, null, "VALUE");
    }

    private Double readMetricValue(RunningApp app, String name, String tagKey, String tagValue) {
        return readMetricValue(app, name, tagKey, tagValue, "VALUE");
    }

    private Double readMetricValue(RunningApp app, String name, String tagKey, String tagValue, String statistic) {
        try {
            StringBuilder path = new StringBuilder("/actuator/metrics/").append(name);
            if (tagKey != null && tagValue != null) {
                path.append("?tag=").append(tagKey).append(":").append(tagValue);
            }
            JsonNode node = getJson(app.baseUri().resolve(path.toString()));
            if (node == null) return null;
            JsonNode measurements = node.path("measurements");
            if (!measurements.isArray()) return null;
            for (JsonNode m : measurements) {
                if (statistic.equalsIgnoreCase(m.path("statistic").asText())) {
                    if (m.has("value") && !m.get("value").isNull()) return m.get("value").asDouble();
                }
            }
            // fallback: first measurement value
            if (measurements.size() > 0 && measurements.get(0).has("value")) {
                return measurements.get(0).get("value").asDouble();
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private JsonNode getJson(URI uri) {
        try {
            HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(3)).GET().build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) return null;
            return mapper.readTree(resp.body());
        } catch (Exception e) {
            return null;
        }
    }

    public static final class Snapshot {
        public boolean metricsAvailable;
        public Double processCpu;
        public Double systemCpu;
        public Double heapUsed;
        public Double heapMax;
        public Double nonHeapUsed;
        public Double gcPauseCount;
        public Double gcPauseTotalSeconds;
        public Double liveThreads;
        public Double peakThreads;
        public Double hikariActive;
        public Double hikariPending;
        public Double hikariMax;
        public Double hikariAcquireCount;
        public Double hikariAcquireTotalSeconds;
        public Double hikariUsageCount;
        public Double hikariUsageTotalSeconds;
        public Double httpServerRequestsCount;
        public Double httpServerRequestsTotalSeconds;
        public final Map<String, Double> raw = new LinkedHashMap<>();
    }
}
