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
import com.twincheck.scenario.HttpCaller;
import com.twincheck.scenario.JsonPointerResolver;
import com.twincheck.scenario.ScenarioExecutor;
import com.twincheck.scenario.ScenarioExecutor.ScenarioResult;
import com.twincheck.scenario.ScenarioLoader;
import com.twincheck.scenario.StepResult;
import com.twincheck.scenario.TemplateRenderer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** End-to-end: both real applications, two real PostgreSQL containers, authored scenarios. */
class Phase1EndToEndTest {

    static Path root() {
        return Path.of(System.getProperty("user.dir")).getParent().toAbsolutePath();
    }

    static String java17() throws IOException {
        Path tools = root().resolve(".tools");
        try (var stream = Files.list(tools)) {
            Path jdk = stream.filter(path -> path.getFileName().toString().startsWith("jdk-17"))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("JDK 17 not found in " + tools));
            return jdk.resolve("Contents/Home/bin/java").toString();
        }
    }

    static String java21() {
        return Path.of(System.getProperty("java.home")).resolve("bin/java").toString();
    }

    @Test
    void detectsDateRegressionAndProducesNoFalsePositivesOnIdenticalBehaviour() throws Exception {
        RunnerConfig config = new RunnerConfig();
        config.setOldJava(java17());
        config.setNewJava(java21());
        config.setSkipBuild(true);

        AppSpec oldApp = new AppSpec("old", root().resolve("demo/bank-v1"), config.getOldJava(), "bank-v1");
        AppSpec newApp = new AppSpec("new", root().resolve("demo/bank-v2"), config.getNewJava(), "bank-v2");

        Redactor redactor = new Redactor();
        AppLauncher launcher = new AppLauncher(redactor);
        Path logs = Path.of("target", "e2e-logs");
        if (!Files.isRegularFile(oldApp.jar()) || !Files.isRegularFile(newApp.jar())) {
            RunnerConfig buildConfig = new RunnerConfig();
            launcher.build(oldApp, buildConfig, logs.resolve("build-old.log"));
            launcher.build(newApp, buildConfig, logs.resolve("build-new.log"));
        }
        assertThat(oldApp.jar()).exists();
        assertThat(newApp.jar()).exists();
        ObjectMapper mapper = new ObjectMapper();
        JsonPointerResolver pointer = new JsonPointerResolver();
        ScenarioExecutor executor = new ScenarioExecutor(
                new HttpCaller(mapper, redactor), new TemplateRenderer(), pointer,
                new ResponseComparator(pointer));
        ScenarioLoader loader = new ScenarioLoader();
        NormalizationRules rules = new NormalizationRules(config.getIgnoredHeaders(),
                config.getIgnoredJsonPaths(), config.getIdMappings());

        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start(config.getPostgresImage(), PostgresFixtureIntegrationTest.scripts());
            RunningApp oldRunning = launcher.start(oldApp, fixture.jdbcUrl(PostgresFixture.OLD), config, logs);
            RunningApp newRunning = launcher.start(newApp, fixture.jdbcUrl(PostgresFixture.NEW), config, logs);
            try {
                List<String> scripts = PostgresFixtureIntegrationTest.scripts();
                fixture.reset(PostgresFixture.OLD, scripts);
                fixture.reset(PostgresFixture.NEW, scripts);
                ScenarioResult dateScenario = executor.execute(
                        loader.load(root().resolve("examples/scenarios/phase1-date-regression.yaml")),
                        oldRunning, newRunning, config, rules);
                fixture.reset(PostgresFixture.OLD, scripts);
                fixture.reset(PostgresFixture.NEW, scripts);
                ScenarioResult baseline = executor.execute(
                        loader.load(root().resolve("examples/scenarios/phase1-baseline.yaml")),
                        oldRunning, newRunning, config, rules);

                assertThat(dateScenario.differences())
                        .anySatisfy(difference -> {
                            assertThat(difference.category()).isEqualTo("DATE_SERIALIZATION");
                            assertThat(difference.path()).isEqualTo("$.createdAt");
                            assertThat(difference.oldValue()).isEqualTo("2024-01-15 09:30:00");
                            assertThat(difference.newValue()).isEqualTo("2024-01-15T09:30:00");
                            assertThat(difference.id()).contains("phase1-date-regression");
                        });
                assertThat(dateScenario.steps().get(0).oldExchange().responseBody())
                        .contains("2024-01-15 09:30:00");
                assertThat(dateScenario.steps().get(0).newExchange().responseBody())
                        .contains("2024-01-15T09:30:00");

                assertThat(baseline.differences()).as("identical behaviour must not produce false positives")
                        .isEmpty();
                StepResult deposit = baseline.steps().stream()
                        .filter(step -> step.name().equals("deposit-into-carol")).findFirst().orElseThrow();
                assertThat(deposit.oldExchange().path()).matches("/accounts/\\d+/deposit");
                assertThat(deposit.newExchange().path()).isEqualTo(deposit.oldExchange().path());
                assertThat(deposit.oldExchange().responseBody()).contains("30.2500");
                assertThat(baseline.steps().stream()
                        .filter(step -> step.name().equals("insufficient-funds"))
                        .findFirst().orElseThrow().oldExchange().status()).isEqualTo(400);
            } finally {
                launcher.stop(oldRunning);
                launcher.stop(newRunning);
            }
        }
    }
}
