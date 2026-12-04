package com.twincheck.report;

import java.util.ArrayList;
import java.util.List;

/** Additive, evidence-based coverage summary. "Observed" means exercised during this run. */
public final class CoverageReport {
    private List<PhaseCoverage> phases = new ArrayList<>();
    private ScenarioCoverage scenarios = new ScenarioCoverage();
    private List<EndpointCoverage> endpoints = new ArrayList<>();
    private DatabaseCoverage database = new DatabaseCoverage();
    private InvariantCoverage invariants = new InvariantCoverage();
    private List<String> notes = new ArrayList<>();

    public List<PhaseCoverage> getPhases() { return phases; }
    public void setPhases(List<PhaseCoverage> phases) { this.phases = phases; }
    public ScenarioCoverage getScenarios() { return scenarios; }
    public void setScenarios(ScenarioCoverage scenarios) { this.scenarios = scenarios; }
    public List<EndpointCoverage> getEndpoints() { return endpoints; }
    public void setEndpoints(List<EndpointCoverage> endpoints) { this.endpoints = endpoints; }
    public DatabaseCoverage getDatabase() { return database; }
    public void setDatabase(DatabaseCoverage database) { this.database = database; }
    public InvariantCoverage getInvariants() { return invariants; }
    public void setInvariants(InvariantCoverage invariants) { this.invariants = invariants; }
    public List<String> getNotes() { return notes; }
    public void setNotes(List<String> notes) { this.notes = notes; }

    public static final class PhaseCoverage {
        private String phase;
        private String status; // PASS, FAIL, INCONCLUSIVE, UNAVAILABLE, NOT_RUN
        private String detail;

        public PhaseCoverage() {}
        public PhaseCoverage(String phase, String status, String detail) {
            this.phase = phase;
            this.status = status;
            this.detail = detail;
        }
        public String getPhase() { return phase; }
        public void setPhase(String phase) { this.phase = phase; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
    }

    public static final class ScenarioCoverage {
        private int totalExecuted;
        private int withHttpDifferences;
        private int withDatabaseDifferences;
        private int adversarial; // best-effort: name/metadata heuristic not available; keep 0 unless marked
        private List<String> scenarioNames = new ArrayList<>();

        public int getTotalExecuted() { return totalExecuted; }
        public void setTotalExecuted(int totalExecuted) { this.totalExecuted = totalExecuted; }
        public int getWithHttpDifferences() { return withHttpDifferences; }
        public void setWithHttpDifferences(int withHttpDifferences) { this.withHttpDifferences = withHttpDifferences; }
        public int getWithDatabaseDifferences() { return withDatabaseDifferences; }
        public void setWithDatabaseDifferences(int withDatabaseDifferences) { this.withDatabaseDifferences = withDatabaseDifferences; }
        public int getAdversarial() { return adversarial; }
        public void setAdversarial(int adversarial) { this.adversarial = adversarial; }
        public List<String> getScenarioNames() { return scenarioNames; }
        public void setScenarioNames(List<String> scenarioNames) { this.scenarioNames = scenarioNames; }
    }

    public static final class EndpointCoverage {
        private String method;
        private String path;
        private int hitCount;
        private List<String> scenarios = new ArrayList<>();

        public EndpointCoverage() {}
        public EndpointCoverage(String method, String path, int hitCount, List<String> scenarios) {
            this.method = method;
            this.path = path;
            this.hitCount = hitCount;
            this.scenarios = scenarios;
        }
        public String getMethod() { return method; }
        public void setMethod(String method) { this.method = method; }
        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
        public int getHitCount() { return hitCount; }
        public void setHitCount(int hitCount) { this.hitCount = hitCount; }
        public List<String> getScenarios() { return scenarios; }
        public void setScenarios(List<String> scenarios) { this.scenarios = scenarios; }
    }

    public static final class DatabaseCoverage {
        private boolean snapshotAllTables;
        private int tablesObserved;
        private int totalRowsObservedOld;
        private int totalRowsObservedNew;
        private List<TableCoverage> tables = new ArrayList<>();

        public boolean isSnapshotAllTables() { return snapshotAllTables; }
        public void setSnapshotAllTables(boolean snapshotAllTables) { this.snapshotAllTables = snapshotAllTables; }
        public int getTablesObserved() { return tablesObserved; }
        public void setTablesObserved(int tablesObserved) { this.tablesObserved = tablesObserved; }
        public int getTotalRowsObservedOld() { return totalRowsObservedOld; }
        public void setTotalRowsObservedOld(int totalRowsObservedOld) { this.totalRowsObservedOld = totalRowsObservedOld; }
        public int getTotalRowsObservedNew() { return totalRowsObservedNew; }
        public void setTotalRowsObservedNew(int totalRowsObservedNew) { this.totalRowsObservedNew = totalRowsObservedNew; }
        public List<TableCoverage> getTables() { return tables; }
        public void setTables(List<TableCoverage> tables) { this.tables = tables; }
    }

    public static final class TableCoverage {
        private String table;
        private List<String> columnsObserved = new ArrayList<>();
        private int maxRowsObservedOld;
        private int maxRowsObservedNew;

        public TableCoverage() {}
        public TableCoverage(String table, List<String> columnsObserved, int maxRowsObservedOld, int maxRowsObservedNew) {
            this.table = table;
            this.columnsObserved = columnsObserved;
            this.maxRowsObservedOld = maxRowsObservedOld;
            this.maxRowsObservedNew = maxRowsObservedNew;
        }
        public String getTable() { return table; }
        public void setTable(String table) { this.table = table; }
        public List<String> getColumnsObserved() { return columnsObserved; }
        public void setColumnsObserved(List<String> columnsObserved) { this.columnsObserved = columnsObserved; }
        public int getMaxRowsObservedOld() { return maxRowsObservedOld; }
        public void setMaxRowsObservedOld(int maxRowsObservedOld) { this.maxRowsObservedOld = maxRowsObservedOld; }
        public int getMaxRowsObservedNew() { return maxRowsObservedNew; }
        public void setMaxRowsObservedNew(int maxRowsObservedNew) { this.maxRowsObservedNew = maxRowsObservedNew; }
    }

    public static final class InvariantCoverage {
        private int total;
        private int passed;
        private int failed;
        private int inconclusive;

        public int getTotal() { return total; }
        public void setTotal(int total) { this.total = total; }
        public int getPassed() { return passed; }
        public void setPassed(int passed) { this.passed = passed; }
        public int getFailed() { return failed; }
        public void setFailed(int failed) { this.failed = failed; }
        public int getInconclusive() { return inconclusive; }
        public void setInconclusive(int inconclusive) { this.inconclusive = inconclusive; }
    }
}
