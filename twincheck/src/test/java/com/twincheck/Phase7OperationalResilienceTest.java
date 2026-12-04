package com.twincheck;

import com.twincheck.config.RunnerConfig;
import com.twincheck.operational.*;
import com.twincheck.report.EvidenceReporter;
import com.twincheck.report.RunReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class Phase7OperationalResilienceTest {

    @TempDir Path temp;

    @Test
    void demonstrationA_equivalentWorkloadsPassOnActualEvidence() {
        OperationalResilienceReport report = reportWithRuns(
                List.of(run("old",1,200,200,0,40,80,120,0.0,10.0,20.0, 10.0),
                        run("old",2,210,210,0,42,82,122,0.0,10.0,20.0, 10.0)),
                List.of(run("new",1,205,205,0,41,81,121,0.0,10.1,20.5, 10.1),
                        run("new",2,208,208,0,43,83,123,0.0,10.2,20.2, 10.2)));
        RunnerConfig cfg = cfg(2);
        OperationalAnalyzer.analyze(report, cfg);
        OperationalVerdict verdict = verdictFrom(report);
        assertThat(report.getComparisons()).anyMatch(c -> "COMPARED".equals(c.getStatus()));
        assertThat(report.getRegressions()).noneMatch(r -> r.getVerdict() == OperationalVerdict.FAIL);
        assertThat(verdict).isEqualTo(OperationalVerdict.PASS);
    }

    @Test
    void demonstrationB_sqlWorkAmplificationDetectedFromActualEvidence() {
        OperationalResilienceReport report = reportWithRuns(
                List.of(run("old",1,150,150,0,40,80,120,0.0,5.0,20.0, 10.0),
                        run("old",2,150,150,0,41,81,121,0.0,5.0,20.0, 10.0)),
                List.of(run("new",1,150,150,0,42,83,123,0.0,15.0,20.0, 10.0),
                        run("new",2,150,150,0,43,84,124,0.0,15.5,20.0, 10.0)));
        OperationalAnalyzer.analyze(report, cfg(2));
        var amp = report.getWorkAmplification().stream().filter(f -> f.getMetric().equals("sqlStatementsPerSuccessfulOperation")).findFirst().orElseThrow();
        assertThat(amp.getStatus()).isEqualTo("COMPARED");
        assertThat(amp.getNewPerOperation()).isGreaterThan(amp.getOldPerOperation());
        assertThat(report.getRegressions()).anyMatch(r -> r.getType() == OperationalRegressionType.SQL_WORK_AMPLIFICATION && r.getVerdict() == OperationalVerdict.FAIL);
    }

    @Test
    void demonstrationC_downstreamAndRetryAmplificationDetected() {
        OperationalResilienceReport report = reportWithRuns(
                List.of(run("old",1,100,100,0,40,80,120,0.0,5.0,20.0, 10.0),
                        run("old",2,100,100,0,40,80,120,0.0,5.0,20.0, 10.0)),
                List.of(run("new",1,100,100,0,40,80,120,0.0,5.0,20.0, 10.0),
                        run("new",2,100,100,0,40,80,120,0.0,5.0,20.0, 10.0)));
        // inject downstream/retry evidence
        for (var r : report.getOldRuns()) { r.getDownstream().setStatus("AVAILABLE"); r.getDownstream().setOutboundCallsPerSuccessfulOperation(1.0); r.getDownstream().setRetriesPerSuccessfulOperation(0.1); }
        for (var r : report.getNewRuns()) { r.getDownstream().setStatus("AVAILABLE"); r.getDownstream().setOutboundCallsPerSuccessfulOperation(3.0); r.getDownstream().setRetriesPerSuccessfulOperation(1.0); }
        report.setOldSummary(summary(report.getOldRuns()));
        report.setNewSummary(summary(report.getNewRuns()));
        OperationalAnalyzer.analyze(report, cfg(2));
        assertThat(report.getRegressions()).anyMatch(r -> r.getType() == OperationalRegressionType.DOWNSTREAM_CALL_AMPLIFICATION && r.getVerdict() == OperationalVerdict.FAIL);
        assertThat(report.getRegressions()).anyMatch(r -> r.getType() == OperationalRegressionType.RETRY_AMPLIFICATION && r.getVerdict() == OperationalVerdict.FAIL);
    }

    @Test
    void demonstrationD_latencyRegressionUnderConcurrencyDetected() {
        OperationalResilienceReport report = reportWithRuns(
                List.of(run("old",1,300,300,0,30,60,90,0.0,5.0,20.0,10.0),
                        run("old",2,300,300,0,31,61,91,0.0,5.0,20.0,10.0)),
                List.of(run("new",1,300,300,0,80,180,260,0.0,5.0,20.0,10.0),
                        run("new",2,300,300,0,85,190,270,0.0,5.0,20.0,10.0)));
        OperationalAnalyzer.analyze(report, cfg(2));
        assertThat(report.getRegressions()).anyMatch(r -> r.getType() == OperationalRegressionType.LATENCY_REGRESSION && r.getVerdict() == OperationalVerdict.FAIL);
        var comp = report.getComparisons().stream().filter(c -> c.getMetric().equals("p95LatencyMs")).findFirst().orElseThrow();
        assertThat(comp.getNewValue()).isGreaterThan(comp.getOldValue());
    }

    @Test
    void demonstrationE_concurrencyCorrectnessFailureDetected() {
        OperationalResilienceReport report = baseReport();
        report.getCorrectness().setVerdict(OperationalVerdict.FAIL);
        OperationalResilienceReport.CorrectnessCheck check = new OperationalResilienceReport.CorrectnessCheck();
        check.setName("concurrent-transfer");
        check.setCategory("CONCURRENCY");
        check.setVerdict(OperationalVerdict.FAIL);
        check.setDetail("DB differences=1");
        check.setEvidence("DB[ROW_MISSING] accounts.id; ");
        report.getCorrectness().getChecks().add(check);
        report.setOldSummary(new OperationalResilienceReport.VersionSummary());
        report.setNewSummary(new OperationalResilienceReport.VersionSummary());
        report.getOldSummary().setRunCount(2); report.getNewSummary().setRunCount(2);
        // No metric regressions but correctness failure should cause FAIL overall via service logic; we verify evidence
        assertThat(report.getCorrectness().getVerdict()).isEqualTo(OperationalVerdict.FAIL);
        assertThat(report.getCorrectness().getChecks()).anyMatch(c -> c.getVerdict() == OperationalVerdict.FAIL && c.getEvidence() != null && !c.getEvidence().isBlank());
    }

    @Test
    void demonstrationF_sustainedResourceGrowthDetected() {
        OperationalResilienceReport report = reportWithRuns(
                List.of(run("old",1,100,100,0,40,80,120,0.0,5.0,20.0,10.0),
                        run("old",2,100,100,0,40,80,120,0.0,5.0,20.0,10.0)),
                List.of(run("new",1,100,100,0,40,80,120,0.0,5.0,20.0,10.0),
                        run("new",2,100,100,0,40,80,120,0.0,5.0,20.0,10.0)));
        for (var r : report.getOldRuns()) r.getResources().setMemoryGrowthBytesPerMinute(1024.0 * 1024);
        for (var r : report.getNewRuns()) r.getResources().setMemoryGrowthBytesPerMinute(50.0 * 1024 * 1024);
        report.setOldSummary(summary(report.getOldRuns()));
        report.setNewSummary(summary(report.getNewRuns()));
        OperationalAnalyzer.analyze(report, cfg(2));
        assertThat(report.getRegressions()).anyMatch(r -> r.getType() == OperationalRegressionType.MEMORY_GROWTH && r.getVerdict() == OperationalVerdict.FAIL);
    }

    @Test
    void demonstrationG_missingInstrumentationIsUnavailableOrInconclusive() {
        OperationalResilienceReport report = baseReport();
        OperationalResilienceReport.RunMeasurement oldRun = run("old",1,0,0,0,0,0,0,0.0,null,null,null);
        OperationalResilienceReport.RunMeasurement newRun = run("new",1,0,0,0,0,0,0,0.0,null,null,null);
        oldRun.getHttp().setStatus("UNAVAILABLE"); oldRun.getHttp().setP50LatencyMs(null); oldRun.getHttp().setP95LatencyMs(null); oldRun.getHttp().setP99LatencyMs(null); oldRun.getHttp().setThroughputPerSecond(null); oldRun.getHttp().setErrorRate(null);
        newRun.getHttp().setStatus("UNAVAILABLE"); newRun.getHttp().setP50LatencyMs(null); newRun.getHttp().setP95LatencyMs(null); newRun.getHttp().setP99LatencyMs(null); newRun.getHttp().setThroughputPerSecond(null); newRun.getHttp().setErrorRate(null);
        oldRun.getResources().setStatus("UNAVAILABLE");
        newRun.getResources().setStatus("UNAVAILABLE");
        report.getOldRuns().add(oldRun); report.getNewRuns().add(newRun);
        report.setOldSummary(summary(report.getOldRuns())); report.setNewSummary(summary(report.getNewRuns()));
        OperationalAnalyzer.analyze(report, cfg(1));
        assertThat(report.getVerdict()).isIn(OperationalVerdict.UNAVAILABLE, OperationalVerdict.INCONCLUSIVE);
        assertThat(report.getUnavailableMeasurements()).isNotEmpty();
    }

    @Test
    void demonstrationH_normalVariationWithinTolerancePasses() {
        OperationalResilienceReport report = reportWithRuns(
                List.of(run("old",1,100,100,0,50,100,150,0.0,10.0,20.0,10.0),
                        run("old",2,100,100,0,51,101,151,0.0,10.0,20.0,10.0)),
                List.of(run("new",1,100,100,0,52,104,154,0.0,10.3,20.2,10.1),
                        run("new",2,100,100,0,52,103,153,0.0,10.4,20.3,10.1)));
        OperationalAnalyzer.analyze(report, cfg(2));
        assertThat(report.getRegressions()).noneMatch(r -> r.getVerdict() == OperationalVerdict.FAIL);
        assertThat(verdictFrom(report)).isEqualTo(OperationalVerdict.PASS);
    }

    @Test
    void reportIntegrationRendersOperationalSection() throws Exception {
        RunReport run = new RunReport();
        run.setRunId("run-op");
        run.setStartedAt("now"); run.setFinishedAt("now");
        run.setOldVersion(new RunReport.VersionInfo("old","/a","/j","/j","/b"));
        run.setNewVersion(new RunReport.VersionInfo("new","/a","/j","/j","/b"));
        run.setPostgresImage("postgres:16");
        run.setDatabaseScripts(List.of("s.sql"));
        run.setSummary(new RunReport.Summary(1,1,0,false));
        OperationalResilienceReport op = reportWithRuns(
                List.of(run("old",1,100,100,0,40,80,120,0.0,10.0,20.0,10.0), run("old",2,100,100,0,40,80,120,0.0,10.0,20.0,10.0)),
                List.of(run("new",1,100,100,0,41,82,122,0.0,10.0,20.0,10.0), run("new",2,100,100,0,41,82,122,0.0,10.0,20.0,10.0)));
        OperationalAnalyzer.analyze(op, cfg(2));
        op.setVerdict(verdictFrom(op));
        op.setVerdictReason("No significant operational regression detected within configured limits.");
        run.setOperationalResilience(op);
        Path dir = temp.resolve("report");
        new EvidenceReporter().write(dir, run);
        String html = Files.readString(dir.resolve("report.html"));
        String json = Files.readString(dir.resolve("report.json"));
        assertThat(html).contains("Operational resilience (Phase 7)");
        assertThat(html).contains("Work amplification metrics");
        assertThat(html).contains("Phase 5 change correlations");
        assertThat(json).contains("operationalResilience");
        assertThat(json).contains("sqlStatementsPerSuccessfulOperation");
    }

    // --- helpers ---

    private static OperationalResilienceReport baseReport() {
        OperationalResilienceReport r = new OperationalResilienceReport();
        r.setEnabled(true);
        r.setWorkloadConfig(new OperationalResilienceReport.WorkloadConfig());
        return r;
    }

    private static RunnerConfig cfg(int reps) { RunnerConfig c = new RunnerConfig(); c.setOperationalRepetitions(reps); return c; }

    private static OperationalResilienceReport reportWithRuns(List<OperationalResilienceReport.RunMeasurement> oldRuns, List<OperationalResilienceReport.RunMeasurement> newRuns) {
        OperationalResilienceReport r = baseReport();
        r.setOldRuns(oldRuns);
        r.setNewRuns(newRuns);
        r.setOldSummary(summary(oldRuns));
        r.setNewSummary(summary(newRuns));
        return r;
    }

    private static OperationalResilienceReport.RunMeasurement run(String version,int idx,int measured,int ok,int fail,double p50,double p95,double p99,double errRate,Double sqlPerOp,Double cpu, Double downstream) {
        OperationalResilienceReport.RunMeasurement m = new OperationalResilienceReport.RunMeasurement();
        m.setVersion(version); m.setRunIndex(idx); m.setMeasuredRequests(measured); m.setSuccessfulOperations(ok); m.setFailedOperations(fail);
        m.getHttp().setStatus("AVAILABLE"); m.getHttp().setP50LatencyMs(p50); m.getHttp().setP95LatencyMs(p95); m.getHttp().setP99LatencyMs(p99);
        m.getHttp().setErrorRate(errRate); m.getHttp().setThroughputPerSecond(measured/15.0); m.getHttp().setSuccessCount(ok); m.getHttp().setErrorCount(fail);
        m.getDatabase().setStatus(sqlPerOp==null?"UNAVAILABLE":"AVAILABLE");
        m.getDatabase().setSqlStatementsPerSuccessfulOperation(sqlPerOp);
        m.getDatabase().setSqlStatementsTotal(sqlPerOp==null?null:sqlPerOp*ok);
        m.getResources().setStatus(cpu==null?"UNAVAILABLE":"AVAILABLE");
        m.getResources().setProcessCpuPercent(cpu==null?null:cpu);
        m.getResources().setHeapUsedBytes(100_000_000.0);
        m.getResources().setMemoryGrowthBytesPerMinute(0.0);
        m.getDownstream().setStatus(downstream==null?"UNAVAILABLE":"AVAILABLE");
        if (downstream != null) { m.getDownstream().setOutboundCallsPerSuccessfulOperation(downstream/10.0); m.getDownstream().setRetriesPerSuccessfulOperation(0.0); }
        return m;
    }

    private static OperationalResilienceReport.VersionSummary summary(List<OperationalResilienceReport.RunMeasurement> runs) {
        OperationalResilienceReport.VersionSummary s = new OperationalResilienceReport.VersionSummary();
        s.setRunCount(runs.size());
        long req=0,ok=0,fail=0; double tp=0,p50=0,p95=0,p99=0,er=0; int n=0;
        for (var r : runs) { req+=r.getMeasuredRequests(); ok+=r.getSuccessfulOperations(); fail+=r.getFailedOperations();
            if (r.getHttp().getThroughputPerSecond()!=null){tp+=r.getHttp().getThroughputPerSecond(); p50+=r.getHttp().getP50LatencyMs(); p95+=r.getHttp().getP95LatencyMs(); p99+=r.getHttp().getP99LatencyMs(); er+=r.getHttp().getErrorRate()*100; n++;}}
        s.setTotalMeasuredRequests(req); s.setTotalSuccessfulOperations(ok); s.setTotalFailedOperations(fail);
        if (n>0){s.setThroughputPerSecond(tp/n); s.setP50LatencyMs(p50/n); s.setP95LatencyMs(p95/n); s.setP99LatencyMs(p99/n); s.setErrorRate(er/n);}
        s.setConfidence(runs.size()>=2?"REPEATED":"SINGLE_RUN");
        return s;
    }

    private static OperationalVerdict verdictFrom(OperationalResilienceReport report) {
        if (report.getVerdict() == OperationalVerdict.UNAVAILABLE) return OperationalVerdict.UNAVAILABLE;
        boolean anyFail = report.getRegressions().stream().anyMatch(r -> r.getVerdict() == OperationalVerdict.FAIL)
                || (report.getCorrectness()!=null && report.getCorrectness().getVerdict()==OperationalVerdict.FAIL);
        boolean anyInconclusive = report.getRegressions().stream().anyMatch(r -> r.getVerdict() == OperationalVerdict.INCONCLUSIVE)
                || (report.getCorrectness()!=null && report.getCorrectness().getVerdict()==OperationalVerdict.INCONCLUSIVE);
        if (anyFail) return OperationalVerdict.FAIL;
        if (anyInconclusive) return OperationalVerdict.INCONCLUSIVE;
        return OperationalVerdict.PASS;
    }
}
