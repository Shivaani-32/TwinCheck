package com.twincheck.report;

import com.twincheck.compare.Difference;
import com.twincheck.compare.IgnoredEvidence;
import com.twincheck.dbstate.ScenarioDatabaseResult;
import com.twincheck.impact.ImpactEvidencePack;
import com.twincheck.invariant.InvariantEvaluation;
import com.twincheck.migration.MigrationExecutionResult;
import com.twincheck.preservation.PreservationResult;
import com.twincheck.schema.SchemaComparisonResult;
import com.twincheck.scenario.ScenarioExecutor.ScenarioResult;
import com.twincheck.statecompat.StateCompatibilityReport;
import com.twincheck.operational.OperationalResilienceReport;

import java.util.ArrayList;
import java.util.List;

public final class RunReport {
    private String runId;
    private String startedAt;
    private String finishedAt;
    private VersionInfo oldVersion;
    private VersionInfo newVersion;
    private String postgresImage;
    private List<String> databaseScripts = new ArrayList<>();
    private List<String> normalizationRules = new ArrayList<>();
    private List<ScenarioResult> scenarios = new ArrayList<>();
    private List<Difference> differences = new ArrayList<>();
    private List<IgnoredEvidence> ignoredDifferences = new ArrayList<>();
    private List<String> databaseNormalizationRules = new ArrayList<>();
    private List<ScenarioDatabaseResult> databaseResults = new ArrayList<>();
    private Summary summary;
    private List<String> limitations = new ArrayList<>();

    // Phase 4: migration-aware stateful upgrade verification
    private boolean migrationAware;
    private MigrationExecutionResult migrationExecution;
    private SchemaComparisonResult schemaEvolution;
    private PreservationResult dataPreservation;
    private List<InvariantEvaluation> invariantResults = new ArrayList<>();
    private List<SqlEvidence> sqlEvidence = new ArrayList<>();
    private FinalAssessment finalAssessment;

    // Phase 5: upgrade impact evidence pack
    private ImpactEvidencePack impactEvidencePack;

    // Phase 6A: Redis cross-version state compatibility
    private StateCompatibilityReport stateCompatibility;

    // Phase 7: Operational Regression Attribution & Work Amplification Analysis
    private OperationalResilienceReport operationalResilience;

    // Additive coverage map (observed what was/wasn't tested)
    private CoverageReport coverage;

    // Explicit capability flags
    private CapabilityReport capabilities;

    public record VersionInfo(String role, String sourcePath, String javaExecutable,
                              String jarPath, String buildLog) {
    }

    public record Summary(int scenariosExecuted, int stepsExecuted, int differenceCount,
                          boolean regressionDetected) {
    }

    public String getRunId() {
        return runId;
    }

    public void setRunId(String runId) {
        this.runId = runId;
    }

    public String getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(String startedAt) {
        this.startedAt = startedAt;
    }

    public String getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(String finishedAt) {
        this.finishedAt = finishedAt;
    }

    public VersionInfo getOldVersion() {
        return oldVersion;
    }

    public void setOldVersion(VersionInfo oldVersion) {
        this.oldVersion = oldVersion;
    }

    public VersionInfo getNewVersion() {
        return newVersion;
    }

    public void setNewVersion(VersionInfo newVersion) {
        this.newVersion = newVersion;
    }

    public String getPostgresImage() {
        return postgresImage;
    }

    public void setPostgresImage(String postgresImage) {
        this.postgresImage = postgresImage;
    }

    public List<String> getDatabaseScripts() {
        return databaseScripts;
    }

    public void setDatabaseScripts(List<String> databaseScripts) {
        this.databaseScripts = databaseScripts;
    }

    public List<String> getNormalizationRules() {
        return normalizationRules;
    }

    public void setNormalizationRules(List<String> normalizationRules) {
        this.normalizationRules = normalizationRules;
    }

    public List<ScenarioResult> getScenarios() {
        return scenarios;
    }

    public void setScenarios(List<ScenarioResult> scenarios) {
        this.scenarios = scenarios;
    }

    public List<Difference> getDifferences() {
        return differences;
    }

    public void setDifferences(List<Difference> differences) {
        this.differences = differences;
    }

    public List<IgnoredEvidence> getIgnoredDifferences() {
        return ignoredDifferences;
    }

    public void setIgnoredDifferences(List<IgnoredEvidence> ignoredDifferences) {
        this.ignoredDifferences = ignoredDifferences;
    }

    public List<String> getDatabaseNormalizationRules() {
        return databaseNormalizationRules;
    }

    public void setDatabaseNormalizationRules(List<String> databaseNormalizationRules) {
        this.databaseNormalizationRules = databaseNormalizationRules;
    }

    public List<ScenarioDatabaseResult> getDatabaseResults() {
        return databaseResults;
    }

    public void setDatabaseResults(List<ScenarioDatabaseResult> databaseResults) {
        this.databaseResults = databaseResults;
    }

    public Summary getSummary() {
        return summary;
    }

    public void setSummary(Summary summary) {
        this.summary = summary;
    }

    public List<String> getLimitations() {
        return limitations;
    }

    public void setLimitations(List<String> limitations) {
        this.limitations = limitations;
    }

    public boolean isMigrationAware() { return migrationAware; }
    public void setMigrationAware(boolean migrationAware) { this.migrationAware = migrationAware; }
    public MigrationExecutionResult getMigrationExecution() { return migrationExecution; }
    public void setMigrationExecution(MigrationExecutionResult migrationExecution) { this.migrationExecution = migrationExecution; }
    public SchemaComparisonResult getSchemaEvolution() { return schemaEvolution; }
    public void setSchemaEvolution(SchemaComparisonResult schemaEvolution) { this.schemaEvolution = schemaEvolution; }
    public PreservationResult getDataPreservation() { return dataPreservation; }
    public void setDataPreservation(PreservationResult dataPreservation) { this.dataPreservation = dataPreservation; }
    public List<InvariantEvaluation> getInvariantResults() { return invariantResults; }
    public void setInvariantResults(List<InvariantEvaluation> invariantResults) { this.invariantResults = invariantResults; }
    public List<SqlEvidence> getSqlEvidence() { return sqlEvidence; }
    public void setSqlEvidence(List<SqlEvidence> sqlEvidence) { this.sqlEvidence = sqlEvidence; }
    public FinalAssessment getFinalAssessment() { return finalAssessment; }
    public void setFinalAssessment(FinalAssessment finalAssessment) { this.finalAssessment = finalAssessment; }

    public ImpactEvidencePack getImpactEvidencePack() { return impactEvidencePack; }
    public void setImpactEvidencePack(ImpactEvidencePack impactEvidencePack) { this.impactEvidencePack = impactEvidencePack; }

    public StateCompatibilityReport getStateCompatibility() { return stateCompatibility; }
    public void setStateCompatibility(StateCompatibilityReport stateCompatibility) { this.stateCompatibility = stateCompatibility; }

    public OperationalResilienceReport getOperationalResilience() { return operationalResilience; }
    public void setOperationalResilience(OperationalResilienceReport operationalResilience) { this.operationalResilience = operationalResilience; }

    public CoverageReport getCoverage() { return coverage; }
    public void setCoverage(CoverageReport coverage) { this.coverage = coverage; }

    public CapabilityReport getCapabilities() { return capabilities; }
    public void setCapabilities(CapabilityReport capabilities) { this.capabilities = capabilities; }
}
