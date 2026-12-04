package com.twincheck.operational;

import com.twincheck.config.RunnerConfig;

import java.util.*;

public final class OperationalAnalyzer {
    private OperationalAnalyzer() {}

    static final Map<String, Double> DEFAULT_THRESHOLDS = Map.ofEntries(
            Map.entry("p50LatencyMs", 20.0), // percent
            Map.entry("p95LatencyMs", 25.0),
            Map.entry("p99LatencyMs", 30.0),
            Map.entry("throughputPerSecond", -15.0), // negative means drop; treated specially
            Map.entry("errorRate", 1.0), // absolute percentage-point increase
            Map.entry("sqlStatementsPerSuccessfulOperation", 25.0),
            Map.entry("downstreamCallsPerSuccessfulOperation", 25.0),
            Map.entry("retriesPerSuccessfulOperation", 25.0),
            Map.entry("messagesPublishedPerSuccessfulOperation", 25.0),
            Map.entry("cpuPerSuccessfulOperation", 25.0),
            Map.entry("memoryPerSuccessfulOperation", 25.0),
            Map.entry("memoryGrowthBytesPerMinute", 25.0),
            Map.entry("gcPauseMsTotal", 30.0),
            Map.entry("threadPoolSaturation", 20.0),
            Map.entry("connectionPoolUsage", 20.0)
    );

    public static void analyze(OperationalResilienceReport report, RunnerConfig config) {
        Map<String, Double> thresholds = effectiveThresholds(config);
        buildComparisons(report);
        buildWorkAmplification(report);
        detectRegressions(report, thresholds);
        addMeasurementAvailability(report);
    }

    private static Map<String, Double> effectiveThresholds(RunnerConfig config) {
        Map<String, Double> t = new LinkedHashMap<>(DEFAULT_THRESHOLDS);
        if (config.getOperationalThresholds() != null) t.putAll(config.getOperationalThresholds());
        return t;
    }

    private static void buildComparisons(OperationalResilienceReport report) {
        List<OperationalResilienceReport.MetricComparison> comps = new ArrayList<>();
        OperationalResilienceReport.VersionSummary o = report.getOldSummary();
        OperationalResilienceReport.VersionSummary n = report.getNewSummary();
        comps.add(compare("p50LatencyMs", "HTTP", o.getP50LatencyMs(), n.getP50LatencyMs(), "ms", o.getRunCount(), n.getRunCount()));
        comps.add(compare("p95LatencyMs", "HTTP", o.getP95LatencyMs(), n.getP95LatencyMs(), "ms", o.getRunCount(), n.getRunCount()));
        comps.add(compare("p99LatencyMs", "HTTP", o.getP99LatencyMs(), n.getP99LatencyMs(), "ms", o.getRunCount(), n.getRunCount()));
        comps.add(compare("throughputPerSecond", "HTTP", o.getThroughputPerSecond(), n.getThroughputPerSecond(), "ops/s", o.getRunCount(), n.getRunCount()));
        comps.add(compare("errorRate", "HTTP", scale(o.getErrorRate(), 100), scale(n.getErrorRate(), 100), "%", o.getRunCount(), n.getRunCount()));

        // Resource aggregates
        comps.add(compareAgg(report, "processCpuPercent", "JVM_RESOURCES", r -> r.getResources().getProcessCpuPercent(), "%"));
        comps.add(compareAgg(report, "heapUsedBytes", "JVM_RESOURCES", r -> r.getResources().getHeapUsedBytes(), "bytes"));
        comps.add(compareAgg(report, "gcPauseMsTotal", "JVM_RESOURCES", r -> r.getResources().getGcPauseMsTotal(), "ms"));
        comps.add(compareAgg(report, "liveThreads", "JVM_RESOURCES", r -> r.getResources().getLiveThreads(), "threads"));
        comps.add(compareAgg(report, "memoryGrowthBytesPerMinute", "JVM_RESOURCES", r -> r.getResources().getMemoryGrowthBytesPerMinute(), "bytes/min"));
        comps.add(compareAgg(report, "threadPoolSaturation", "JVM_RESOURCES", r -> r.getResources().getThreadPoolSaturation(), "ratio"));

        // DB
        comps.add(compareAgg(report, "sqlStatementsTotal", "DATABASE", r -> r.getDatabase().getSqlStatementsTotal(), "count"));
        comps.add(compareAgg(report, "sqlStatementsPerSuccessfulOperation", "DATABASE", r -> r.getDatabase().getSqlStatementsPerSuccessfulOperation(), "count/op"));
        comps.add(compareAgg(report, "connectionPoolUsage", "DATABASE", r -> r.getDatabase().getConnectionPoolUsage(), "ratio"));
        comps.add(compareAgg(report, "connectionAcquireWaitMsTotal", "DATABASE", r -> r.getDatabase().getConnectionAcquireWaitMsTotal(), "ms"));
        comps.add(compareAgg(report, "transactionsCommitted", "DATABASE", r -> r.getDatabase().getTransactionsCommitted(), "count"));
        comps.add(compareAgg(report, "dbErrors", "DATABASE", r -> r.getDatabase().getDbErrors(), "count"));

        // Downstream
        comps.add(compareAgg(report, "downstreamCallsPerSuccessfulOperation", "DOWNSTREAM", r -> r.getDownstream().getOutboundCallsPerSuccessfulOperation(), "count/op"));
        comps.add(compareAgg(report, "retriesPerSuccessfulOperation", "DOWNSTREAM", r -> r.getDownstream().getRetriesPerSuccessfulOperation(), "count/op"));
        comps.add(compareAgg(report, "messagesPublishedPerSuccessfulOperation", "DOWNSTREAM", r -> r.getDownstream().getMessagesPublishedPerSuccessfulOperation(), "count/op"));

        report.setComparisons(comps);
    }

