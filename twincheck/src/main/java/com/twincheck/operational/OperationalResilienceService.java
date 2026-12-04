package com.twincheck.operational;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.twincheck.app.AppLauncher;
import com.twincheck.app.RunningApp;
import com.twincheck.config.RunnerConfig;
import com.twincheck.db.PostgresFixture;
import com.twincheck.impact.ImpactEvidenceService;
import com.twincheck.report.RunReport;
import com.twincheck.report.RunRequest;
import com.twincheck.scenario.HttpCaller;
import com.twincheck.scenario.Scenario;
import com.twincheck.scenario.ScenarioLoader;
import com.twincheck.scenario.TemplateRenderer;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Component
public final class OperationalResilienceService {
    private final ScenarioLoader scenarioLoader;
    private final AppLauncher appLauncher;
    private final HttpCaller httpCaller;
    private final TemplateRenderer renderer;
    private final ObjectMapper mapper;
    private final ImpactEvidenceService impactEvidenceService;

    public OperationalResilienceService(ScenarioLoader scenarioLoader, AppLauncher appLauncher,
                                        HttpCaller httpCaller, TemplateRenderer renderer,
                                        ObjectMapper mapper, ImpactEvidenceService impactEvidenceService) {
        this.scenarioLoader = scenarioLoader;
        this.appLauncher = appLauncher;
        this.httpCaller = httpCaller;
        this.renderer = renderer;
        this.mapper = mapper;
        this.impactEvidenceService = impactEvidenceService;
    }

    public OperationalResilienceReport analyze(RunRequest request, RunReport report, Path reportDir) {
        RunnerConfig config = request.config();
        OperationalResilienceReport out = new OperationalResilienceReport();
        out.setEnabled(true);
        out.setWorkloadConfig(toWorkloadConfig(config));
        out.setEnvironment(captureEnvironment(request));
        out.setEnabledCategories(resolveCategories(config));
        out.getLimitations().add("Operational measurements are collected from controlled workloads in isolated environments; they are not production benchmarks.");
        out.getLimitations().add("Work amplification and resource metrics are evidence-based and may be UNAVAILABLE when instrumentation is not exposed.");
        out.getLimitations().add("Correlation with Phase 5 changes does not prove causation unless a controlled experiment establishes it.");

        List<Scenario> workloadScenarios;
        try {
            workloadScenarios = loadWorkloadScenarios(config, request);
        } catch (Exception e) {
            out.setVerdict(OperationalVerdict.INCONCLUSIVE);
            out.setVerdictReason("Failed to load workload scenarios: " + e.getMessage());
            out.getLimitations().add("Workload scenarios could not be loaded: " + e.getMessage());
            return out;
        }
        if (workloadScenarios.isEmpty()) {
            out.setVerdict(OperationalVerdict.INCONCLUSIVE);
            out.setVerdictReason("No workload scenarios configured for operational resilience analysis.");
            out.getLimitations().add("Provide operational-workload-scenarios or default scenarios.");
            return out;
        }

        try {
            executeAndCollect(request, report, reportDir, workloadScenarios, out);
        } catch (Exception e) {
            out.setVerdict(OperationalVerdict.INCONCLUSIVE);
            out.setVerdictReason("Operational resilience execution failed: " + e.getMessage());
            out.getLimitations().add("Execution failure: " + e.getMessage());
            return out;
        }

        OperationalAnalyzer.analyze(out, config);
        attachAttribution(request, report, out, config);
        finalizeVerdict(out);
        return out;
    }

