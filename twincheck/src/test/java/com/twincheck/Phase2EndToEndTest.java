package com.twincheck;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.twincheck.scenario.ScenarioExecutor;
import com.twincheck.scenario.ScenarioLoader;
import com.twincheck.scenario.TemplateRenderer;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** End-to-end database comparison against both real applications. */
class Phase2EndToEndTest {

    private ScenarioDatabaseResult executeWithSnapshot(String scenarioFile, ScenarioExecutor executor,
                                                      ScenarioLoader loader, RunningApp oldApp,
                                                      RunningApp newApp, PostgresFixture fixture,
                                                      RunnerConfig config, NormalizationRules httpRules,
                                                      DatabaseRules dbRules, DatabaseSnapshotter snapshotter,
                                                      DbComparator comparator) throws Exception {
        List<String> scripts = PostgresFixtureIntegrationTest.scripts();
        fixture.reset(PostgresFixture.OLD, scripts);
        fixture.reset(PostgresFixture.NEW, scripts);
        var scenario = loader.load(Phase1EndToEndTest.root().resolve(scenarioFile));
        var httpResult = executor.execute(scenario, oldApp, newApp, config, httpRules);
        var oldSnapshot = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.OLD),
                config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
        var newSnapshot = snapshotter.snapshot(fixture.jdbcUrl(PostgresFixture.NEW),
                config.getSnapshotTables(), config.getTablePrimaryKeys(), config.isSnapshotAllTables(), null);
        var comparison = comparator.compare(scenario.getName(), oldSnapshot, newSnapshot, dbRules);
        return new ScenarioDatabaseResult(scenario.getName(), oldSnapshot, newSnapshot,
                comparison.differences(), comparison.ignored());
    }

    @Test
    void detectsPrecisionAndPartialTransferAndHasNoFalsePositives() throws Exception {
        RunnerConfig config = new RunnerConfig();
        config.setOldJava(Phase1EndToEndTest.java17());
        config.setNewJava(Phase1EndToEndTest.java21());
        config.setSkipBuild(true);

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

        JsonPointerResolver pointer = new JsonPointerResolver();
        ScenarioExecutor executor = new ScenarioExecutor(new HttpCaller(new ObjectMapper(), redactor),
                new TemplateRenderer(), pointer, new ResponseComparator(pointer));
        ScenarioLoader loader = new ScenarioLoader();
        NormalizationRules httpRules = new NormalizationRules(config.getIgnoredHeaders(),
                config.getIgnoredJsonPaths(), config.getIdMappings());
        DatabaseRules dbRules = new DatabaseRules(config);
        DatabaseSnapshotter snapshotter = new DatabaseSnapshotter();
        DbComparator comparator = new DbComparator();

        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start(config.getPostgresImage(), PostgresFixtureIntegrationTest.scripts());
            RunningApp oldRunning = launcher.start(oldApp, fixture.jdbcUrl(PostgresFixture.OLD), config, logs);
            RunningApp newRunning = launcher.start(newApp, fixture.jdbcUrl(PostgresFixture.NEW), config, logs);
            try {
                var baseline = executeWithSnapshot("examples/scenarios/phase1-baseline.yaml", executor,
                        loader, oldRunning, newRunning, fixture, config, httpRules, dbRules, snapshotter, comparator);
                assertThat(baseline.differences()).as("identical behaviour must not produce DB false positives")
                        .isEmpty();

                var precision = executeWithSnapshot("examples/scenarios/phase2-precision.yaml", executor,
                        loader, oldRunning, newRunning, fixture, config, httpRules, dbRules, snapshotter, comparator);
                assertThat(precision.differences()).anySatisfy(d -> {
                    assertThat(d.table()).isEqualTo("accounts");
                    assertThat(d.primaryKey()).isEqualTo("3");
                    assertThat(d.column()).isEqualTo("balance");
                    assertThat(d.category()).isEqualTo("DB_NUMERIC_VALUE");
                    assertThat(d.oldValue()).isEqualTo("11.0100");
                    assertThat(d.newValue()).isEqualTo("11.0000");
                });
                assertThat(precision.differences()).anySatisfy(d -> {
                    assertThat(d.table()).isEqualTo("transactions");
                    assertThat(d.column()).isEqualTo("amount");
                    assertThat(d.oldValue()).isEqualTo("1.0050");
                    assertThat(d.newValue()).isEqualTo("1.0000");
                });

                var partial = executeWithSnapshot("examples/scenarios/phase2-partial-transfer.yaml", executor,
                        loader, oldRunning, newRunning, fixture, config, httpRules, dbRules, snapshotter, comparator);
                assertThat(partial.differences()).anySatisfy(d -> {
                    assertThat(d.table()).isEqualTo("accounts");
                    assertThat(d.primaryKey()).isEqualTo("1");
                    assertThat(d.column()).isEqualTo("balance");
                    assertThat(d.oldValue()).isEqualTo("90.0000");
                    assertThat(d.newValue()).isEqualTo("85.0000");
                });
                assertThat(partial.differences()).anySatisfy(d -> {
                    assertThat(d.table()).isEqualTo("transactions");
                    assertThat(d.category()).isEqualTo("ROW_INSERTED");
                    assertThat(d.newValue()).contains("TRANSFER_OUT");
                });
            } finally {
                launcher.stop(oldRunning);
                launcher.stop(newRunning);
            }
        }
    }
}
