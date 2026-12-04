package com.twincheck.invariant;

import java.util.ArrayList;
import java.util.List;

public final class InvariantEvaluation {
    private String name;
    private String severity;
    private String description;
    private String sql;
    private String condition;
    private VersionResult oldVersion;
    private VersionResult newVersion;
    /** Equivalent behaviour / Behavioural difference / Invariant violation / Inconclusive */
    private String classification;
    private String detail;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getSql() { return sql; }
    public void setSql(String sql) { this.sql = sql; }
    public String getCondition() { return condition; }
    public void setCondition(String condition) { this.condition = condition; }
    public VersionResult getOldVersion() { return oldVersion; }
    public void setOldVersion(VersionResult oldVersion) { this.oldVersion = oldVersion; }
    public VersionResult getNewVersion() { return newVersion; }
    public void setNewVersion(VersionResult newVersion) { this.newVersion = newVersion; }
    public String getClassification() { return classification; }
    public void setClassification(String classification) { this.classification = classification; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }

    public static final class VersionResult {
        private boolean passed;
        private boolean inconclusive;
        private int violatingRowCount;
        private List<String> violatingRows = new ArrayList<>();
        private String error;

        public boolean isPassed() { return passed; }
        public void setPassed(boolean passed) { this.passed = passed; }
        public boolean isInconclusive() { return inconclusive; }
        public void setInconclusive(boolean inconclusive) { this.inconclusive = inconclusive; }
        public int getViolatingRowCount() { return violatingRowCount; }
        public void setViolatingRowCount(int violatingRowCount) { this.violatingRowCount = violatingRowCount; }
        public List<String> getViolatingRows() { return violatingRows; }
        public void setViolatingRows(List<String> violatingRows) { this.violatingRows = violatingRows; }
        public String getError() { return error; }
        public void setError(String error) { this.error = error; }
    }
}