    private void executeAndCollect(RunRequest request, RunReport report, Path reportDir,
                                   List<Scenario> workloadScenarios, OperationalResilienceReport out) throws Exception {
        RunnerConfig config = request.config();
        int reps = Math.max(1, config.getOperationalRepetitions());
        Path logsDir = reportDir.resolve("logs").resolve("operational");
        java.nio.file.Files.createDirectories(logsDir);

        List<String> extraMavenArgs = new ArrayList<>();
        boolean needsRedis = config.isRedisEnabled();
        if (needsRedis) extraMavenArgs.add("-Predis");
        // Build if not already built (skip-build respected)
        Path oldBuildLog = logsDir.resolve("build-old.log");
        Path newBuildLog = logsDir.resolve("build-new.log");
        appLauncher.build(request.oldApp(), config, oldBuildLog, extraMavenArgs);
        appLauncher.build(request.newApp(), config, newBuildLog, extraMavenArgs);

        OperationalWorkloadRunner runner = new OperationalWorkloadRunner(httpCaller, renderer);
        OperationalMetricsCollector metricsCollector = new OperationalMetricsCollector(mapper);

        for (int rep = 1; rep <= reps; rep++) {
            runOneRepetition(request, config, workloadScenarios, out, runner, metricsCollector, logsDir, rep);
        }

        out.setOldSummary(summarize(out.getOldRuns(), "old"));
        out.setNewSummary(summarize(out.getNewRuns(), "new"));
        evaluateCorrectnessUnderStress(request, config, workloadScenarios, out, reportDir);
    }

    private void runOneRepetition(RunRequest request, RunnerConfig config, List<Scenario> workloadScenarios,
                                  OperationalResilienceReport out, OperationalWorkloadRunner runner,
                                  OperationalMetricsCollector metricsCollector, Path logsDir, int rep) throws Exception {
        // Run old and new separately with equivalent fresh conditions.
        runVersion("old", rep, request.oldApp(), request, config, workloadScenarios, out, runner, metricsCollector, logsDir);
        runVersion("new", rep, request.newApp(), request, config, workloadScenarios, out, runner, metricsCollector, logsDir);
    }

    private void runVersion(String version, int rep, com.twincheck.app.AppSpec appSpec, RunRequest request,
                            RunnerConfig config, List<Scenario> workloadScenarios, OperationalResilienceReport out,
                            OperationalWorkloadRunner runner, OperationalMetricsCollector metricsCollector, Path logsDir) throws Exception {
        try (PostgresFixture fixture = new PostgresFixture()) {
            boolean sqlStats = config.isOperationalInstrumentationEnabled() && config.getOperationalMeasurementCategories().stream().anyMatch(c -> c.equalsIgnoreCase("DATABASE"));
            fixture.start(config.getPostgresImage(), config.getDatabaseScripts(), sqlStats);
            String jdbcUrl = fixture.jdbcUrl(version);
            // Ensure other DB also exists? PostgresFixture starts OLD and NEW. We use the named one.
            // Reset target DB to canonical state
            fixture.reset(version, config.getDatabaseScripts());

            List<String> extraArgs = new ArrayList<>();
            if (config.isOperationalInstrumentationEnabled()) {
                extraArgs.add("--management.endpoints.web.exposure.include=health,metrics,threaddump");
                extraArgs.add("--management.endpoint.metrics.enabled=true");
                extraArgs.add("--management.endpoints.enabled-by-default=false");
                extraArgs.add("--management.endpoint.health.enabled=true");
                extraArgs.add("--management.endpoint.threaddump.enabled=true");
            }

            RunningApp app = null;
            try {
                app = appLauncher.start(appSpec, jdbcUrl, config, logsDir.resolve("rep-" + rep), extraArgs);
                // Pre-measurement snapshot
                OperationalMetricsCollector.Snapshot before = metricsCollector.capture(app, jdbcUrl);
                OperationalResilienceReport.RunMeasurement m = runner.run(version, rep, app, workloadScenarios, config);
                OperationalMetricsCollector.Snapshot after = metricsCollector.capture(app, jdbcUrl);
                fillMeasurement(m, before, after, config);
                if ("old".equals(version)) out.getOldRuns().add(m); else out.getNewRuns().add(m);
            } finally {
                appLauncher.stop(app);
            }
        }
    }

