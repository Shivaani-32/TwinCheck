package com.twincheck.report;

import java.util.ArrayList;
import java.util.List;

public final class SqlEvidence {
    private String scenario;
    private String version; // old / new
    private boolean available;
    private String source; // pg_stat_statements, pg_stat_database, unavailable
    private String limitations;
    private boolean queryInstrumentationAvailable;
    private long queryCountDelta;
    private long commitDelta;
    private long rollbackDelta;
    private List<StatementEvidence> statements = new ArrayList<>();

    public String getScenario() { return scenario; }
    public void setScenario(String scenario) { this.scenario = scenario; }
    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public boolean isAvailable() { return available; }
    public void setAvailable(boolean available) { this.available = available; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getLimitations() { return limitations; }
    public void setLimitations(String limitations) { this.limitations = limitations; }
    public boolean isQueryInstrumentationAvailable() { return queryInstrumentationAvailable; }
    public void setQueryInstrumentationAvailable(boolean queryInstrumentationAvailable) { this.queryInstrumentationAvailable = queryInstrumentationAvailable; }
    public long getQueryCountDelta() { return queryCountDelta; }
    public void setQueryCountDelta(long queryCountDelta) { this.queryCountDelta = queryCountDelta; }
    public long getCommitDelta() { return commitDelta; }
    public void setCommitDelta(long commitDelta) { this.commitDelta = commitDelta; }
    public long getRollbackDelta() { return rollbackDelta; }
    public void setRollbackDelta(long rollbackDelta) { this.rollbackDelta = rollbackDelta; }
    public List<StatementEvidence> getStatements() { return statements; }
    public void setStatements(List<StatementEvidence> statements) { this.statements = statements; }

    public static final class StatementEvidence {
        private String query;
        private long calls;
        private long totalTimeMs;
        private long rows;

        public String getQuery() { return query; }
        public void setQuery(String query) { this.query = query; }
        public long getCalls() { return calls; }
        public void setCalls(long calls) { this.calls = calls; }
        public long getTotalTimeMs() { return totalTimeMs; }
        public void setTotalTimeMs(long totalTimeMs) { this.totalTimeMs = totalTimeMs; }
        public long getRows() { return rows; }
        public void setRows(long rows) { this.rows = rows; }
    }
}
