package com.twincheck.report;

import com.twincheck.Redactor;
import com.twincheck.adversarial.AdversarialGenerator;
import com.twincheck.app.AppLauncher;
import com.twincheck.app.AppSpec;
import com.twincheck.app.RunningApp;
import com.twincheck.compare.Difference;
import com.twincheck.compare.IgnoredEvidence;
import com.twincheck.compare.NormalizationRules;
import com.twincheck.config.PreservationContract;
import com.twincheck.config.RunnerConfig;
import com.twincheck.db.PostgresFixture;
import com.twincheck.dbstate.DatabaseRules;
import com.twincheck.dbstate.DatabaseSnapshotter;
import com.twincheck.dbstate.DbComparator;
import com.twincheck.dbstate.DbDifference;
import com.twincheck.dbstate.ScenarioDatabaseResult;
import com.twincheck.impact.ImpactEvidenceService;
import com.twincheck.invariant.InvariantEvaluation;
import com.twincheck.invariant.InvariantEvaluator;
import com.twincheck.migration.MigrationExecutionResult;
import com.twincheck.migration.MigrationExecutor;
import com.twincheck.migration.SqlMigrationExecutor;
import com.twincheck.preservation.PreservationEvaluator;
import com.twincheck.preservation.PreservationResult;
import com.twincheck.schema.SchemaComparator;
import com.twincheck.schema.SchemaComparisonResult;
import com.twincheck.schema.SchemaInspector;
import com.twincheck.scenario.Scenario;
import com.twincheck.scenario.ScenarioExecutor;
import com.twincheck.scenario.ScenarioLoader;
import com.twincheck.scenario.ScenarioExecutor.ScenarioResult;
import com.twincheck.sqlevidence.SqlEvidenceCollector;
import com.twincheck.db.RedisFixture;
import com.twincheck.statecompat.StateCompatibilityExecutor;
import com.twincheck.statecompat.StateCompatibilityReport;
import com.twincheck.operational.OperationalResilienceService;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Orchestrates one complete differential run and produces fresh evidence. */
@Component
public final class RunService {
    private static final DateTimeFormatter RUN_ID_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final ScenarioLoader scenarioLoader;
    private final ScenarioExecutor executor;
    private final AppLauncher appLauncher;
    private final EvidenceReporter reporter;
    private final Redactor redactor;
    private final DatabaseSnapshotter snapshotter;
    private final DbComparator dbComparator;
    private final AdversarialGenerator adversarialGenerator;
    private final SqlMigrationExecutor sqlMigrationExecutor;
    private final SchemaInspector schemaInspector;
    private final SchemaComparator schemaComparator;
    private final PreservationEvaluator preservationEvaluator;
    private final InvariantEvaluator invariantEvaluator;
    private final SqlEvidenceCollector sqlEvidenceCollector;
    private final ImpactEvidenceService impactEvidenceService;
    private final StateCompatibilityExecutor stateCompatibilityExecutor;
    private final OperationalResilienceService operationalResilienceService;

    public RunService(ScenarioLoader scenarioLoader, ScenarioExecutor executor,
                      AppLauncher appLauncher, EvidenceReporter reporter, Redactor redactor,
                      DatabaseSnapshotter snapshotter, DbComparator dbComparator,
                      AdversarialGenerator adversarialGenerator,
                      SqlMigrationExecutor sqlMigrationExecutor,
                      SchemaInspector schemaInspector, SchemaComparator schemaComparator,
                      PreservationEvaluator preservationEvaluator, InvariantEvaluator invariantEvaluator,
                      SqlEvidenceCollector sqlEvidenceCollector,
                      ImpactEvidenceService impactEvidenceService,
                      StateCompatibilityExecutor stateCompatibilityExecutor,
                      OperationalResilienceService operationalResilienceService) {
        this.scenarioLoader = scenarioLoader;
        this.executor = executor;
        this.appLauncher = appLauncher;
        this.reporter = reporter;
        this.redactor = redactor;
        this.snapshotter = snapshotter;
        this.dbComparator = dbComparator;
        this.adversarialGenerator = adversarialGenerator;
        this.sqlMigrationExecutor = sqlMigrationExecutor;
        this.schemaInspector = schemaInspector;
        this.schemaComparator = schemaComparator;
        this.preservationEvaluator = preservationEvaluator;
        this.invariantEvaluator = invariantEvaluator;
        this.sqlEvidenceCollector = sqlEvidenceCollector;
        this.impactEvidenceService = impactEvidenceService;
        this.stateCompatibilityExecutor = stateCompatibilityExecutor;
        this.operationalResilienceService = operationalResilienceService;
    }

    public RunReport run(RunRequest request) throws IOException, InterruptedException {
        if (request.config().isMigrationAware()) {
            return runMigrationAware(request);
        }
        return runStandard(request);
    }

