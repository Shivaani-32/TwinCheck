package com.twincheck.report;

import com.twincheck.dbstate.ScenarioDatabaseResult;
import com.twincheck.dbstate.TableSnapshot;
import com.twincheck.invariant.InvariantEvaluation;
import com.twincheck.scenario.RecordedExchange;
import com.twincheck.scenario.ScenarioExecutor.ScenarioResult;
import com.twincheck.scenario.StepResult;

import java.util.*;

/** Builds an additive, evidence-based coverage map from an already-assembled RunReport. */
public final class CoverageBuilder {

    private CoverageBuilder() {}

    public static CoverageReport build(RunReport report, boolean snapshotAllTables) {
        CoverageReport coverage = new CoverageReport();
        coverage.setPhases(buildPhases(report));
        coverage.setScenarios(buildScenarioCoverage(report));
        coverage.setEndpoints(buildEndpoints(report));
        coverage.setDatabase(buildDatabaseCoverage(report, snapshotAllTables));
        coverage.setInvariants(buildInvariantCoverage(report));
        coverage.setNotes(buildNotes(report));
        return coverage;
    }

    private static List<CoverageReport.PhaseCoverage> buildPhases(RunReport report) {
        List<CoverageReport.PhaseCoverage> phases = new ArrayList<>();

        int scenarioCount = report.getScenarios() == null ? 0 : report.getScenarios().size();
        int httpDiffs = report.getDifferences() == null ? 0 : report.getDifferences().size();
        int dbDiffs = report.getDatabaseResults() == null ? 0
                : report.getDatabaseResults().stream().mapToInt(r -> r.differences() == null ? 0 : r.differences().size()).sum();

        if (scenarioCount > 0) {
            phases.add(new CoverageReport.PhaseCoverage("Phase 1: HTTP differential",
                    httpDiffs > 0 ? "FAIL" : "PASS",
                    scenarioCount + " scenario(s) executed, " + httpDiffs + " HTTP difference(s)"));
            phases.add(new CoverageReport.PhaseCoverage("Phase 2: Database end-state",
                    dbDiffs > 0 ? "FAIL" : "PASS",
                    report.getDatabaseResults() == null ? "0 DB comparison(s)" : report.getDatabaseResults().size() + " scenario DB comparison(s), " + dbDiffs + " DB difference(s)"));
        } else {
            phases.add(new CoverageReport.PhaseCoverage("Phase 1: HTTP differential", "NOT_RUN", "No scenarios executed"));
            phases.add(new CoverageReport.PhaseCoverage("Phase 2: Database end-state", "NOT_RUN", "No scenarios executed"));
        }

        // Phase 3 is adversarial generation capability; we can only report observed evidence.
        boolean adversarialObserved = report.getScenarios() != null && report.getScenarios().stream()
                .anyMatch(s -> s != null && s.name() != null && (s.name().toLowerCase().contains("adversarial") || s.name().toLowerCase().contains("retry") || s.name().toLowerCase().contains("concurrent") || s.name().toLowerCase().contains("boundary")));
        if (scenarioCount > 0) {
            phases.add(new CoverageReport.PhaseCoverage("Phase 3: Adversarial scenarios",
                    adversarialObserved ? (httpDiffs + dbDiffs > 0 ? "FAIL" : "PASS") : "NOT_RUN",
                    adversarialObserved ? "Adversarial-style scenarios observed in executed scenario names" : "No adversarial scenarios observed (enable --adversarial to generate)"));
        } else {
            phases.add(new CoverageReport.PhaseCoverage("Phase 3: Adversarial scenarios", "NOT_RUN", "No scenarios executed"));
        }

        if (report.isMigrationAware()) {
            FinalAssessment a = report.getFinalAssessment();
            String mig = a != null && a.getMigrationExecution() != null ? a.getMigrationExecution() : "UNKNOWN";
            String schema = a != null && a.getSchemaCompatibility() != null ? a.getSchemaCompatibility() : "UNKNOWN";
            String data = a != null && a.getDataPreservation() != null ? a.getDataPreservation() : "UNKNOWN";
            String overall = "FAIL".equalsIgnoreCase(mig) || "FAIL".equalsIgnoreCase(schema) || "FAIL".equalsIgnoreCase(data) ? "FAIL" : "PASS";
            phases.add(new CoverageReport.PhaseCoverage("Phase 4: Migration-aware",
                    overall,
                    "migration=" + mig + ", schema=" + schema + ", dataPreservation=" + data));
        } else {
            phases.add(new CoverageReport.PhaseCoverage("Phase 4: Migration-aware", "NOT_RUN", "Not a migration-aware run"));
        }

        if (report.getImpactEvidencePack() != null) {
            int correlations = report.getImpactEvidencePack().getCorrelations() == null ? 0 : report.getImpactEvidencePack().getCorrelations().size();
            phases.add(new CoverageReport.PhaseCoverage("Phase 5: Impact evidence",
                    correlations > 0 ? "WARN" : "PASS",
                    correlations + " correlation(s) reported; correlation does not prove causation"));
        } else {
            phases.add(new CoverageReport.PhaseCoverage("Phase 5: Impact evidence", "NOT_RUN", "Impact analysis not enabled"));
        }

        if (report.getStateCompatibility() != null && report.getStateCompatibility().isEnabled()) {
            var entries = report.getStateCompatibility().getEntries();
            long fail = entries == null ? 0 : entries.stream().filter(e -> "FAIL".equalsIgnoreCase(String.valueOf(e.getVerdict()))).count();
            long inconclusive = entries == null ? 0 : entries.stream().filter(e -> "INCONCLUSIVE".equalsIgnoreCase(String.valueOf(e.getVerdict()))).count();
            String status = fail > 0 ? "FAIL" : inconclusive > 0 ? "INCONCLUSIVE" : "PASS";
            phases.add(new CoverageReport.PhaseCoverage("Phase 6A: Redis state compatibility",
                    status, (entries == null ? 0 : entries.size()) + " entry(ies), " + fail + " fail, " + inconclusive + " inconclusive"));
        } else {
            phases.add(new CoverageReport.PhaseCoverage("Phase 6A: Redis state compatibility", "NOT_RUN", "State compatibility not enabled"));
        }

        if (report.getOperationalResilience() != null && report.getOperationalResilience().isEnabled()) {
            String v = report.getOperationalResilience().getVerdict() == null ? "UNAVAILABLE" : report.getOperationalResilience().getVerdict().name();
            phases.add(new CoverageReport.PhaseCoverage("Phase 7: Operational resilience",
                    v, report.getOperationalResilience().getVerdictReason() == null ? "Operational analysis present" : report.getOperationalResilience().getVerdictReason()));
        } else {
            phases.add(new CoverageReport.PhaseCoverage("Phase 7: Operational resilience", "NOT_RUN", "Operational resilience not enabled"));
        }

        return phases;
    }