    private void fillMeasurement(OperationalResilienceReport.RunMeasurement m,
                                 OperationalMetricsCollector.Snapshot before,
                                 OperationalMetricsCollector.Snapshot after,
                                 RunnerConfig config) {
        // Resources from actuator deltas
        OperationalResilienceReport.ResourceMetrics rm = new OperationalResilienceReport.ResourceMetrics();
        if (before.actuator != null && after.actuator != null && after.actuator.metricsAvailable) {
            rm.setStatus("AVAILABLE");
            rm.setLiveThreads(nz(after.actuator.liveThreads));
            rm.setPeakThreads(nz(after.actuator.peakThreads));
            rm.setHeapUsedBytes(nz(after.actuator.heapUsed));
            rm.setHeapMaxBytes(nz(after.actuator.heapMax));
            rm.setNonHeapUsedBytes(nz(after.actuator.nonHeapUsed));
            rm.setProcessCpuPercent(nz(after.actuator.processCpu));
            rm.setSystemCpuPercent(nz(after.actuator.systemCpu));
            double gcCountDelta = delta(before.actuator.gcPauseCount, after.actuator.gcPauseCount);
            double gcTimeDelta = delta(before.actuator.gcPauseTotalSeconds, after.actuator.gcPauseTotalSeconds);
            rm.setGcPauseCount(gcCountDelta);
            rm.setGcPauseMsTotal(gcTimeDelta * 1000.0);
            double durationMin = Math.max(0.0001, (after.capturedAtMs - before.capturedAtMs) / 60000.0);
            if (before.actuator.heapUsed != null && after.actuator.heapUsed != null) {
                rm.setMemoryGrowthBytesPerMinute((after.actuator.heapUsed - before.actuator.heapUsed) / durationMin);
            }
            // Hikari
            if (after.actuator.hikariMax != null && after.actuator.hikariMax > 0 && after.actuator.hikariActive != null) {
                rm.setThreadPoolSaturation(after.actuator.hikariActive / after.actuator.hikariMax);
            }
            rm.setThreadPoolActive(nz(after.actuator.hikariActive));
        } else {
            rm.setStatus("UNAVAILABLE");
            rm.setDetail("Actuator metrics not available (exposure may be missing).");
        }
        m.setResources(rm);

        // DB metrics
        OperationalResilienceReport.DatabaseMetrics dm = new OperationalResilienceReport.DatabaseMetrics();
        if (before.db != null && after.db != null && after.db.available) {
            dm.setStatus("AVAILABLE");
            double commits = delta(before.db.xactCommit, after.db.xactCommit);
            double rollbacks = delta(before.db.xactRollback, after.db.xactRollback);
            dm.setTransactionsCommitted(commits);
            dm.setTransactionsRolledBack(rollbacks);
            if (after.actuator != null && after.actuator.hikariActive != null) dm.setConnectionPoolActive(nz(after.actuator.hikariActive));
            if (after.actuator != null && after.actuator.hikariMax != null) dm.setConnectionPoolMax(nz(after.actuator.hikariMax));
            if (after.actuator != null && after.actuator.hikariMax != null && after.actuator.hikariMax > 0 && after.actuator.hikariActive != null) {
                dm.setConnectionPoolUsage(after.actuator.hikariActive / after.actuator.hikariMax);
            }
            if (after.actuator != null && after.actuator.hikariAcquireTotalSeconds != null && before.actuator != null && before.actuator.hikariAcquireTotalSeconds != null) {
                double acquireDeltaSec = delta(before.actuator.hikariAcquireTotalSeconds, after.actuator.hikariAcquireTotalSeconds);
                dm.setConnectionAcquireWaitMsTotal(acquireDeltaSec * 1000.0);
            }
            if (after.db.pgStatStatementsAvailable && after.db.statementCalls != null && before.db.statementCalls != null) {
                double callsDelta = delta(before.db.statementCalls, after.db.statementCalls);
                dm.setSqlStatementsTotal(callsDelta);
                if (m.getSuccessfulOperations() > 0) {
                    dm.setSqlStatementsPerSuccessfulOperation(callsDelta / m.getSuccessfulOperations());
                }
                if (after.db.statementTotalTimeMs != null && before.db.statementTotalTimeMs != null) {
                    double totalTime = delta(before.db.statementTotalTimeMs, after.db.statementTotalTimeMs);
                    dm.setTransactionDurationMsTotal(totalTime);
                    if (m.getSuccessfulOperations() > 0) dm.setTransactionDurationMsPerOp(totalTime / m.getSuccessfulOperations());
                    dm.getRaw().put("statementTotalTimeMs", totalTime);
                }
            } else {
                dm.getRaw().put("pg_stat_statements", -1.0);
                if (dm.getDetail() == null) dm.setDetail("pg_stat_statements unavailable; SQL statement counts not collected.");
            }
            Double deadlocks = delta(before.db.deadlocks, after.db.deadlocks);
            Double conflicts = delta(before.db.conflicts, after.db.conflicts);
            if (deadlocks != null || conflicts != null) {
                dm.setDbErrors((deadlocks == null ? 0 : deadlocks) + (conflicts == null ? 0 : conflicts));
                dm.getRaw().put("deadlocks", deadlocks == null ? -1 : deadlocks);
                dm.getRaw().put("conflicts", conflicts == null ? -1 : conflicts);
            }
        } else {
            dm.setStatus("UNAVAILABLE");
            dm.setDetail(before != null && before.db != null && before.db.error != null ? before.db.error : "DB metrics unavailable.");
        }
        m.setDatabase(dm);

        // Downstream - best effort: no outbound call instrumentation in apps, mark UNAVAILABLE
        OperationalResilienceReport.DownstreamMetrics dsm = new OperationalResilienceReport.DownstreamMetrics();
        dsm.setStatus("UNAVAILABLE");
        dsm.setDetail("No outbound downstream instrumentation detected (no HTTP client metrics/counters exposed).");
        m.setDownstream(dsm);
    }