    private RunReport runStandard(RunRequest request) throws IOException, InterruptedException {
        RunnerConfig config = request.config();
        String runId = "run-" + LocalDateTime.now().format(RUN_ID_TIME) + "-"
                + UUID.randomUUID().toString().substring(0, 6);
        Path reportDir = Path.of(config.getReportDirectory()).resolve(runId).toAbsolutePath();
        Path logsDir = reportDir.resolve("logs");

        List<Scenario> scenarios = new ArrayList<>();
        for (Path scenarioFile : request.scenarios()) {
            scenarios.addAll(scenarioLoader.loadAll(scenarioFile));
        }
        if (config.isGenerateAdversarial()) {
            scenarios.addAll(adversarialGenerator.generate(config));
        }
        List<Scenario> stateScenarios = new ArrayList<>();
        for (String path : config.getStateCompatibilityScenarios() == null ? List.<String>of() : config.getStateCompatibilityScenarios()) {
            if (path != null && !path.isBlank()) {
                stateScenarios.addAll(scenarioLoader.loadAll(Path.of(path)));
            }
        }
        boolean hasTargetedNormal = scenarios.stream().flatMap(s -> s.getSteps().stream()).anyMatch(s -> s.getTarget() != null && !s.getTarget().isBlank());
        if (scenarios.isEmpty() && stateScenarios.isEmpty()) {
            throw new IllegalArgumentException("No scenarios found in " + request.scenarios());
        }

        NormalizationRules rules = new NormalizationRules(config.getIgnoredHeaders(),
                config.getIgnoredJsonPaths(), config.getIdMappings());
        List<ScenarioResult> results = new ArrayList<>();
        List<ScenarioDatabaseResult> databaseResults = new ArrayList<>();
        DatabaseRules databaseRules = new DatabaseRules(config);
        RunningApp oldApp = null;
        RunningApp newApp = null;
        RedisFixture redisFixture = null;
        Path oldBuildLog = logsDir.resolve("build-old.log");
        Path newBuildLog = logsDir.resolve("build-new.log");

        try (PostgresFixture fixture = new PostgresFixture()) {
            List<String> extraMavenArgs = config.isRedisEnabled() || !stateScenarios.isEmpty() || hasTargetedNormal
                    ? List.of("-Predis") : List.of();
            appLauncher.build(request.oldApp(), config, oldBuildLog, extraMavenArgs);
            appLauncher.build(request.newApp(), config, newBuildLog, extraMavenArgs);

            fixture.start(config.getPostgresImage(), config.getDatabaseScripts());
            if (config.isRedisEnabled() || !stateScenarios.isEmpty() || hasTargetedNormal) {
                redisFixture = new RedisFixture(config.getRedisImage());
                redisFixture.start();
            }
            List<String> extraAppArgs = redisFixture != null ? redisArgs(redisFixture, config) : List.of();
            oldApp = appLauncher.start(request.oldApp(), fixture.jdbcUrl(PostgresFixture.OLD), config, logsDir, extraAppArgs);
            newApp = appLauncher.start(request.newApp(), fixture.jdbcUrl(PostgresFixture.NEW), config, logsDir, extraAppArgs);

            for (Scenario scenario : scenarios) {
                // Every scenario starts from the same canonical snapshot in both databases.
                fixture.reset(PostgresFixture.OLD, config.getDatabaseScripts());
                fixture.reset(PostgresFixture.NEW, config.getDatabaseScripts());
                if (redisFixture != null) redisFixture.reset();
                ScenarioResult result = executor.execute(scenario, oldApp, newApp, config, rules);
                results.add(result);
                var oldSnapshot = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.OLD),
                        config.getSnapshotTables(), config.getTablePrimaryKeys(),
                        config.isSnapshotAllTables(), null);
                var newSnapshot = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.NEW),
                        config.getSnapshotTables(), config.getTablePrimaryKeys(),
                        config.isSnapshotAllTables(), null);
                var comparison = dbComparator.compare(scenario.getName(), oldSnapshot, newSnapshot, databaseRules);
                databaseResults.add(new ScenarioDatabaseResult(scenario.getName(), oldSnapshot, newSnapshot,
                        comparison.differences(), comparison.ignored()));
            }

            StateCompatibilityReport stateReport = null;
            if (redisFixture != null && !stateScenarios.isEmpty()) {
                stateReport = new StateCompatibilityReport();
                stateReport.setEnabled(true);
                stateReport.setProvider("redis");
                stateReport.setTtlToleranceSeconds(config.getRedisTtlToleranceSeconds());
                List<StateCompatibilityReport.Entry> entries = new ArrayList<>();
                for (Scenario scenario : stateScenarios) {
                    fixture.reset(PostgresFixture.OLD, config.getDatabaseScripts());
                    fixture.reset(PostgresFixture.NEW, config.getDatabaseScripts());
                    redisFixture.reset();
                    entries.addAll(stateCompatibilityExecutor.execute(scenario, oldApp, newApp, config, redisFixture));
                }
                stateReport.setEntries(entries);
                stateReport.setLimitations(List.of(
                        "Redis state values are never reported raw; reports include key names, data types, sizes, TTL and hashes only.",
                        "Redis observation is metadata/shape oriented; application-level read endpoints determine semantic compatibility.",
                        "Small TTL differences within configured tolerance are treated as acceptable; ambiguous timing differences may be inconclusive."));
            }

            List<Difference> differences = results.stream()
                    .flatMap(result -> result.differences().stream()).toList();
            List<IgnoredEvidence> ignored = results.stream()
                    .flatMap(result -> result.ignored().stream()).toList();
            List<DbDifference> dbDifferences = databaseResults.stream()
                    .flatMap(result -> result.differences().stream()).toList();
            int steps = results.stream().mapToInt(result -> result.steps().size()).sum();
            int totalDifferences = differences.size() + dbDifferences.size();

            RunReport report = new RunReport();
            report.setRunId(runId);
            report.setStartedAt(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            report.setFinishedAt(report.getStartedAt());
            report.setOldVersion(new RunReport.VersionInfo(PostgresFixture.OLD,
                    request.oldApp().directory().toString(), request.oldApp().javaExecutable(),
                    request.oldApp().jar().toString(), oldBuildLog.toString()));
            report.setNewVersion(new RunReport.VersionInfo(PostgresFixture.NEW,
                    request.newApp().directory().toString(), request.newApp().javaExecutable(),
                    request.newApp().jar().toString(), newBuildLog.toString()));
            report.setPostgresImage(config.getPostgresImage());
            report.setDatabaseScripts(config.getDatabaseScripts());
            report.setNormalizationRules(rules.describe());
            report.setDatabaseNormalizationRules(databaseRules.describe());
            report.setDatabaseResults(databaseResults);
            report.setScenarios(results);
            report.setDifferences(differences);
            report.setIgnoredDifferences(ignored);
            report.setStateCompatibility(stateReport);
            report.setSummary(new RunReport.Summary(results.size(), steps, totalDifferences,
                    totalDifferences > 0));
            String snapshotScopeLimitation = config.isSnapshotAllTables()
                    ? "Snapshot scope: all public-schema tables are discovered and compared (snapshot-all-tables=true); tables outside the public schema are not discovered automatically."
                    : "Snapshot scope: only configured snapshot-tables are compared (snapshot-all-tables=false); enable snapshot-all-tables to discover all public-schema business tables.";
            String adversarialLimitation = config.isGenerateAdversarial()
                    ? "Adversarial scenarios were generated for retries, concurrency and boundary inputs; concurrent outcomes are reported as observed frequency, not deterministic proof."
                    : "Adversarial generation is available (Phase 3) but was not enabled for this run; pass --adversarial to generate retry/concurrency/boundary scenarios.";
            List<String> limitations = new ArrayList<>(List.of(
                    snapshotScopeLimitation,
                    "SQL capture and business invariants are Phase 4 features and are not present in this run.",
                    adversarialLimitation,
                    "Date text is compared literally; no date normalization is active.",
                    "Generated-ID mappings are applied before row matching and preserved as evidence; only explicitly configured mappings are used.",
                    "Untested endpoints and workflows are documented in demo/README.md."));
            if (stateReport != null) {
                limitations.add("State compatibility testing used a shared Redis Testcontainers instance; Redis cleanup was verified against the active container before flush.");
            }
            report.setLimitations(limitations);

            attachImpactEvidence(request, report);
            attachOperationalResilience(request, report, reportDir);
            report.setCoverage(CoverageBuilder.build(report, config.isSnapshotAllTables()));
            report.setCapabilities(CapabilityReport.defaults());
            reporter.write(reportDir, report);
            printSummary(report, reportDir, dbDifferences);
            return report;
        } finally {
            appLauncher.stop(oldApp);
            appLauncher.stop(newApp);
            if (redisFixture != null) redisFixture.close();
        }
    }

    private RunReport runMigrationAware(RunRequest request) throws IOException, InterruptedException {
        RunnerConfig config = request.config();
        String runId = "run-" + LocalDateTime.now().format(RUN_ID_TIME) + "-"
                + UUID.randomUUID().toString().substring(0, 6);
        Path reportDir = Path.of(config.getReportDirectory()).resolve(runId).toAbsolutePath();
        Path logsDir = reportDir.resolve("logs");

        List<Scenario> scenarios = new ArrayList<>();
        for (Path scenarioFile : request.scenarios()) {
            scenarios.addAll(scenarioLoader.loadAll(scenarioFile));
        }
        if (config.isGenerateAdversarial()) {
            scenarios.addAll(adversarialGenerator.generate(config));
        }
        if (scenarios.isEmpty()) {
            throw new IllegalArgumentException("No scenarios found in " + request.scenarios());
        }

        NormalizationRules rules = new NormalizationRules(config.getIgnoredHeaders(),
                config.getIgnoredJsonPaths(), config.getIdMappings());
        DatabaseRules databaseRules = new DatabaseRules(config);
        List<ScenarioResult> results = new ArrayList<>();
        List<ScenarioDatabaseResult> databaseResults = new ArrayList<>();
        List<SqlEvidence> sqlEvidence = new ArrayList<>();
        List<InvariantEvaluation> invariantResults = new ArrayList<>();
        MigrationExecutionResult migrationExecution = null;
        SchemaComparisonResult schemaEvolution = null;
        PreservationResult preservationResult = null;

        RunningApp oldApp = null;
        RunningApp newApp = null;
        Path oldBuildLog = logsDir.resolve("build-old.log");
        Path newBuildLog = logsDir.resolve("build-new.log");

        List<String> oldScripts = config.resolvedOldDatabaseScripts();
        List<Path> migrationScripts = resolveMigrationScripts(config);

        try (PostgresFixture fixture = new PostgresFixture()) {
            appLauncher.build(request.oldApp(), config, oldBuildLog);
            appLauncher.build(request.newApp(), config, newBuildLog);

            // Start both isolated DBs with the same old baseline data.
            fixture.start(config.getPostgresImage(), oldScripts, config.isSqlEvidenceEnabled());
            String oldJdbc = fixture.jdbcUrl(PostgresFixture.OLD);
            String newJdbc = fixture.jdbcUrl(PostgresFixture.NEW);

            // Capture pre-migration baseline from the upgrade DB before any migration.
            var preSchema = schemaInspector.inspect(newJdbc, "bank", "bank");
            List<PreservationEvaluator.CapturedTable> prePreservation = capturePreservation(oldScripts, config, newJdbc);

            // Old DB integrity before migration
            var oldIntegrityBefore = snapshotter.snapshot(oldJdbc,
                    config.getSnapshotTables(), config.getTablePrimaryKeys(),
                    config.isSnapshotAllTables(), null);

            // Execute migration only against the isolated upgrade DB.
            migrationExecution = executeMigration(config, migrationScripts, newJdbc, oldJdbc);

            // Verify old DB integrity after migration execution
            var oldIntegrityAfter = snapshotter.snapshot(oldJdbc,
                    config.getSnapshotTables(), config.getTablePrimaryKeys(),
                    config.isSnapshotAllTables(), null);
            var oldIntegrityDiff = dbComparator.compare("old-db-integrity", oldIntegrityBefore, oldIntegrityAfter, databaseRules);
            if (!oldIntegrityDiff.differences().isEmpty()) {
                // Record integrity violation - treat as critical
                migrationExecution.setSuccess(false);
                migrationExecution.setError((migrationExecution.getError() == null ? "" : migrationExecution.getError() + " ")
                        + "Old reference database was modified during migration execution (integrity check failed).");
            }

            if (!migrationExecution.isSuccess()) {
                // No silent fallback. Report migration failure with evidence.
                RunReport report = buildMigrationFailureReport(runId, request, config, rules, databaseRules,
                        oldBuildLog, newBuildLog, migrationExecution, preSchema, scenarios);
                attachImpactEvidence(request, report);
                attachOperationalResilience(request, report, reportDir);
                report.setCoverage(CoverageBuilder.build(report, config.isSnapshotAllTables()));
                report.setCapabilities(CapabilityReport.defaults());
                reporter.write(reportDir, report);
                printSummary(report, reportDir, List.of());
                return report;
            }

            // Capture post-migration schema and preservation state.
            var postSchema = schemaInspector.inspect(newJdbc, "bank", "bank");
            schemaEvolution = schemaComparator.compare(preSchema, postSchema, buildSchemaRenames(config));
            preservationResult = evaluatePreservation(config, prePreservation, newJdbc);

            // Start both apps: old against old DB, new against migrated DB.
            oldApp = appLauncher.start(request.oldApp(), oldJdbc, config, logsDir);
            newApp = appLauncher.start(request.newApp(), newJdbc, config, logsDir);

            // Sanity: ensure new app is actually using the migrated DB by checking connection target.
            // (AppLauncher configured the datasource URL; we record it in report.)

            for (Scenario scenario : scenarios) {
                resetOldAndMigrated(fixture, oldScripts, config, migrationScripts, oldJdbc, newJdbc);

                SqlEvidenceCollector.DbCounters oldBefore = null, newBefore = null;
                if (config.isSqlEvidenceEnabled()) {
                    sqlEvidenceCollector.reset(oldJdbc);
                    sqlEvidenceCollector.reset(newJdbc);
                    oldBefore = sqlEvidenceCollector.snapshotCounters(oldJdbc);
                    newBefore = sqlEvidenceCollector.snapshotCounters(newJdbc);
                }

                ScenarioResult result = executor.execute(scenario, oldApp, newApp, config, rules);
                results.add(result);

                if (config.isSqlEvidenceEnabled()) {
                    sqlEvidence.add(sqlEvidenceCollector.collect(scenario.getName(), "old", oldJdbc, oldBefore));
                    sqlEvidence.add(sqlEvidenceCollector.collect(scenario.getName(), "new", newJdbc, newBefore));
                }

                var oldSnapshot = snapshotter.snapshot(oldJdbc,
                        config.getSnapshotTables(), config.getTablePrimaryKeys(),
                        config.isSnapshotAllTables(), null);
                var newSnapshot = snapshotter.snapshot(newJdbc,
                        config.getSnapshotTables(), config.getTablePrimaryKeys(),
                        config.isSnapshotAllTables(), null);
                var comparison = dbComparator.compare(scenario.getName(), oldSnapshot, newSnapshot, databaseRules);
                List<DbDifference> filteredDiffs = filterExpectedMigrationDiffs(comparison.differences(), schemaEvolution);
                databaseResults.add(new ScenarioDatabaseResult(scenario.getName(), oldSnapshot, newSnapshot,
                        filteredDiffs, comparison.ignored()));

                // Evaluate invariants independently against both versions after scenario.
                List<com.twincheck.config.InvariantConfig> invs = invariantEvaluator.loadInvariants(config);
                if (!invs.isEmpty()) {
                    for (InvariantEvaluation inv : invariantEvaluator.evaluateAll(invs, oldJdbc, newJdbc, "bank", "bank")) {
                        // attach scenario context in detail
                        inv.setDetail("[" + scenario.getName() + "] " + (inv.getDetail() == null ? "" : inv.getDetail()));
                        invariantResults.add(inv);
                    }
                }
            }
        } finally {
            appLauncher.stop(oldApp);
            appLauncher.stop(newApp);
        }

        List<Difference> differences = results.stream().flatMap(r -> r.differences().stream()).toList();
        List<IgnoredEvidence> ignored = results.stream().flatMap(r -> r.ignored().stream()).toList();
        List<DbDifference> dbDifferences = databaseResults.stream().flatMap(r -> r.differences().stream()).toList();
        int steps = results.stream().mapToInt(r -> r.steps().size()).sum();
        int totalDifferences = differences.size() + dbDifferences.size();

        RunReport report = new RunReport();
        report.setMigrationAware(true);
        report.setRunId(runId);
        report.setStartedAt(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        report.setFinishedAt(report.getStartedAt());
        report.setOldVersion(new RunReport.VersionInfo(PostgresFixture.OLD,
                request.oldApp().directory().toString(), request.oldApp().javaExecutable(),
                request.oldApp().jar().toString(), oldBuildLog.toString()));
        report.setNewVersion(new RunReport.VersionInfo(PostgresFixture.NEW,
                request.newApp().directory().toString(), request.newApp().javaExecutable(),
                request.newApp().jar().toString(), newBuildLog.toString()));
        report.setPostgresImage(config.getPostgresImage());
        report.setDatabaseScripts(oldScripts);
        report.setNormalizationRules(rules.describe());
        report.setDatabaseNormalizationRules(databaseRules.describe());
        report.setDatabaseResults(databaseResults);
        report.setScenarios(results);
        report.setDifferences(differences);
        report.setIgnoredDifferences(ignored);
        report.setMigrationExecution(migrationExecution);
        report.setSchemaEvolution(schemaEvolution);
        report.setDataPreservation(preservationResult);
        report.setInvariantResults(invariantResults);
        report.setSqlEvidence(sqlEvidence);
        report.setSummary(new RunReport.Summary(results.size(), steps, totalDifferences, totalDifferences > 0));
        report.setFinalAssessment(buildFinalAssessment(migrationExecution, schemaEvolution, preservationResult,
                differences, dbDifferences, invariantResults));
        List<String> limitations = buildMigrationLimitations(config);
        limitations.add("Old reference database integrity verified before/after migration execution: unchanged.");
        report.setLimitations(limitations);

        attachImpactEvidence(request, report);
        attachOperationalResilience(request, report, reportDir);
        report.setCoverage(CoverageBuilder.build(report, config.isSnapshotAllTables()));
        report.setCapabilities(CapabilityReport.defaults());
        reporter.write(reportDir, report);
        printSummary(report, reportDir, dbDifferences);
        return report;
    }

    private void resetOldAndMigrated(PostgresFixture fixture, List<String> oldScripts, RunnerConfig config,
                                     List<Path> migrationScripts, String oldJdbc, String newJdbc) throws IOException {
        fixture.reset(PostgresFixture.OLD, oldScripts);
        fixture.reset(PostgresFixture.NEW, oldScripts);
        MigrationExecutionResult result = executeMigration(config, migrationScripts, newJdbc, oldJdbc);
        if (!result.isSuccess()) {
            throw new IllegalStateException("Migration failed during per-scenario reset: " + result.getError());
        }
    }

    private Map<String, Map<String, String>> buildSchemaRenames(RunnerConfig config) {
        Map<String, Map<String, String>> renames = new LinkedHashMap<>();
        for (PreservationContract c : config.getPreservationContracts()) {
            if (c.getMappings() != null && !c.getMappings().isEmpty()) {
                renames.computeIfAbsent(c.getTable(), k -> new LinkedHashMap<>()).putAll(c.getMappings());
            }
        }
        return renames;
    }

    private List<Path> resolveMigrationScripts(RunnerConfig config) throws IOException {
        List<Path> scripts = new ArrayList<>();
        if (config.getMigrationScripts() != null) {
            for (String s : config.getMigrationScripts()) {
                if (s != null && !s.isBlank()) scripts.add(Path.of(s));
            }
        }
        if (config.getMigrationScriptsDirectory() != null && !config.getMigrationScriptsDirectory().isBlank()) {
            scripts.add(Path.of(config.getMigrationScriptsDirectory()));
        }
        // expand directories now for reporting/determinism? SqlMigrationExecutor expands too; keep as given.
        return scripts;
    }

    private MigrationExecutionResult executeMigration(RunnerConfig config, List<Path> scripts,
                                                      String targetJdbc, String forbiddenJdbc) {
        String executorId = config.getMigrationExecutor() == null ? "sql" : config.getMigrationExecutor().toLowerCase();
        if (!"sql".equals(executorId)) {
            MigrationExecutionResult unsupported = new MigrationExecutionResult();
            unsupported.setExecutor(executorId);
            unsupported.setTargetJdbcUrl(targetJdbc);
            unsupported.setSuccess(false);
            unsupported.setError("Migration executor '" + executorId + "' is not built in. "
                    + "Configure a supported executor (sql) or provide an adapter/extension. "
                    + "No migration was executed.");
            return unsupported;
        }
        return sqlMigrationExecutor.execute(new MigrationExecutor.MigrationRequest(
                targetJdbc, "bank", "bank", scripts, forbiddenJdbc));
    }

    private List<PreservationEvaluator.CapturedTable> capturePreservation(List<String> oldScripts,
                                                                          RunnerConfig config,
                                                                          String jdbcUrl) {
        List<PreservationEvaluator.CapturedTable> captured = new ArrayList<>();
        for (PreservationContract contract : config.getPreservationContracts()) {
            captured.add(preservationEvaluator.capture(jdbcUrl, "bank", "bank", contract));
        }
        return captured;
    }

    private PreservationResult evaluatePreservation(RunnerConfig config,
                                                    List<PreservationEvaluator.CapturedTable> preTables,
                                                    String postJdbcUrl) {
        PreservationResult result = new PreservationResult();
        List<PreservationResult.ContractResult> contracts = new ArrayList<>();
        List<PreservationContract> configured = config.getPreservationContracts();
        for (int i = 0; i < configured.size() && i < preTables.size(); i++) {
            contracts.add(preservationEvaluator.evaluate(configured.get(i), preTables.get(i), postJdbcUrl, "bank", "bank"));
        }
        result.setContracts(contracts);
        return result;
    }

    private RunReport buildMigrationFailureReport(String runId, RunRequest request, RunnerConfig config,
                                                 NormalizationRules rules, DatabaseRules databaseRules,
                                                 Path oldBuildLog, Path newBuildLog,
                                                 MigrationExecutionResult migrationExecution,
                                                 com.twincheck.schema.SchemaSnapshot preSchema,
                                                 List<Scenario> scenarios) {
        RunReport report = new RunReport();
        report.setMigrationAware(true);
        report.setRunId(runId);
        report.setStartedAt(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        report.setFinishedAt(report.getStartedAt());
        report.setOldVersion(new RunReport.VersionInfo(PostgresFixture.OLD,
                request.oldApp().directory().toString(), request.oldApp().javaExecutable(),
                request.oldApp().jar().toString(), oldBuildLog.toString()));
        report.setNewVersion(new RunReport.VersionInfo(PostgresFixture.NEW,
                request.newApp().directory().toString(), request.newApp().javaExecutable(),
                request.newApp().jar().toString(), newBuildLog.toString()));
        report.setPostgresImage(config.getPostgresImage());
        report.setDatabaseScripts(config.resolvedOldDatabaseScripts());
        report.setNormalizationRules(rules.describe());
        report.setDatabaseNormalizationRules(databaseRules.describe());
        report.setMigrationExecution(migrationExecution);
        SchemaComparisonResult schema = new SchemaComparisonResult();
        schema.setPreMigration(preSchema);
        schema.setPostMigration(null);
        schema.setDifferences(List.of());
        report.setSchemaEvolution(schema);
        report.setScenarios(List.of());
        report.setDatabaseResults(List.of());
        report.setDifferences(List.of());
        report.setIgnoredDifferences(List.of());
        report.setSummary(new RunReport.Summary(0, 0, 0, false));
        FinalAssessment assessment = new FinalAssessment();
        assessment.setMigrationExecution("FAIL");
        assessment.setSchemaCompatibility("NOT_RUN");
        assessment.setDataPreservation("NOT_RUN");
        assessment.setApplicationBehaviour("NOT_RUN");
        assessment.setBusinessCorrectness("NOT_RUN");
        assessment.setOverallUpgradeVerdict("UNSAFE");
        assessment.setSummary("Migration failed before upgrade verification could complete. " + migrationExecution.getError());
        report.setFinalAssessment(assessment);
        List<String> limitations = new ArrayList<>(buildMigrationLimitations(config));
        limitations.add("Migration failed; post-migration scenarios, invariants, and runtime comparisons were not executed.");
        report.setLimitations(limitations);
        return report;
    }

    private List<DbDifference> filterExpectedMigrationDiffs(List<DbDifference> diffs, SchemaComparisonResult schemaEvolution) {
        if (schemaEvolution == null || schemaEvolution.getDifferences() == null) return diffs;
        java.util.Set<String> changedColumns = new java.util.HashSet<>();
        java.util.Set<String> changedTables = new java.util.HashSet<>();
        java.util.Set<String> tightenedColumns = new java.util.HashSet<>();
        for (com.twincheck.schema.SchemaDifference sd : schemaEvolution.getDifferences()) {
            if (sd.table() != null) changedTables.add(sd.table());
            String obj = sd.object() == null ? "" : sd.object();
            if (obj.contains(".")) {
                String col = obj.substring(obj.indexOf('.') + 1);
                if (col.contains("->")) { for (String p : col.split("->")) changedColumns.add(sd.table() + "." + p.trim()); }
                else changedColumns.add(sd.table() + "." + col);
            }
            if ("NULLABILITY_TIGHTENED".equals(sd.category())) tightenedColumns.add(obj);
            if ("TABLE_ADDED".equals(sd.category()) || "TABLE_DROPPED".equals(sd.category())) changedTables.add(sd.table());
        }
        List<DbDifference> out = new ArrayList<>();
        for (DbDifference d : diffs) {
            String cat = d.category();
            String colKey = d.table() + "." + d.column();
            if (java.util.Set.of("COLUMN_MISSING", "COLUMN_TYPE", "TABLE_MISSING", "PRIMARY_KEY_MISMATCH").contains(cat)) {
                // schema shape difference - reported in schema evolution section
                continue;
            }
            if ("NULLABILITY".equals(cat) && tightenedColumns.contains(colKey)) {
                // expected migration transformation (e.g. null backfill + NOT NULL)
                continue;
            }
            // column was renamed/transformed by migration - data diff expected
            if (changedColumns.contains(colKey) && ("DB_VALUE".equals(cat) || "DB_NUMERIC_VALUE".equals(cat) || "DB_NUMERIC_SCALE".equals(cat) || "NULLABILITY".equals(cat))) {
                // if this exact column was part of intentional migration change, suppress as schema-evolution related
                // but only for columns that are known transformed (rename targets/sources)
                if (schemaEvolution.getDifferences().stream().anyMatch(sd -> objMatches(sd, d.table(), d.column()))) {
                    continue;
                }
            }
            out.add(d);
        }
        return out;
    }

    private boolean objMatches(com.twincheck.schema.SchemaDifference sd, String table, String column) {
        if (!table.equals(sd.table())) return false;
        String obj = sd.object() == null ? "" : sd.object();
        if (obj.equals(table + "." + column)) return true;
        if (obj.contains("->")) {
            for (String p : obj.substring(obj.indexOf('.') + 1).split("->")) if (p.trim().equals(column)) return true;
        }
        return false;
    }

    private FinalAssessment buildFinalAssessment(MigrationExecutionResult migration,
                                                 SchemaComparisonResult schema,
                                                 PreservationResult preservation,
                                                 List<Difference> httpDiffs,
                                                 List<DbDifference> dbDiffs,
                                                 List<InvariantEvaluation> invariants) {
        FinalAssessment a = new FinalAssessment();
        a.setMigrationExecution(migration != null && migration.isSuccess() ? "PASS" : "FAIL");

        if (schema == null || schema.getDifferences() == null) {
            a.setSchemaCompatibility("NOT_RUN");
        } else if (schema.getDifferences().stream().anyMatch(d -> "POTENTIALLY_DESTRUCTIVE".equals(d.classification()))) {
            a.setSchemaCompatibility("FAIL");
        } else if (schema.getDifferences().stream().anyMatch(d -> "COMPATIBILITY_IMPACTING".equals(d.classification()) || "INCONCLUSIVE".equals(d.classification()))) {
            a.setSchemaCompatibility("WARN");
        } else {
            a.setSchemaCompatibility("PASS");
        }

        if (preservation == null || preservation.getContracts() == null || preservation.getContracts().isEmpty()) {
            a.setDataPreservation("NOT_RUN");
        } else if (preservation.hasFailures()) {
            a.setDataPreservation("FAIL");
        } else {
            a.setDataPreservation("PASS");
        }

        a.setApplicationBehaviour((httpDiffs.isEmpty() && dbDiffs.isEmpty()) ? "PASS" : "FAIL");

        if (invariants == null || invariants.isEmpty()) {
            a.setBusinessCorrectness("NOT_RUN");
        } else if (invariants.stream().anyMatch(i -> "INVARIANT_VIOLATION".equals(i.getClassification()))) {
            a.setBusinessCorrectness("FAIL");
        } else if (invariants.stream().anyMatch(i -> "INCONCLUSIVE".equals(i.getClassification())
                || "BEHAVIOURAL_DIFFERENCE".equals(i.getClassification()))) {
            a.setBusinessCorrectness("INCONCLUSIVE");
        } else {
            a.setBusinessCorrectness("PASS");
        }

        boolean unsafe = "FAIL".equals(a.getMigrationExecution())
                || "FAIL".equals(a.getSchemaCompatibility())
                || "WARN".equals(a.getSchemaCompatibility())
                || "FAIL".equals(a.getDataPreservation())
                || "FAIL".equals(a.getApplicationBehaviour())
                || "FAIL".equals(a.getBusinessCorrectness())
                || "INCONCLUSIVE".equals(a.getBusinessCorrectness())
                || "NOT_RUN".equals(a.getMigrationExecution())
                || "NOT_RUN".equals(a.getSchemaCompatibility())
                || "NOT_RUN".equals(a.getDataPreservation())
                || "NOT_RUN".equals(a.getApplicationBehaviour())
                || "NOT_RUN".equals(a.getBusinessCorrectness());
        a.setOverallUpgradeVerdict(unsafe ? "UNSAFE" : "SAFE");
        a.setSummary(String.format("migration=%s schema=%s data=%s behaviour=%s correctness=%s overall=%s",
                a.getMigrationExecution(), a.getSchemaCompatibility(), a.getDataPreservation(),
                a.getApplicationBehaviour(), a.getBusinessCorrectness(), a.getOverallUpgradeVerdict()));
        return a;
    }

    private List<String> buildMigrationLimitations(RunnerConfig config) {
        List<String> l = new ArrayList<>();
        l.add("Migration-aware mode compares old application behavior against the new application running on a migrated copy of the old database.");
        l.add("Schema comparison is metadata-based (PostgreSQL public schema) and classifies findings; intentional redesigns should be declared explicitly.");
        l.add("Preservation contracts validate configured business-critical records/fields; unconfigured data is not asserted.");
        l.add("Invariant evaluation is independent per version; old version behavior is not treated as proof of correctness.");
        if (config.isSqlEvidenceEnabled()) {
            l.add("SQL evidence is passive Postgres-side evidence (pg_stat_statements/pg_stat_database when available). Statement ordering and per-statement commit/rollback attribution may be unavailable.");
        } else {
            l.add("SQL evidence collection was not enabled for this run (sql-evidence-enabled=false).");
        }
        l.add("Concurrency observations are evidence from finite runs, not proof of absence of race conditions.");
        return l;
    }

    private void attachImpactEvidence(RunRequest request, RunReport report) {
        if (!request.config().isImpactAnalysis() || impactEvidenceService == null) {
            return;
        }
        try {
            report.setImpactEvidencePack(impactEvidenceService.analyze(request, report));
        } catch (Exception e) {
            // Impact analysis must not break the core run; record as explicit limitation.
            com.twincheck.impact.ImpactEvidencePack pack = new com.twincheck.impact.ImpactEvidencePack();
            pack.setEnabled(true);
            pack.setLimitations(List.of("Impact analysis failed: " + e.getMessage()));
            report.setImpactEvidencePack(pack);
            List<String> limitations = new ArrayList<>(report.getLimitations() == null ? List.of() : report.getLimitations());
            limitations.add("Impact analysis failed and was reported as inconclusive: " + e.getMessage());
            report.setLimitations(limitations);
        }
    }

    private void attachOperationalResilience(RunRequest request, RunReport report, Path reportDir) {
        if (!request.config().isOperationalResilience() || operationalResilienceService == null) {
            return;
        }
        try {
            report.setOperationalResilience(operationalResilienceService.analyze(request, report, reportDir));
        } catch (Exception e) {
            com.twincheck.operational.OperationalResilienceReport op = new com.twincheck.operational.OperationalResilienceReport();
            op.setEnabled(true);
            op.setVerdict(com.twincheck.operational.OperationalVerdict.INCONCLUSIVE);
            op.setVerdictReason("Operational resilience analysis failed: " + e.getMessage());
            op.getLimitations().add("Operational resilience analysis failed: " + e.getMessage());
            report.setOperationalResilience(op);
            List<String> limitations = new ArrayList<>(report.getLimitations() == null ? List.of() : report.getLimitations());
            limitations.add("Operational resilience analysis failed and was reported as inconclusive: " + e.getMessage());
            report.setLimitations(limitations);
        }
    }

    private List<String> redisArgs(RedisFixture redis, RunnerConfig config) {
        String host = redis.host();
        int port = redis.port();
        List<String> args = new ArrayList<>(List.of(
                "--spring.redis.host=" + host,
                "--spring.redis.port=" + port,
                "--spring.data.redis.host=" + host,
                "--spring.data.redis.port=" + port,
                "--spring.session.store-type=redis",
                "--spring.profiles.active=redis"));
        if (config.getRedisRegression() != null && !config.getRedisRegression().isBlank()) {
            args.add("--twincheck.redis.regression=" + config.getRedisRegression());
        }
        return args;
    }

    private void printSummary(RunReport report, Path reportDir, List<DbDifference> dbDifferences) {
        System.out.println("TwinCheck run: " + report.getRunId());
        System.out.println("Scenarios: " + report.getSummary().scenariosExecuted()
                + ", steps: " + report.getSummary().stepsExecuted());
        System.out.println("Differences: " + report.getSummary().differenceCount()
                + " (HTTP: " + report.getDifferences().size() + ", database: " + dbDifferences.size() + ")");
        for (Difference difference : report.getDifferences()) {
            System.out.println("  [HTTP " + difference.category() + "] " + difference.id()
                    + " — " + difference.detail());
            System.out.println("      old=" + redactor.redact(abbreviate(difference.oldValue())));
            System.out.println("      new=" + redactor.redact(abbreviate(difference.newValue())));
        }
        for (DbDifference difference : dbDifferences) {
            System.out.println("  [DB " + difference.category() + "] " + difference.id()
                    + " — " + difference.detail());
            System.out.println("      old=" + redactor.redact(abbreviate(difference.oldValue())));
            System.out.println("      new=" + redactor.redact(abbreviate(difference.newValue())));
        }
        if (report.getSummary().differenceCount() == 0) {
            System.out.println("  No differences: versions behaved identically for these scenarios.");
        }
        System.out.println("Report: " + reportDir.resolve("report.html"));
        System.out.println("Evidence: " + reportDir.resolve("report.json"));
    }

    private String abbreviate(String value) {
        if (value == null) {
            return "<absent>";
        }
        return value.length() <= 240 ? value : value.substring(0, 240) + "…";
    }
}
