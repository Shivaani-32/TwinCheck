package com.twincheck;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.twincheck.adversarial.AdversarialGenerator;
import com.twincheck.app.AppLauncher;
import com.twincheck.app.AppSpec;
import com.twincheck.app.RunningApp;
import com.twincheck.compare.NormalizationRules;
import com.twincheck.compare.ResponseComparator;
import com.twincheck.config.RunnerConfig;
import com.twincheck.db.PostgresFixture;
import com.twincheck.db.PostgresFixtureIntegrationTest;
import com.twincheck.dbstate.DatabaseRules;
import com.twincheck.dbstate.DatabaseSnapshotter;
import com.twincheck.dbstate.DbComparator;
import com.twincheck.dbstate.ScenarioDatabaseResult;
import com.twincheck.scenario.HttpCaller;
import com.twincheck.scenario.JsonPointerResolver;
import com.twincheck.scenario.Scenario;
import com.twincheck.scenario.ScenarioExecutor;
import com.twincheck.scenario.ScenarioExecutor.ScenarioResult;
import com.twincheck.scenario.ScenarioLoader;
import com.twincheck.scenario.TemplateRenderer;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** End-to-end adversarial scenarios: retries, concurrency and boundary inputs. */
class Phase3EndToEndTest {

    private ScenarioDatabaseResult execute(String scenarioFile, ScenarioExecutor executor,
                                          ScenarioLoader loader, RunningApp oldApp,
                                          RunningApp newApp, PostgresFixture fixture,
                                          RunnerConfig config, NormalizationRules httpRules,
                                          DatabaseRules dbRules, DatabaseSnapshotter snapshotter,
                                          DbComparator comparator) throws Exception {
        List<String> scripts = PostgresFixtureIntegrationTest.scripts();
        fixture.reset(PostgresFixture.OLD, scripts);
        fixture.reset(PostgresFixture.NEW, scripts);
        Scenario scenario = loader.load(Phase1EndToEndTest.root().resolve(scenarioFile));
        executor.execute(scenario, oldApp, newApp, config, httpRules);
        var oldSnapshot = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.OLD),
                config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
        var newSnapshot = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.NEW),
                config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
        var comparison = comparator.compare(scenario.getName(), oldSnapshot, newSnapshot, dbRules);
        return new ScenarioDatabaseResult(scenario.getName(), oldSnapshot, newSnapshot,
                comparison.differences(), comparison.ignored());
    }

    private ScenarioDatabaseResult executeGenerated(Scenario scenario, ScenarioExecutor executor,
                                                    RunningApp oldApp, RunningApp newApp,
                                                    PostgresFixture fixture, RunnerConfig config,
                                                    NormalizationRules httpRules, DatabaseRules dbRules,
                                                    DatabaseSnapshotter snapshotter, DbComparator comparator)
            throws Exception {
        List<String> scripts = PostgresFixtureIntegrationTest.scripts();
        fixture.reset(PostgresFixture.OLD, scripts);
        fixture.reset(PostgresFixture.NEW, scripts);
        ScenarioResult httpResult = executor.execute(scenario, oldApp, newApp, config, httpRules);
        var oldSnapshot = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.OLD),
                config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
        var newSnapshot = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.NEW),
                config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
        var comparison = comparator.compare(scenario.getName(), oldSnapshot, newSnapshot, dbRules);
        // Attach HTTP distribution differences for concurrent scenarios through the result we return
        return new ScenarioDatabaseResult(scenario.getName(), oldSnapshot, newSnapshot,
                merge(httpResult, comparison), comparison.ignored());
    }

    private List<com.twincheck.dbstate.DbDifference> merge(ScenarioResult httpResult,
                                                           DbComparator.DbComparison comparison) {
        // Keep DB differences as the authoritative persisted evidence; HTTP differences are
        // asserted separately in the test where needed.
        return comparison.differences();
    }

    @Test
    void detectsRetryAndConcurrentRegressionsWithoutBoundaryFalsePositives() throws Exception {
        RunnerConfig config = new RunnerConfig();
        config.setOldJava(Phase1EndToEndTest.java17());
        config.setNewJava(Phase1EndToEndTest.java21());
        config.setSkipBuild(true);
        config.setGenerateAdversarial(true);
        config.setAdversarialConcurrency(10);
        config.setAdversarialIterations(1);

        AppSpec oldApp = new AppSpec("old", Phase1EndToEndTest.root().resolve("demo/bank-v1"),
                config.getOldJava(), "bank-v1");
        AppSpec newApp = new AppSpec("new", Phase1EndToEndTest.root().resolve("demo/bank-v2"),
                config.getNewJava(), "bank-v2");
        Redactor redactor = new Redactor();
        AppLauncher launcher = new AppLauncher(redactor);
        Path logs = Path.of("target", "e2e-logs");
        if (!Files.isRegularFile(oldApp.jar()) || !Files.isRegularFile(newApp.jar())) {
            RunnerConfig buildConfig = new RunnerConfig();
            launcher.build(oldApp, buildConfig, logs.resolve("build-old.log"));
            launcher.build(newApp, buildConfig, logs.resolve("build-new.log"));
        }

        ObjectMapper mapper = new ObjectMapper();
        JsonPointerResolver pointer = new JsonPointerResolver();
        ScenarioExecutor executor = new ScenarioExecutor(new HttpCaller(mapper, redactor),
                new TemplateRenderer(), pointer, new ResponseComparator(pointer));
        ScenarioLoader loader = new ScenarioLoader();
        NormalizationRules httpRules = new NormalizationRules(config.getIgnoredHeaders(),
                config.getIgnoredJsonPaths(), config.getIdMappings());
        DatabaseRules dbRules = new DatabaseRules(config);
        DatabaseSnapshotter snapshotter = new DatabaseSnapshotter();
        DbComparator comparator = new DbComparator();
        AdversarialGenerator generator = new AdversarialGenerator();

        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start(config.getPostgresImage(), PostgresFixtureIntegrationTest.scripts());
            RunningApp oldRunning = launcher.start(oldApp, fixture.jdbcUrl(PostgresFixture.OLD), config, logs);
            RunningApp newRunning = launcher.start(newApp, fixture.jdbcUrl(PostgresFixture.NEW), config, logs);
            try {
                // Regression #1: duplicate payment on retry
                Scenario retry = generator.retryPaymentScenario();
                List<String> scripts = PostgresFixtureIntegrationTest.scripts();
                fixture.reset(PostgresFixture.OLD, scripts);
                fixture.reset(PostgresFixture.NEW, scripts);
                ScenarioResult retryHttp = executor.execute(retry, oldRunning, newRunning, config, httpRules);
                var oldSnap = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.OLD),
                        config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
                var newSnap = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.NEW),
                        config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
                var retryDb = comparator.compare(retry.getName(), oldSnap, newSnap, dbRules);
                assertThat(retryHttp.differences().size() + retryDb.differences().size())
                        .as("retry idempotency regression must be detected by HTTP or DB evidence")
                        .isGreaterThan(0);
                assertThat(retryDb.differences()).anySatisfy(d -> {
                    assertThat(d.table()).isEqualTo("payments");
                    assertThat(d.category()).isIn("ROW_INSERTED", "ROW_DELETED", "DB_VALUE", "DB_NUMERIC_VALUE");
                });

                // Regression #3: concurrent withdrawal overdraft
                Scenario concurrent = generator.concurrentWithdrawalScenario(config);
                fixture.reset(PostgresFixture.OLD, scripts);
                fixture.reset(PostgresFixture.NEW, scripts);
                ScenarioResult concHttp = executor.execute(concurrent, oldRunning, newRunning, config, httpRules);
                var oldConc = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.OLD),
                        config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
                var newConc = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.NEW),
                        config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
                var concDb = comparator.compare(concurrent.getName(), oldConc, newConc, dbRules);
                boolean distributionDiffers = concHttp.differences().stream()
                        .anyMatch(d -> "CONCURRENT_DISTRIBUTION".equals(d.category()));
                boolean dbDiffers = !concDb.differences().isEmpty();
                assertThat(distributionDiffers || dbDiffers)
                        .as("concurrent withdrawal regression must be detected; distributionDiff=%s dbDiffs=%s",
                                distributionDiffers, concDb.differences())
                        .isTrue();

                // Boundary/invalid inputs should not produce false-positive behavioural drift
                for (Scenario boundary : generator.boundaryScenarios()) {
                    fixture.reset(PostgresFixture.OLD, scripts);
                    fixture.reset(PostgresFixture.NEW, scripts);
                    ScenarioResult boundaryHttp = executor.execute(boundary, oldRunning, newRunning, config, httpRules);
                    var oldB = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.OLD),
                            config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
                    var newB = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.NEW),
                            config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
                    var boundaryDb = comparator.compare(boundary.getName(), oldB, newB, dbRules);
                    assertThat(boundaryHttp.differences())
                            .as("boundary scenario %s should not produce HTTP false positives", boundary.getName())
                            .isEmpty();
                    assertThat(boundaryDb.differences())
                            .as("boundary scenario %s should not produce DB false positives", boundary.getName())
                            .isEmpty();
                }
            } finally {
                launcher.stop(oldRunning);
                launcher.stop(newRunning);
            }
        }
    }
}
