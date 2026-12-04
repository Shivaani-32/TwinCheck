package com.twincheck.config;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Defaults are deliberately explicit: every comparison rule is visible in the report. */
public final class RunnerConfig {
    private String oldJava;
    private String newJava;
    private String postgresImage = "postgres:16";
    private int readinessTimeoutSeconds = 90;
    private int buildTimeoutSeconds = 300;
    private int httpTimeoutSeconds = 30;
    private boolean skipBuild = false;
    private String reportDirectory = "reports";
    private List<String> databaseScripts = new ArrayList<>(List.of(
            "demo/shared/schema.sql", "demo/shared/data.sql"));
    private List<String> ignoredHeaders = new ArrayList<>(List.of(
            "Date", "Server", "Connection", "Content-Length", "Transfer-Encoding", "Keep-Alive", "X-XSS-Protection"));
    private List<String> ignoredJsonPaths = new ArrayList<>();
    private List<String> idMappings = new ArrayList<>();
    private boolean snapshotAllTables = true;
    private List<String> snapshotTables = new ArrayList<>(List.of(
            "accounts", "transactions", "payments", "transaction_tags"));
    private Map<String, List<String>> tablePrimaryKeys = new LinkedHashMap<>(Map.of(
            "accounts", List.of("id"), "transactions", List.of("id"),
            "payments", List.of("id"), "transaction_tags", List.of("transaction_id", "tag")));
    private List<String> timestampColumns = new ArrayList<>(List.of("created_at"));
    private String timestampStrategy = "IGNORE";
    private List<String> ignoredDatabaseColumns = new ArrayList<>();
    private boolean generateAdversarial = false;
    private int adversarialConcurrency = 10;
    private int adversarialIterations = 10;

    // Phase 5: upgrade impact evidence pack
    private boolean impactAnalysis = false;

    // Phase 6A: Redis cross-version state compatibility
    private boolean redisEnabled = false;
    private String redisImage = "redis:7";
    private int redisTtlToleranceSeconds = 2;
    private List<String> stateCompatibilityScenarios = new ArrayList<>();
    private String stateCompatibilityMode = "auto"; // auto | bidirectional | directional | forward | reverse
    private String redisRegression = "none"; // none | bidirectional | directional

    // Phase 7: Operational Regression Attribution & Work Amplification Analysis
    private boolean operationalResilience = false;
    private List<String> operationalMeasurementCategories = new ArrayList<>(List.of("HTTP", "JVM_RESOURCES", "DATABASE", "DOWNSTREAM"));
    private int operationalConcurrency = 4;
    private int operationalRequestRatePerSecond = 0; // 0 = unthrottled
    private int operationalWarmupSeconds = 5;
    private int operationalMeasurementSeconds = 15;
    private int operationalRepetitions = 1;
    private int operationalTimeoutSeconds = 30;
    private List<String> operationalWorkloadScenarios = new ArrayList<>();
    private Map<String, Double> operationalThresholds = new LinkedHashMap<>();
    private boolean operationalInstrumentationEnabled = true;
    private String operationalInstrumentationMode = "auto"; // auto | actuator | unavailable

    // Phase 4: migration-aware stateful upgrade verification
    private boolean migrationAware = false;
    private List<String> oldDatabaseScripts = new ArrayList<>();
    private List<String> migrationScripts = new ArrayList<>();
    private String migrationScriptsDirectory;
    private List<PreservationContract> preservationContracts = new ArrayList<>();
    private String invariantsFile;
    private List<InvariantConfig> invariants = new ArrayList<>();
    private boolean sqlEvidenceEnabled = false;
    private String migrationExecutor = "sql"; // sql | flyway | liquibase | atlas (extension point)

    public RunnerConfig() {
        String current = Path.of(System.getProperty("java.home")).resolve("bin").resolve("java").toString();
        this.oldJava = current;
        this.newJava = current;
    }

    public String getOldJava() {
        return oldJava;
    }

    public void setOldJava(String oldJava) {
        this.oldJava = oldJava;
    }

    public String getNewJava() {
        return newJava;
    }

    public void setNewJava(String newJava) {
        this.newJava = newJava;
    }

    public String getPostgresImage() {
        return postgresImage;
    }

    public void setPostgresImage(String postgresImage) {
        this.postgresImage = postgresImage;
    }

    public int getReadinessTimeoutSeconds() {
        return readinessTimeoutSeconds;
    }

    public void setReadinessTimeoutSeconds(int readinessTimeoutSeconds) {
        this.readinessTimeoutSeconds = readinessTimeoutSeconds;
    }

    public int getBuildTimeoutSeconds() {
        return buildTimeoutSeconds;
    }

    public void setBuildTimeoutSeconds(int buildTimeoutSeconds) {
        this.buildTimeoutSeconds = buildTimeoutSeconds;
    }