    private static Double delta(Double before, Double after) {
        if (before == null || after == null) return null;
        return Math.max(0.0, after - before);
    }
    private static Double nz(Double v) { return v == null ? null : v; }

    private OperationalResilienceReport.WorkloadConfig toWorkloadConfig(RunnerConfig config) {
        OperationalResilienceReport.WorkloadConfig w = new OperationalResilienceReport.WorkloadConfig();
        w.setConcurrency(config.getOperationalConcurrency());
        w.setRequestRatePerSecond(config.getOperationalRequestRatePerSecond());
        w.setWarmupSeconds(config.getOperationalWarmupSeconds());
        w.setMeasurementSeconds(config.getOperationalMeasurementSeconds());
        w.setRepetitions(config.getOperationalRepetitions());
        w.setTimeoutSeconds(config.getOperationalTimeoutSeconds());
        if (config.getOperationalWorkloadScenarios() != null) {
            for (String s : config.getOperationalWorkloadScenarios()) {
                OperationalResilienceReport.ScenarioWorkload sw = new OperationalResilienceReport.ScenarioWorkload();
                sw.setName(s);
                sw.setScenarioFile(s);
                w.getScenarios().add(sw);
            }
        }
        w.setThresholds(new LinkedHashMap<>(config.getOperationalThresholds() == null ? Map.of() : config.getOperationalThresholds()));
        return w;
    }