    private static CoverageReport.ScenarioCoverage buildScenarioCoverage(RunReport report) {
        CoverageReport.ScenarioCoverage sc = new CoverageReport.ScenarioCoverage();
        List<ScenarioResult> scenarios = report.getScenarios() == null ? List.of() : report.getScenarios();
        sc.setTotalExecuted(scenarios.size());
        List<String> names = new ArrayList<>();
        int httpDiff = 0;
        int dbDiff = 0;
        int adversarial = 0;
        Set<String> dbDiffScenarios = new HashSet<>();
        if (report.getDatabaseResults() != null) {
            for (ScenarioDatabaseResult dbr : report.getDatabaseResults()) {
                if (dbr.differences() != null && !dbr.differences().isEmpty()) dbDiffScenarios.add(dbr.scenarioName());
            }
        }
        for (ScenarioResult sr : scenarios) {
            if (sr == null) continue;
            names.add(sr.name());
            if (sr.differences() != null && !sr.differences().isEmpty()) httpDiff++;
            if (sr.name() != null) {
                String n = sr.name().toLowerCase();
                if (n.contains("adversarial") || n.contains("retry") || n.contains("concurrent") || n.contains("boundary") || n.contains("invalid")) {
                    adversarial++;
                }
            }
            if (dbDiffScenarios.contains(sr.name())) dbDiff++;
        }
        sc.setScenarioNames(names);
        sc.setWithHttpDifferences(httpDiff);
        sc.setWithDatabaseDifferences(dbDiff);
        sc.setAdversarial(adversarial);
        return sc;
    }

    private static List<CoverageReport.EndpointCoverage> buildEndpoints(RunReport report) {
        Map<String, CoverageReport.EndpointCoverage> byKey = new LinkedHashMap<>();
        if (report.getScenarios() == null) return List.of();
        for (ScenarioResult sr : report.getScenarios()) {
            if (sr == null || sr.steps() == null) continue;
            for (StepResult step : sr.steps()) {
                if (step == null) continue;
                RecordedExchange ex = step.oldExchange() != null ? step.oldExchange() : step.newExchange();
                if (ex == null) continue;
                String method = ex.method() == null ? "UNKNOWN" : ex.method().toUpperCase();
                String path = ex.path() == null ? "" : ex.path();
                String key = method + " " + path;
                CoverageReport.EndpointCoverage ec = byKey.get(key);
                if (ec == null) {
                    ec = new CoverageReport.EndpointCoverage(method, path, 0, new ArrayList<>());
                    byKey.put(key, ec);
                }
                ec.setHitCount(ec.getHitCount() + 1);
                if (sr.name() != null && !ec.getScenarios().contains(sr.name())) {
                    ec.getScenarios().add(sr.name());
                }
            }
        }
        return new ArrayList<>(byKey.values());
    }

