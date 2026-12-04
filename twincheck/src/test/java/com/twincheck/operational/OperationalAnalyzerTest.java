package com.twincheck.operational;

import com.twincheck.config.RunnerConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OperationalAnalyzerTest {

    @Test
    void detectsLatencyAndSqlAmplificationFromActualMeasurements() {
        OperationalResilienceReport report = baseReport();
        report.getOldRuns().add(run("old", 1, 100, 100, 0, 40, 80, 120, 0.0, 10.0, 1.0));
        report.getOldRuns().add(run("old", 2, 100, 100, 0, 42, 82, 125, 0.0, 10.0, 1.0));
        report.getNewRuns().add(run("new", 1, 100, 100, 0, 70, 160, 220, 0.0, 30.0, 1.0));
        report.getNewRuns().add(run("new", 2, 100, 100, 0, 72, 165, 230, 0.0, 32.0, 1.0));
        report.setOldSummary(summary(report.getOldRuns()));
        report.setNewSummary(summary(report.getNewRuns()));

        RunnerConfig config = new RunnerConfig();
        config.setOperationalRepetitions(2);
        OperationalAnalyzer.analyze(report, config);

        assertThat(report.getComparisons()).anyMatch(c -> "p95LatencyMs".equals(c.getMetric()) && "COMPARED".equals(c.getStatus()));
        assertThat(report.getWorkAmplification()).anyMatch(f -> "sqlStatementsPerSuccessfulOperation".equals(f.getMetric())
                && "COMPARED".equals(f.getStatus()) && f.getNewPerOperation() > f.getOldPerOperation());
        assertThat(report.getRegressions()).anyMatch(r -> r.getType() == OperationalRegressionType.LATENCY_REGRESSION && r.getVerdict() == OperationalVerdict.FAIL);
        assertThat(report.getRegressions()).anyMatch(r -> r.getType() == OperationalRegressionType.SQL_WORK_AMPLIFICATION && r.getVerdict() == OperationalVerdict.FAIL);
    }

    @Test
    void marksUnavailableWhenMetricMissing() {
        OperationalResilienceReport report = baseReport();
        OperationalResilienceReport.RunMeasurement oldRun = run("old", 1, 100, 100, 0, 40, 80, 120, 0.0, null, 1.0);
        OperationalResilienceReport.RunMeasurement newRun = run("new", 1, 100, 100, 0, 41, 82, 121, 0.0, null, 1.0);
        oldRun.getDatabase().setStatus("UNAVAILABLE");
        oldRun.getDatabase().setSqlStatementsPerSuccessfulOperation(null);
        newRun.getDatabase().setStatus("UNAVAILABLE");
        newRun.getDatabase().setSqlStatementsPerSuccessfulOperation(null);
        report.getOldRuns().add(oldRun);
        report.getNewRuns().add(newRun);
        report.setOldSummary(summary(report.getOldRuns()));
        report.setNewSummary(summary(report.getNewRuns()));

        OperationalAnalyzer.analyze(report, new RunnerConfig());
        assertThat(report.getComparisons()).anyMatch(c -> "sqlStatementsPerSuccessfulOperation".equals(c.getMetric()) && "UNAVAILABLE".equals(c.getStatus()));
        assertThat(report.getUnavailableMeasurements()).anyMatch(u -> u.contains("sqlStatementsPerSuccessfulOperation"));
    }

    @Test
    void singleRunRegressionIsInconclusiveNotFail() {
        OperationalResilienceReport report = baseReport();
        report.getOldRuns().add(run("old", 1, 100, 100, 0, 40, 80, 120, 0.0, 10.0, 1.0));
        report.getNewRuns().add(run("new", 1, 100, 100, 0, 90, 200, 300, 0.0, 30.0, 1.0));
        report.setOldSummary(summary(report.getOldRuns()));
        report.setNewSummary(summary(report.getNewRuns()));

        OperationalAnalyzer.analyze(report, new RunnerConfig());
        assertThat(report.getRegressions()).isNotEmpty();
        assertThat(report.getRegressions()).allMatch(r -> r.getVerdict() == OperationalVerdict.INCONCLUSIVE);
    }

    @Test
    void normalVariationWithinTolerancePasses() {
        OperationalResilienceReport report = baseReport();
        report.getOldRuns().add(run("old", 1, 100, 100, 0, 50, 100, 150, 0.0, 10.0, 1.0));
        report.getOldRuns().add(run("old", 2, 100, 100, 0, 52, 102, 152, 0.0, 10.0, 1.0));
        report.getNewRuns().add(run("new", 1, 100, 100, 0, 53, 105, 155, 0.0, 10.5, 1.0));
        report.getNewRuns().add(run("new", 2, 100, 100, 0, 54, 106, 156, 0.0, 10.2, 1.0));
        report.setOldSummary(summary(report.getOldRuns()));
        report.setNewSummary(summary(report.getNewRuns()));

        OperationalAnalyzer.analyze(report, new RunnerConfig());
        assertThat(report.getRegressions()).noneMatch(r -> r.getVerdict() == OperationalVerdict.FAIL);
    }

    private static OperationalResilienceReport baseReport() {
        OperationalResilienceReport r = new OperationalResilienceReport();
        r.setEnabled(true);
        r.setWorkloadConfig(new OperationalResilienceReport.WorkloadConfig());
        return r;
    }

    private static OperationalResilienceReport.RunMeasurement run(String version, int idx, int measured, int ok, int fail,
                                                                   double p50, double p95, double p99, double errRate,
                                                                   Double sqlPerOp, Double cpu) {
        OperationalResilienceReport.RunMeasurement m = new OperationalResilienceReport.RunMeasurement();
        m.setVersion(version);
        m.setRunIndex(idx);
        m.setMeasuredRequests(measured);
        m.setSuccessfulOperations(ok);
        m.setFailedOperations(fail);
        m.getHttp().setStatus("AVAILABLE");
        m.getHttp().setP50LatencyMs(p50);
        m.getHttp().setP95LatencyMs(p95);
        m.getHttp().setP99LatencyMs(p99);
        m.getHttp().setErrorRate(errRate);
        m.getHttp().setThroughputPerSecond((double) measured / 15.0);
        m.getHttp().setSuccessCount(ok);
        m.getHttp().setErrorCount(fail);
        m.getDatabase().setStatus(sqlPerOp == null ? "UNAVAILABLE" : "AVAILABLE");
        m.getDatabase().setSqlStatementsPerSuccessfulOperation(sqlPerOp);
        m.getDatabase().setSqlStatementsTotal(sqlPerOp == null ? null : sqlPerOp * ok);
        m.getResources().setStatus(cpu == null ? "UNAVAILABLE" : "AVAILABLE");
        m.getResources().setProcessCpuPercent(cpu == null ? null : cpu * 100);
        m.getDownstream().setStatus("UNAVAILABLE");
        return m;
    }

    private static OperationalResilienceReport.VersionSummary summary(List<OperationalResilienceReport.RunMeasurement> runs) {
        OperationalResilienceReport.VersionSummary s = new OperationalResilienceReport.VersionSummary();
        s.setRunCount(runs.size());
        long req = 0, ok = 0, fail = 0;
        double tp=0,p50=0,p95=0,p99=0,er=0; int n=0;
        for (var r : runs) { req+=r.getMeasuredRequests(); ok+=r.getSuccessfulOperations(); fail+=r.getFailedOperations();
            if (r.getHttp().getThroughputPerSecond()!=null){tp+=r.getHttp().getThroughputPerSecond(); p50+=r.getHttp().getP50LatencyMs(); p95+=r.getHttp().getP95LatencyMs(); p99+=r.getHttp().getP99LatencyMs(); er+=r.getHttp().getErrorRate()*100; n++;}}
        s.setTotalMeasuredRequests(req); s.setTotalSuccessfulOperations(ok); s.setTotalFailedOperations(fail);
        if (n>0){s.setThroughputPerSecond(tp/n); s.setP50LatencyMs(p50/n); s.setP95LatencyMs(p95/n); s.setP99LatencyMs(p99/n); s.setErrorRate(er/n);}
        s.setConfidence(runs.size()>=2?"REPEATED":"SINGLE_RUN");
        return s;
    }
}
