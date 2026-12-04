package com.twincheck.report;

public final class FinalAssessment {
    private String migrationExecution; // PASS / FAIL / NOT_RUN
    private String schemaCompatibility; // PASS / WARN / FAIL / NOT_RUN
    private String dataPreservation;    // PASS / FAIL / NOT_RUN
    private String applicationBehaviour; // PASS / FAIL / NOT_RUN
    private String businessCorrectness;  // PASS / FAIL / INCONCLUSIVE / NOT_RUN
    private String overallUpgradeVerdict; // SAFE / UNSAFE
    private String summary;

    public String getMigrationExecution() { return migrationExecution; }
    public void setMigrationExecution(String migrationExecution) { this.migrationExecution = migrationExecution; }
    public String getSchemaCompatibility() { return schemaCompatibility; }
    public void setSchemaCompatibility(String schemaCompatibility) { this.schemaCompatibility = schemaCompatibility; }
    public String getDataPreservation() { return dataPreservation; }
    public void setDataPreservation(String dataPreservation) { this.dataPreservation = dataPreservation; }
    public String getApplicationBehaviour() { return applicationBehaviour; }
    public void setApplicationBehaviour(String applicationBehaviour) { this.applicationBehaviour = applicationBehaviour; }
    public String getBusinessCorrectness() { return businessCorrectness; }
    public void setBusinessCorrectness(String businessCorrectness) { this.businessCorrectness = businessCorrectness; }
    public String getOverallUpgradeVerdict() { return overallUpgradeVerdict; }
    public void setOverallUpgradeVerdict(String overallUpgradeVerdict) { this.overallUpgradeVerdict = overallUpgradeVerdict; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
}