    public int getHttpTimeoutSeconds() {
        return httpTimeoutSeconds;
    }

    public void setHttpTimeoutSeconds(int httpTimeoutSeconds) {
        this.httpTimeoutSeconds = httpTimeoutSeconds;
    }

    public boolean isSkipBuild() {
        return skipBuild;
    }

    public void setSkipBuild(boolean skipBuild) {
        this.skipBuild = skipBuild;
    }

    public String getReportDirectory() {
        return reportDirectory;
    }

    public void setReportDirectory(String reportDirectory) {
        this.reportDirectory = reportDirectory;
    }

    public List<String> getDatabaseScripts() {
        return databaseScripts;
    }

    public void setDatabaseScripts(List<String> databaseScripts) {
        this.databaseScripts = databaseScripts;
    }

    public List<String> getIgnoredHeaders() {
        return ignoredHeaders;
    }

    public void setIgnoredHeaders(List<String> ignoredHeaders) {
        this.ignoredHeaders = ignoredHeaders;
    }

    public List<String> getIgnoredJsonPaths() {
        return ignoredJsonPaths;
    }

    public void setIgnoredJsonPaths(List<String> ignoredJsonPaths) {
        this.ignoredJsonPaths = ignoredJsonPaths;
    }

    public List<String> getIdMappings() {
        return idMappings;
    }

    public void setIdMappings(List<String> idMappings) {
        this.idMappings = idMappings;
    }

    public boolean isSnapshotAllTables() {
        return snapshotAllTables;
    }

    public void setSnapshotAllTables(boolean snapshotAllTables) {
        this.snapshotAllTables = snapshotAllTables;
    }

    public List<String> getSnapshotTables() {
        return snapshotTables;
    }

    public void setSnapshotTables(List<String> snapshotTables) {
        this.snapshotTables = snapshotTables;
    }

    public Map<String, List<String>> getTablePrimaryKeys() {
        return tablePrimaryKeys;
    }

    public void setTablePrimaryKeys(Map<String, List<String>> tablePrimaryKeys) {
        this.tablePrimaryKeys = tablePrimaryKeys;
    }

    public List<String> getTimestampColumns() {
        return timestampColumns;
    }

    public void setTimestampColumns(List<String> timestampColumns) {
        this.timestampColumns = timestampColumns;
    }

    public String getTimestampStrategy() {
        return timestampStrategy;
    }

    public void setTimestampStrategy(String timestampStrategy) {
        this.timestampStrategy = timestampStrategy;
    }

    public List<String> getIgnoredDatabaseColumns() {
        return ignoredDatabaseColumns;
    }

    public void setIgnoredDatabaseColumns(List<String> ignoredDatabaseColumns) {
        this.ignoredDatabaseColumns = ignoredDatabaseColumns;
    }

    public boolean isGenerateAdversarial() {
        return generateAdversarial;
    }

    public void setGenerateAdversarial(boolean generateAdversarial) {
        this.generateAdversarial = generateAdversarial;
    }

    public int getAdversarialConcurrency() {
        return adversarialConcurrency;
    }

    public void setAdversarialConcurrency(int adversarialConcurrency) {
        this.adversarialConcurrency = adversarialConcurrency;
    }

    public int getAdversarialIterations() {
        return adversarialIterations;
    }

    public void setAdversarialIterations(int adversarialIterations) {
        this.adversarialIterations = adversarialIterations;
    }

    public boolean isMigrationAware() { return migrationAware; }
    public void setMigrationAware(boolean migrationAware) { this.migrationAware = migrationAware; }

    public List<String> getOldDatabaseScripts() { return oldDatabaseScripts; }
    public void setOldDatabaseScripts(List<String> oldDatabaseScripts) { this.oldDatabaseScripts = oldDatabaseScripts; }

    public List<String> getMigrationScripts() { return migrationScripts; }
    public void setMigrationScripts(List<String> migrationScripts) { this.migrationScripts = migrationScripts; }

    public String getMigrationScriptsDirectory() { return migrationScriptsDirectory; }
    public void setMigrationScriptsDirectory(String migrationScriptsDirectory) { this.migrationScriptsDirectory = migrationScriptsDirectory; }

    public List<PreservationContract> getPreservationContracts() { return preservationContracts; }
    public void setPreservationContracts(List<PreservationContract> preservationContracts) { this.preservationContracts = preservationContracts; }

    public String getInvariantsFile() { return invariantsFile; }
    public void setInvariantsFile(String invariantsFile) { this.invariantsFile = invariantsFile; }

    public List<InvariantConfig> getInvariants() { return invariants; }
    public void setInvariants(List<InvariantConfig> invariants) { this.invariants = invariants; }