    private static CoverageReport.DatabaseCoverage buildDatabaseCoverage(RunReport report, boolean snapshotAllTables) {
        CoverageReport.DatabaseCoverage dc = new CoverageReport.DatabaseCoverage();
        dc.setSnapshotAllTables(snapshotAllTables);
        Map<String, CoverageReport.TableCoverage> tables = new LinkedHashMap<>();
        if (report.getDatabaseResults() != null) {
            for (ScenarioDatabaseResult dbr : report.getDatabaseResults()) {
                observeSnapshots(tables, dbr.oldSnapshot(), true);
                observeSnapshots(tables, dbr.newSnapshot(), false);
            }
        }
        // Totals are max rows observed per table across scenarios to avoid double counting.
        int tOld = 0, tNew = 0;
        for (CoverageReport.TableCoverage tc : tables.values()) {
            tOld += tc.getMaxRowsObservedOld();
            tNew += tc.getMaxRowsObservedNew();
        }
        dc.setTables(new ArrayList<>(tables.values()));
        dc.setTablesObserved(tables.size());
        dc.setTotalRowsObservedOld(tOld);
        dc.setTotalRowsObservedNew(tNew);
        return dc;
    }

    private static void observeSnapshots(Map<String, CoverageReport.TableCoverage> tables, List<TableSnapshot> snapshots, boolean old) {
        if (snapshots == null) return;
        for (TableSnapshot ts : snapshots) {
            if (ts == null || ts.table() == null) continue;
            CoverageReport.TableCoverage tc = tables.get(ts.table());
            if (tc == null) {
                tc = new CoverageReport.TableCoverage(ts.table(), new ArrayList<>(), 0, 0);
                tables.put(ts.table(), tc);
            }
            if (ts.columns() != null) {
                for (String col : ts.columns().keySet()) {
                    if (col != null && !tc.getColumnsObserved().contains(col)) tc.getColumnsObserved().add(col);
                }
            }
            int rows = ts.rows() == null ? 0 : ts.rows().size();
            if (old) tc.setMaxRowsObservedOld(Math.max(tc.getMaxRowsObservedOld(), rows));
            else tc.setMaxRowsObservedNew(Math.max(tc.getMaxRowsObservedNew(), rows));
        }
    }

    private static CoverageReport.InvariantCoverage buildInvariantCoverage(RunReport report) {
        CoverageReport.InvariantCoverage ic = new CoverageReport.InvariantCoverage();
        List<InvariantEvaluation> inv = report.getInvariantResults();
        if (inv == null) return ic;
        ic.setTotal(inv.size());
        for (InvariantEvaluation e : inv) {
            if (e == null) continue;
            String cls = e.getClassification() == null ? "" : e.getClassification().toUpperCase();
            if (cls.contains("EQUIVALENT")) ic.setPassed(ic.getPassed() + 1);
            else if (cls.contains("INCONCLUSIVE")) ic.setInconclusive(ic.getInconclusive() + 1);
            else if (!cls.isBlank()) ic.setFailed(ic.getFailed() + 1);
            else {
                // Fallback: derive from version results
                boolean oldOk = e.getOldVersion() != null && e.getOldVersion().isPassed();
                boolean newOk = e.getNewVersion() != null && e.getNewVersion().isPassed();
                boolean anyInconclusive = (e.getOldVersion() != null && e.getOldVersion().isInconclusive())
                        || (e.getNewVersion() != null && e.getNewVersion().isInconclusive());
                if (anyInconclusive) ic.setInconclusive(ic.getInconclusive() + 1);
                else if (oldOk && newOk) ic.setPassed(ic.getPassed() + 1);
                else ic.setFailed(ic.getFailed() + 1);
            }
        }
        return ic;
    }

    private static List<String> buildNotes(RunReport report) {
        List<String> notes = new ArrayList<>();
        notes.add("Coverage is evidence-based and observed during this run; it is not proof of total application coverage.");
        notes.add("Endpoints are collected from executed HTTP exchanges (method + path as recorded).");
        notes.add("Database coverage reflects tables/columns observed in snapshots; tables outside snapshot scope are not reported.");
        if (report.getScenarios() == null || report.getScenarios().isEmpty()) {
            notes.add("No functional scenarios were executed in this run.");
        }
        return notes;
    }
}