    private interface MetricGetter { Double get(OperationalResilienceReport.RunMeasurement r); }

    private static OperationalResilienceReport.MetricComparison compareAgg(OperationalResilienceReport report, String metric, String category, MetricGetter getter, String unit) {
        Double oldVal = avg(report.getOldRuns(), getter);
        Double newVal = avg(report.getNewRuns(), getter);
        return compare(metric, category, oldVal, newVal, unit, report.getOldRuns().size(), report.getNewRuns().size());
    }

    private static Double avg(List<OperationalResilienceReport.RunMeasurement> runs, MetricGetter getter) {
        if (runs == null || runs.isEmpty()) return null;
        List<Double> vals = new ArrayList<>();
        for (OperationalResilienceReport.RunMeasurement r : runs) {
            Double v = getter.get(r);
            if (v != null && !Double.isNaN(v) && !Double.isInfinite(v)) vals.add(v);
        }
        if (vals.isEmpty()) return null;
        return vals.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
    }

    private static OperationalResilienceReport.MetricComparison compare(String metric, String category, Double oldVal, Double newVal, String unit, int oldN, int newN) {
        OperationalResilienceReport.MetricComparison c = new OperationalResilienceReport.MetricComparison();
        c.setMetric(metric);
        c.setCategory(category);
        c.setOldValue(oldVal);
        c.setNewValue(newVal);
        c.setUnit(unit);
        c.setSampleSizeOld(oldN);
        c.setSampleSizeNew(newN);
        if (oldVal == null || newVal == null) {
            c.setStatus("UNAVAILABLE");
            c.setDetail("Metric unavailable for one or both versions.");
            return c;
        }
        c.setAbsoluteDelta(newVal - oldVal);
        if (Math.abs(oldVal) > 1e-9) c.setRelativeDeltaPercent(((newVal - oldVal) / Math.abs(oldVal)) * 100.0);
        c.setStatus("COMPARED");
        return c;
    }

    private static Double scale(Double v, double factor) { return v == null ? null : v * factor; }

