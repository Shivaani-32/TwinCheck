package com.twincheck.preservation;

import java.util.ArrayList;
import java.util.List;

public final class PreservationResult {
    private List<ContractResult> contracts = new ArrayList<>();

    public List<ContractResult> getContracts() { return contracts; }
    public void setContracts(List<ContractResult> contracts) { this.contracts = contracts; }

    public boolean hasFailures() {
        return contracts.stream().anyMatch(c -> !c.isPassed());
    }

    public static final class ContractResult {
        private String table;
        private String primaryKey;
        private List<String> preservedFields = new ArrayList<>();
        private int preMigrationRowCount;
        private int postMigrationRowCount;
        private boolean passed;
        private List<PreservationFinding> findings = new ArrayList<>();

        public String getTable() { return table; }
        public void setTable(String table) { this.table = table; }
        public String getPrimaryKey() { return primaryKey; }
        public void setPrimaryKey(String primaryKey) { this.primaryKey = primaryKey; }
        public List<String> getPreservedFields() { return preservedFields; }
        public void setPreservedFields(List<String> preservedFields) { this.preservedFields = preservedFields; }
        public int getPreMigrationRowCount() { return preMigrationRowCount; }
        public void setPreMigrationRowCount(int preMigrationRowCount) { this.preMigrationRowCount = preMigrationRowCount; }
        public int getPostMigrationRowCount() { return postMigrationRowCount; }
        public void setPostMigrationRowCount(int postMigrationRowCount) { this.postMigrationRowCount = postMigrationRowCount; }
        public boolean isPassed() { return passed; }
        public void setPassed(boolean passed) { this.passed = passed; }
        public List<PreservationFinding> getFindings() { return findings; }
        public void setFindings(List<PreservationFinding> findings) { this.findings = findings; }
    }
}