    public boolean isSqlEvidenceEnabled() { return sqlEvidenceEnabled; }
    public void setSqlEvidenceEnabled(boolean sqlEvidenceEnabled) { this.sqlEvidenceEnabled = sqlEvidenceEnabled; }

    public String getMigrationExecutor() { return migrationExecutor; }
    public void setMigrationExecutor(String migrationExecutor) { this.migrationExecutor = migrationExecutor; }

    public boolean isImpactAnalysis() { return impactAnalysis; }
    public void setImpactAnalysis(boolean impactAnalysis) { this.impactAnalysis = impactAnalysis; }

    public boolean isRedisEnabled() { return redisEnabled; }
    public void setRedisEnabled(boolean redisEnabled) { this.redisEnabled = redisEnabled; }

    public String getRedisImage() { return redisImage; }
    public void setRedisImage(String redisImage) { this.redisImage = redisImage; }

    public int getRedisTtlToleranceSeconds() { return redisTtlToleranceSeconds; }
    public void setRedisTtlToleranceSeconds(int redisTtlToleranceSeconds) { this.redisTtlToleranceSeconds = redisTtlToleranceSeconds; }

    public List<String> getStateCompatibilityScenarios() { return stateCompatibilityScenarios; }
    public void setStateCompatibilityScenarios(List<String> stateCompatibilityScenarios) { this.stateCompatibilityScenarios = stateCompatibilityScenarios; }

    public String getStateCompatibilityMode() { return stateCompatibilityMode; }
    public void setStateCompatibilityMode(String stateCompatibilityMode) { this.stateCompatibilityMode = stateCompatibilityMode; }

    public String getRedisRegression() { return redisRegression; }
    public void setRedisRegression(String redisRegression) { this.redisRegression = redisRegression; }

    public boolean isOperationalResilience() { return operationalResilience; }
    public void setOperationalResilience(boolean operationalResilience) { this.operationalResilience = operationalResilience; }
    public List<String> getOperationalMeasurementCategories() { return operationalMeasurementCategories; }
    public void setOperationalMeasurementCategories(List<String> operationalMeasurementCategories) { this.operationalMeasurementCategories = operationalMeasurementCategories; }
    public int getOperationalConcurrency() { return operationalConcurrency; }
    public void setOperationalConcurrency(int operationalConcurrency) { this.operationalConcurrency = operationalConcurrency; }
    public int getOperationalRequestRatePerSecond() { return operationalRequestRatePerSecond; }
    public void setOperationalRequestRatePerSecond(int operationalRequestRatePerSecond) { this.operationalRequestRatePerSecond = operationalRequestRatePerSecond; }
    public int getOperationalWarmupSeconds() { return operationalWarmupSeconds; }
    public void setOperationalWarmupSeconds(int operationalWarmupSeconds) { this.operationalWarmupSeconds = operationalWarmupSeconds; }
    public int getOperationalMeasurementSeconds() { return operationalMeasurementSeconds; }
    public void setOperationalMeasurementSeconds(int operationalMeasurementSeconds) { this.operationalMeasurementSeconds = operationalMeasurementSeconds; }
    public int getOperationalRepetitions() { return operationalRepetitions; }
    public void setOperationalRepetitions(int operationalRepetitions) { this.operationalRepetitions = operationalRepetitions; }
    public int getOperationalTimeoutSeconds() { return operationalTimeoutSeconds; }
    public void setOperationalTimeoutSeconds(int operationalTimeoutSeconds) { this.operationalTimeoutSeconds = operationalTimeoutSeconds; }
    public List<String> getOperationalWorkloadScenarios() { return operationalWorkloadScenarios; }
    public void setOperationalWorkloadScenarios(List<String> operationalWorkloadScenarios) { this.operationalWorkloadScenarios = operationalWorkloadScenarios; }
    public Map<String, Double> getOperationalThresholds() { return operationalThresholds; }
    public void setOperationalThresholds(Map<String, Double> operationalThresholds) { this.operationalThresholds = operationalThresholds; }
    public boolean isOperationalInstrumentationEnabled() { return operationalInstrumentationEnabled; }
    public void setOperationalInstrumentationEnabled(boolean operationalInstrumentationEnabled) { this.operationalInstrumentationEnabled = operationalInstrumentationEnabled; }
    public String getOperationalInstrumentationMode() { return operationalInstrumentationMode; }
    public void setOperationalInstrumentationMode(String operationalInstrumentationMode) { this.operationalInstrumentationMode = operationalInstrumentationMode; }

    /** Old-environment init scripts: explicit oldDatabaseScripts, or fallback to databaseScripts. */
    public List<String> resolvedOldDatabaseScripts() {
        return oldDatabaseScripts == null || oldDatabaseScripts.isEmpty() ? databaseScripts : oldDatabaseScripts;
    }
}