    private static void buildWorkAmplification(OperationalResilienceReport report) {
        List<OperationalResilienceReport.WorkAmplificationFinding> findings = new ArrayList<>();
        long oldOk = report.getOldSummary().getTotalSuccessfulOperations();
        long newOk = report.getNewSummary().getTotalSuccessfulOperations();

        findings.add(amplification("sqlStatementsPerSuccessfulOperation", "count/op",
                avg(report.getOldRuns(), r -> r.getDatabase().getSqlStatementsPerSuccessfulOperation()),
                avg(report.getNewRuns(), r -> r.getDatabase().getSqlStatementsPerSuccessfulOperation()), oldOk, newOk));
        findings.add(amplification("downstreamCallsPerSuccessfulOperation", "count/op",
                avg(report.getOldRuns(), r -> r.getDownstream().getOutboundCallsPerSuccessfulOperation()),
                avg(report.getNewRuns(), r -> r.getDownstream().getOutboundCallsPerSuccessfulOperation()), oldOk, newOk));
        findings.add(amplification("retriesPerSuccessfulOperation", "count/op",
                avg(report.getOldRuns(), r -> r.getDownstream().getRetriesPerSuccessfulOperation()),
                avg(report.getNewRuns(), r -> r.getDownstream().getRetriesPerSuccessfulOperation()), oldOk, newOk));
        findings.add(amplification("messagesPublishedPerSuccessfulOperation", "count/op",
                avg(report.getOldRuns(), r -> r.getDownstream().getMessagesPublishedPerSuccessfulOperation()),
                avg(report.getNewRuns(), r -> r.getDownstream().getMessagesPublishedPerSuccessfulOperation()), oldOk, newOk));

        // CPU/memory per successful operation - derive from totals where possible
        findings.add(amplification("cpuPerSuccessfulOperation", "cpu%/op",
                perOp(report.getOldRuns(), r -> r.getResources().getProcessCpuPercent()),
                perOp(report.getNewRuns(), r -> r.getResources().getProcessCpuPercent()), oldOk, newOk));
        findings.add(amplification("memoryUsedBytesPerSuccessfulOperation", "bytes/op",
                perOp(report.getOldRuns(), r -> r.getResources().getHeapUsedBytes()),
                perOp(report.getNewRuns(), r -> r.getResources().getHeapUsedBytes()), oldOk, newOk));

        report.setWorkAmplification(findings);
    }

    private static Double perOp(List<OperationalResilienceReport.RunMeasurement> runs, MetricGetter getter) {
        if (runs == null || runs.isEmpty()) return null;
        List<Double> vals = new ArrayList<>();
        for (OperationalResilienceReport.RunMeasurement r : runs) {
            Double v = getter.get(r);
            if (v != null && r.getSuccessfulOperations() > 0) vals.add(v / r.getSuccessfulOperations());
        }
        if (vals.isEmpty()) return null;
        return vals.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
    }

    private static OperationalResilienceReport.WorkAmplificationFinding amplification(String metric, String unit, Double oldVal, Double newVal, long oldOk, long newOk) {
        OperationalResilienceReport.WorkAmplificationFinding f = new OperationalResilienceReport.WorkAmplificationFinding();
        f.setMetric(metric);
        f.setUnit(unit);
        f.setOldPerOperation(oldVal);
        f.setNewPerOperation(newVal);
        f.setOldSuccessfulOperations(oldOk);
        f.setNewSuccessfulOperations(newOk);
        if (oldVal == null || newVal == null) {
            f.setStatus("UNAVAILABLE");
            f.setConfidence("UNAVAILABLE");
            f.setDetail("Metric unavailable; cannot compute work amplification.");
            return f;
        }
        if (oldOk < 1 || newOk < 1) {
            f.setStatus("INCONCLUSIVE");
            f.setConfidence("INSUFFICIENT");
            f.setDetail("Insufficient successful operations to compute per-operation metric.");
            return f;
        }
        f.setAbsoluteDelta(newVal - oldVal);
        if (Math.abs(oldVal) > 1e-9) f.setRelativeDeltaPercent(((newVal - oldVal) / Math.abs(oldVal)) * 100.0);
        f.setStatus("COMPARED");
        f.setConfidence(oldOk >= 30 && newOk >= 30 ? "MODERATE" : "LOW");
        f.setDetail("Computed from measured totals divided by successful operations.");
        return f;
    }