    private OperationalResilienceReport.EnvironmentInfo captureEnvironment(RunRequest request) {
        OperationalResilienceReport.EnvironmentInfo e = new OperationalResilienceReport.EnvironmentInfo();
        e.setOs(System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch"));
        e.setJavaVersion(System.getProperty("java.version"));
        e.setAvailableProcessors(Runtime.getRuntime().availableProcessors());
        e.setMaxMemoryBytes(Runtime.getRuntime().maxMemory());
        e.setPostgresImage(request.config().getPostgresImage());
        e.setOldJavaExecutable(request.oldApp().javaExecutable());
        e.setNewJavaExecutable(request.newApp().javaExecutable());
        e.getDetails().put("user.dir", System.getProperty("user.dir"));
        return e;
    }

    private List<OperationalResilienceReport.MeasurementCategory> resolveCategories(RunnerConfig config) {
        List<OperationalResilienceReport.MeasurementCategory> out = new ArrayList<>();
        for (String c : config.getOperationalMeasurementCategories() == null ? List.<String>of() : config.getOperationalMeasurementCategories()) {
            if (c == null) continue;
            try { out.add(OperationalResilienceReport.MeasurementCategory.valueOf(c.trim().toUpperCase())); } catch (Exception ignored) {}
        }
        if (out.isEmpty()) out.addAll(List.of(OperationalResilienceReport.MeasurementCategory.values()));
        return out;
    }

    private List<Scenario> loadWorkloadScenarios(RunnerConfig config, RunRequest request) throws IOException {
        List<Scenario> out = new ArrayList<>();
        List<String> configured = config.getOperationalWorkloadScenarios();
        if (configured != null && !configured.isEmpty()) {
            for (String p : configured) {
                if (p == null || p.isBlank()) continue;
                out.addAll(scenarioLoader.loadAll(Path.of(p)));
            }
            return out;
        }
        // Fallback: use request scenarios as workload if present
        for (Path p : request.scenarios()) {
            out.addAll(scenarioLoader.loadAll(p));
        }
        return out;
    }

    private OperationalResilienceReport.VersionSummary summarize(List<OperationalResilienceReport.RunMeasurement> runs, String version) {
        OperationalResilienceReport.VersionSummary s = new OperationalResilienceReport.VersionSummary();
        s.setRunCount(runs.size());
        if (runs.isEmpty()) { s.setConfidence("INSUFFICIENT"); return s; }
        long totalReq = 0, totalOk = 0, totalFail = 0;
        List<Double> throughputs = new ArrayList<>(), p50s = new ArrayList<>(), p95s = new ArrayList<>(), p99s = new ArrayList<>(), errors = new ArrayList<>();
        for (OperationalResilienceReport.RunMeasurement r : runs) {
            totalReq += r.getMeasuredRequests();
            totalOk += r.getSuccessfulOperations();
            totalFail += r.getFailedOperations();
            if (r.getHttp() != null) {
                if (r.getHttp().getThroughputPerSecond() != null) throughputs.add(r.getHttp().getThroughputPerSecond());
                if (r.getHttp().getP50LatencyMs() != null) p50s.add(r.getHttp().getP50LatencyMs());
                if (r.getHttp().getP95LatencyMs() != null) p95s.add(r.getHttp().getP95LatencyMs());
                if (r.getHttp().getP99LatencyMs() != null) p99s.add(r.getHttp().getP99LatencyMs());
                if (r.getHttp().getErrorRate() != null) errors.add(r.getHttp().getErrorRate());
            }
        }
        s.setTotalMeasuredRequests(totalReq);
        s.setTotalSuccessfulOperations(totalOk);
        s.setTotalFailedOperations(totalFail);
        s.setThroughputPerSecond(avg(throughputs));
        s.setP50LatencyMs(avg(p50s));
        s.setP95LatencyMs(avg(p95s));
        s.setP99LatencyMs(avg(p99s));
        s.setErrorRate(avg(errors));
        s.setConfidence(runs.size() >= 3 ? "MODERATE" : runs.size() == 2 ? "LOW" : "SINGLE_RUN");
        return s;
    }

    private static Double avg(List<Double> vals) {
        if (vals == null || vals.isEmpty()) return null;
        return vals.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
    }

    private void evaluateCorrectnessUnderStress(RunRequest request, RunnerConfig config, List<Scenario> workloadScenarios,
                                                OperationalResilienceReport out, Path reportDir) {
        // Correctness-under-stress: run scenarios sequentially on fresh DBs and verify DB end-state parity using existing comparators.
        OperationalResilienceReport.CorrectnessUnderStress cs = new OperationalResilienceReport.CorrectnessUnderStress();
        try {
            com.twincheck.dbstate.DatabaseSnapshotter snapshotter = new com.twincheck.dbstate.DatabaseSnapshotter();
            com.twincheck.dbstate.DbComparator dbComparator = new com.twincheck.dbstate.DbComparator();
            com.twincheck.dbstate.DatabaseRules databaseRules = new com.twincheck.dbstate.DatabaseRules(config);
            com.twincheck.compare.NormalizationRules rules = new com.twincheck.compare.NormalizationRules(
                    config.getIgnoredHeaders(), config.getIgnoredJsonPaths(), config.getIdMappings());
            com.twincheck.scenario.JsonPointerResolver pointer = new com.twincheck.scenario.JsonPointerResolver();
            com.twincheck.scenario.ScenarioExecutor executor = new com.twincheck.scenario.ScenarioExecutor(
                    httpCaller, renderer, pointer, new com.twincheck.compare.ResponseComparator(pointer));

            try (PostgresFixture fixture = new PostgresFixture()) {
                fixture.start(config.getPostgresImage(), config.getDatabaseScripts(), false);
                Path logsDir = reportDir.resolve("logs").resolve("operational-correctness");
                java.nio.file.Files.createDirectories(logsDir);
                List<String> extraArgs = config.isOperationalInstrumentationEnabled()
                        ? List.of("--management.endpoints.web.exposure.include=health,metrics") : List.of();
                RunningApp oldApp = null, newApp = null;
                try {
                    oldApp = appLauncher.start(request.oldApp(), fixture.jdbcUrl(PostgresFixture.OLD), config, logsDir, extraArgs);
                    newApp = appLauncher.start(request.newApp(), fixture.jdbcUrl(PostgresFixture.NEW), config, logsDir, extraArgs);
                    boolean anyFail = false;
                    boolean anyInconclusive = false;
                    for (Scenario scenario : workloadScenarios) {
                        fixture.reset(PostgresFixture.OLD, config.getDatabaseScripts());
                        fixture.reset(PostgresFixture.NEW, config.getDatabaseScripts());
                        var result = executor.execute(scenario, oldApp, newApp, config, rules);
                        var oldSnap = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.OLD), config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
                        var newSnap = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.NEW), config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
                        var cmp = dbComparator.compare(scenario.getName(), oldSnap, newSnap, databaseRules);
                        boolean httpDiff = !result.differences().isEmpty();
                        boolean dbDiff = !cmp.differences().isEmpty();
                        OperationalResilienceReport.CorrectnessCheck check = new OperationalResilienceReport.CorrectnessCheck();
                        check.setName(scenario.getName());
                        check.setCategory(classifyCorrectnessCategory(scenario, result, cmp.differences()));
                        if (httpDiff || dbDiff) {
                            check.setVerdict(OperationalVerdict.FAIL);
                            check.setDetail("HTTP differences=" + result.differences().size() + ", DB differences=" + cmp.differences().size());
                            check.setEvidence(summarizeDiffEvidence(result, cmp.differences()));
                            anyFail = true;
                        } else {
                            check.setVerdict(OperationalVerdict.PASS);
                            check.setDetail("No HTTP or DB differences after scenario execution.");
                        }
                        cs.getChecks().add(check);
                    }
                    cs.setVerdict(anyFail ? OperationalVerdict.FAIL : anyInconclusive ? OperationalVerdict.INCONCLUSIVE : OperationalVerdict.PASS);
                    cs.setDetail("Correctness-under-stress checks executed on " + workloadScenarios.size() + " scenario(s) with fresh isolated DB state per scenario.");
                } finally {
                    appLauncher.stop(oldApp);
                    appLauncher.stop(newApp);
                }
            }
        } catch (Exception e) {
            cs.setVerdict(OperationalVerdict.INCONCLUSIVE);
            cs.setDetail("Correctness-under-stress evaluation failed: " + e.getMessage());
            OperationalResilienceReport.CorrectnessCheck check = new OperationalResilienceReport.CorrectnessCheck();
            check.setName("correctness-evaluation");
            check.setCategory("EVALUATION");
            check.setVerdict(OperationalVerdict.INCONCLUSIVE);
            check.setDetail(e.getMessage());
            cs.getChecks().add(check);
        }
        out.setCorrectness(cs);
    }

    private String classifyCorrectnessCategory(Scenario scenario, com.twincheck.scenario.ScenarioExecutor.ScenarioResult result,
                                               List<com.twincheck.dbstate.DbDifference> dbDiffs) {
        String name = (scenario.getName() == null ? "" : scenario.getName().toLowerCase());
        if (name.contains("concurr") || name.contains("duplicate") || name.contains("retry")) return "CONCURRENCY";
        if (name.contains("balance") || name.contains("money") || name.contains("transfer")) return "BALANCE";
        for (com.twincheck.dbstate.DbDifference d : dbDiffs) {
            String cat = d.category() == null ? "" : d.category();
            if (cat.contains("ROW_MISSING") || cat.contains("ROW_INSERTED")) return "FINAL_STATE";
        }
        if (!result.differences().isEmpty()) return "FINAL_STATE";
        return "FINAL_STATE";
    }

    private String summarizeDiffEvidence(com.twincheck.scenario.ScenarioExecutor.ScenarioResult result,
                                         List<com.twincheck.dbstate.DbDifference> dbDiffs) {
        StringBuilder sb = new StringBuilder();
        result.differences().stream().limit(5).forEach(d -> sb.append("HTTP[").append(d.category()).append("] ").append(d.detail()).append("; "));
        dbDiffs.stream().limit(5).forEach(d -> sb.append("DB[").append(d.category()).append("] ").append(d.table()).append(".").append(d.column()).append("; "));
        return sb.toString();
    }

    private void attachAttribution(RunRequest request, RunReport report, OperationalResilienceReport out, RunnerConfig config) {
        if (out.getRegressions() == null || out.getRegressions().isEmpty()) return;
        try {
            com.twincheck.impact.ChangeInventoryBuilder builder = new com.twincheck.impact.ChangeInventoryBuilder();
            com.twincheck.impact.ChangeInventory inventory = builder.build(request.oldApp().directory(), request.newApp().directory(), config);
            for (OperationalResilienceReport.RegressionFinding reg : out.getRegressions()) {
                if (reg.getVerdict() != OperationalVerdict.FAIL) continue;
                List<OperationalResilienceReport.AttributionFinding> attrs = attributeRegression(reg, inventory);
                out.getAttributions().addAll(attrs);
            }
            if (out.getAttributions().isEmpty()) {
                out.getLimitations().add("No Phase 5 change correlations were confidently mapped to operational regressions; manual review recommended.");
            }
        } catch (Exception e) {
            out.getLimitations().add("Operational attribution failed: " + e.getMessage());
        }
    }

    private List<OperationalResilienceReport.AttributionFinding> attributeRegression(OperationalResilienceReport.RegressionFinding reg,
                                                                                      com.twincheck.impact.ChangeInventory inventory) {
        List<OperationalResilienceReport.AttributionFinding> out = new ArrayList<>();
        for (com.twincheck.impact.ChangeItem change : inventory.allChanges()) {
            AttributionClassification cls = classifyAttribution(reg, change);
            if (cls == null) continue;
            OperationalResilienceReport.AttributionFinding a = new OperationalResilienceReport.AttributionFinding();
            a.setRegressionType(reg.getType());
            a.setClassification(cls);
            a.setChangeId(change.id());
            a.setChangeType(change.kind() + "/" + change.changeType());
            a.setChangePath(change.path());
            a.setChangeDetail(change.detail());
            a.setRationale(rationaleFor(reg, change, cls));
            a.setUncertainty("Correlation is evidence-based from change inventory and observed regression; it does not prove causation without a controlled experiment.");
            a.getEvidence().add("regression=" + reg.getType() + " metric=" + reg.getMetric());
            a.getEvidence().add("change=" + change.id() + " " + change.path());
            out.add(a);
        }
        return out;
    }

    private AttributionClassification classifyAttribution(OperationalResilienceReport.RegressionFinding reg, com.twincheck.impact.ChangeItem change) {
        String hay = ((change.path() == null ? "" : change.path()) + " " + (change.detail() == null ? "" : change.detail())
                + " " + (change.oldValue() == null ? "" : change.oldValue()) + " " + (change.newValue() == null ? "" : change.newValue())).toLowerCase();
        return switch (reg.getType()) {
            case SQL_WORK_AMPLIFICATION -> containsAny(hay, "sql", "jdbc", "hibernate", "query", "select", "fetch", "repository", "datasource", "n+1", "batch")
                    ? AttributionClassification.POSSIBLE_CORRELATION : null;
            case DOWNSTREAM_CALL_AMPLIFICATION, RETRY_AMPLIFICATION -> containsAny(hay, "http", "client", "retry", "feign", "webclient", "resttemplate", "downstream", "timeout")
                    ? AttributionClassification.POSSIBLE_CORRELATION : null;
            case RESOURCE_COST_INCREASE, MEMORY_GROWTH, THREAD_POOL_SATURATION, CONNECTION_POOL_EXHAUSTION -> containsAny(hay, "pool", "thread", "executor", "hikari", "memory", "cache", "gc", "heap", "connection")
                    ? AttributionClassification.POSSIBLE_CORRELATION : null;
            case LATENCY_REGRESSION, THROUGHPUT_DEGRADATION, ERROR_RATE_INCREASE -> containsAny(hay, "perf", "timeout", "pool", "thread", "sql", "query", "cache", "retry", "dependency", "version")
                    ? AttributionClassification.POSSIBLE_CORRELATION : null;
            case CONCURRENCY_CORRECTNESS_FAILURE -> containsAny(hay, "transaction", "lock", "synchron", "concurrent", "isolation", "for update", "version")
                    ? AttributionClassification.STRONG_CORRELATION : null;
        };
    }

    private boolean containsAny(String hay, String... needles) {
        for (String n : needles) if (hay.contains(n)) return true;
        return false;
    }

    private String rationaleFor(OperationalResilienceReport.RegressionFinding reg, com.twincheck.impact.ChangeItem change, AttributionClassification cls) {
        return cls + ": " + reg.getType() + " observed; change " + change.id() + " (" + change.kind() + ") touches potentially related area. Evidence is correlational only.";
    }

    private void finalizeVerdict(OperationalResilienceReport out) {
        if (out.getVerdict() != OperationalVerdict.UNAVAILABLE && out.getVerdict() != OperationalVerdict.INCONCLUSIVE) {
            // already set by analyzer? we'll set in analyzer
        }
        // Analyzer should set verdict; but ensure final consistency
        boolean anyFail = out.getRegressions().stream().anyMatch(r -> r.getVerdict() == OperationalVerdict.FAIL)
                || (out.getCorrectness() != null && out.getCorrectness().getVerdict() == OperationalVerdict.FAIL);
        boolean anyInconclusive = out.getRegressions().stream().anyMatch(r -> r.getVerdict() == OperationalVerdict.INCONCLUSIVE)
                || (out.getCorrectness() != null && out.getCorrectness().getVerdict() == OperationalVerdict.INCONCLUSIVE);
        boolean anyUnavailable = out.getVerdict() == OperationalVerdict.UNAVAILABLE;

        if (anyFail) {
            out.setVerdict(OperationalVerdict.FAIL);
            out.setVerdictReason("One or more reproducible operational regressions or correctness-under-stress failures were detected.");
        } else if (anyUnavailable) {
            out.setVerdict(OperationalVerdict.UNAVAILABLE);
            if (out.getVerdictReason() == null) out.setVerdictReason("Required instrumentation or measurement capability unavailable.");
        } else if (anyInconclusive) {
            out.setVerdict(OperationalVerdict.INCONCLUSIVE);
            if (out.getVerdictReason() == null) out.setVerdictReason("Insufficient samples, unstable measurements, or missing required evidence.");
        } else {
            out.setVerdict(OperationalVerdict.PASS);
            out.setVerdictReason("No significant operational regression detected within configured limits.");
        }
    }
}