    private static void detectRegressions(OperationalResilienceReport report, Map<String, Double> thresholds) {
        List<OperationalResilienceReport.RegressionFinding> regs = new ArrayList<>();
        boolean noiseGuard = report.getOldSummary().getRunCount() < 1 || report.getNewSummary().getRunCount() < 1;
        if (noiseGuard) {
            OperationalResilienceReport.RegressionFinding r = new OperationalResilienceReport.RegressionFinding();
            r.setType(OperationalRegressionType.LATENCY_REGRESSION);
            r.setVerdict(OperationalVerdict.INCONCLUSIVE);
            r.setMetric("overall");
            r.setDetail("Insufficient repeated runs for stable comparison; regression detection is inconclusive.");
            r.setConfidence("INSUFFICIENT");
            regs.add(r);
            report.setRegressions(regs);
            return;
        }

        checkHigherIsWorse(report, regs, thresholds, "p95LatencyMs", "ms", OperationalRegressionType.LATENCY_REGRESSION, "p95LatencyMs");
        checkHigherIsWorse(report, regs, thresholds, "p99LatencyMs", "ms", OperationalRegressionType.LATENCY_REGRESSION, "p99LatencyMs");
        checkHigherIsWorse(report, regs, thresholds, "errorRate", "%", OperationalRegressionType.ERROR_RATE_INCREASE, "errorRate");
        checkThroughputDrop(report, regs, thresholds);
        checkHigherIsWorse(report, regs, thresholds, "sqlStatementsPerSuccessfulOperation", "count/op", OperationalRegressionType.SQL_WORK_AMPLIFICATION, "sqlStatementsPerSuccessfulOperation");
        checkHigherIsWorse(report, regs, thresholds, "downstreamCallsPerSuccessfulOperation", "count/op", OperationalRegressionType.DOWNSTREAM_CALL_AMPLIFICATION, "downstreamCallsPerSuccessfulOperation");
        checkHigherIsWorse(report, regs, thresholds, "retriesPerSuccessfulOperation", "count/op", OperationalRegressionType.RETRY_AMPLIFICATION, "retriesPerSuccessfulOperation");
        checkHigherIsWorse(report, regs, thresholds, "memoryGrowthBytesPerMinute", "bytes/min", OperationalRegressionType.MEMORY_GROWTH, "memoryGrowthBytesPerMinute");
        checkHigherIsWorse(report, regs, thresholds, "gcPauseMsTotal", "ms", OperationalRegressionType.RESOURCE_COST_INCREASE, "gcPauseMsTotal");
        checkHigherIsWorse(report, regs, thresholds, "threadPoolSaturation", "ratio", OperationalRegressionType.THREAD_POOL_SATURATION, "threadPoolSaturation");
        checkHigherIsWorse(report, regs, thresholds, "connectionPoolUsage", "ratio", OperationalRegressionType.CONNECTION_POOL_EXHAUSTION, "connectionPoolUsage");

        report.setRegressions(regs);
    }

    private static void checkThroughputDrop(OperationalResilienceReport report, List<OperationalResilienceReport.RegressionFinding> regs, Map<String, Double> thresholds) {
        Double oldV = report.getOldSummary().getThroughputPerSecond();
        Double newV = report.getNewSummary().getThroughputPerSecond();
        if (oldV == null || newV == null) return;
        double threshPct = thresholds.getOrDefault("throughputPerSecond", DEFAULT_THRESHOLDS.get("throughputPerSecond")); // e.g. -15 means 15% drop
        double allowedDrop = Math.abs(threshPct);
        double dropPct = oldV == 0 ? 0 : ((oldV - newV) / oldV) * 100.0;
        if (dropPct >= allowedDrop) {
            OperationalResilienceReport.RegressionFinding r = new OperationalResilienceReport.RegressionFinding();
            r.setType(OperationalRegressionType.THROUGHPUT_DEGRADATION);
            r.setVerdict(OperationalVerdict.FAIL);
            r.setMetric("throughputPerSecond");
            r.setOldValue(oldV);
            r.setNewValue(newV);
            r.setThreshold(allowedDrop);
            r.setDetail(String.format("Throughput dropped %.2f%% (threshold %.2f%%).", dropPct, allowedDrop));
            r.setConfidence(report.getOldSummary().getRunCount() >= 2 ? "REPEATED" : "SINGLE_RUN");
            r.getEvidence().add("old=" + oldV + " ops/s, new=" + newV + " ops/s");
            regs.add(r);
        }
    }

    private static void checkHigherIsWorse(OperationalResilienceReport report, List<OperationalResilienceReport.RegressionFinding> regs,
                                            Map<String, Double> thresholds, String metric, String unit, OperationalRegressionType type, String thresholdKey) {
        // find comparison
        for (OperationalResilienceReport.MetricComparison c : report.getComparisons()) {
            if (!metric.equals(c.getMetric())) continue;
            if (!"COMPARED".equals(c.getStatus()) || c.getOldValue() == null || c.getNewValue() == null) return;
            double threshPct = thresholds.getOrDefault(thresholdKey, DEFAULT_THRESHOLDS.getOrDefault(thresholdKey, 25.0));
            double oldV = c.getOldValue(), newV = c.getNewValue();
            double increasePct = oldV == 0 ? (newV > 0 ? 100.0 : 0.0) : ((newV - oldV) / Math.abs(oldV)) * 100.0;
            if (increasePct >= threshPct) {
                OperationalResilienceReport.RegressionFinding r = new OperationalResilienceReport.RegressionFinding();
                r.setType(type);
                r.setVerdict(OperationalVerdict.FAIL);
                r.setMetric(metric);
                r.setOldValue(oldV);
                r.setNewValue(newV);
                r.setThreshold(threshPct);
                r.setDetail(String.format("%s increased by %.2f%% (threshold %.2f%%).", metric, increasePct, threshPct));
                r.setConfidence(report.getOldSummary().getRunCount() >= 2 ? "REPEATED" : "SINGLE_RUN");
                r.getEvidence().add("old=" + oldV + unit + ", new=" + newV + unit);
                regs.add(r);
            }
            return;
        }
    }

    private static void addMeasurementAvailability(OperationalResilienceReport report) {
        for (OperationalResilienceReport.MetricComparison c : report.getComparisons()) {
            if ("UNAVAILABLE".equals(c.getStatus())) {
                report.getUnavailableMeasurements().add(c.getCategory() + ":" + c.getMetric());
            }
        }
        for (OperationalResilienceReport.WorkAmplificationFinding f : report.getWorkAmplification()) {
            if ("UNAVAILABLE".equals(f.getStatus())) {
                report.getUnavailableMeasurements().add("WORK_AMPLIFICATION:" + f.getMetric());
            }
        }
        // Dedup
        report.setUnavailableMeasurements(new ArrayList<>(new LinkedHashSet<>(report.getUnavailableMeasurements())));

        boolean httpAvailable = report.getComparisons().stream().anyMatch(c -> "HTTP".equals(c.getCategory()) && "COMPARED".equals(c.getStatus()));
        if (!httpAvailable) {
            report.setVerdict(OperationalVerdict.UNAVAILABLE);
            report.setVerdictReason("HTTP workload measurements unavailable; cannot assess operational resilience.");
        }
        // If regressions found with single run, mark confidence as low but still FAIL per "reproducible..." - prompt says "Do not claim a regression from a single noisy measurement". 
        // If single run and regression found, downgrade to INCONCLUSIVE unless strong evidence.
        if (report.getOldSummary().getRunCount() < 2 || report.getNewSummary().getRunCount() < 2) {
            for (OperationalResilienceReport.RegressionFinding r : report.getRegressions()) {
                if (r.getVerdict() == OperationalVerdict.FAIL) {
                    r.setVerdict(OperationalVerdict.INCONCLUSIVE);
                    r.setDetail((r.getDetail() == null ? "" : r.getDetail()) + " Single-run measurement; repeat runs required for reproducible FAIL verdict.");
                    r.setConfidence("SINGLE_RUN_INCONCLUSIVE");
                }
            }
        }

        boolean anyFail = report.getRegressions().stream().anyMatch(r -> r.getVerdict() == OperationalVerdict.FAIL);
        boolean anyInconclusive = report.getRegressions().stream().anyMatch(r -> r.getVerdict() == OperationalVerdict.INCONCLUSIVE);
        if (httpAvailable && !anyFail && !anyInconclusive) {
            report.setVerdict(OperationalVerdict.PASS);
            report.setVerdictReason("No significant operational regression detected within configured limits.");
        } else if (httpAvailable && anyFail) {
            report.setVerdict(OperationalVerdict.FAIL);
            report.setVerdictReason("One or more reproducible operational regressions detected.");
        } else if (httpAvailable && anyInconclusive) {
            report.setVerdict(OperationalVerdict.INCONCLUSIVE);
            report.setVerdictReason("Insufficient evidence or single-run measurements; operational regressions are inconclusive.");
        }
    }
}
