package com.twincheck;

import com.twincheck.adversarial.AdversarialGenerator;
import com.twincheck.app.AppLauncher;
import com.twincheck.app.AppSpec;
import com.twincheck.compare.ResponseComparator;
import com.twincheck.config.ConfigLoader;
import com.twincheck.config.RunnerConfig;
import com.twincheck.dbstate.DatabaseSnapshotter;
import com.twincheck.dbstate.DbComparator;
import com.twincheck.impact.ChangeInventoryBuilder;
import com.twincheck.impact.ImpactEvidenceService;
import com.twincheck.invariant.InvariantEvaluator;
import com.twincheck.migration.SqlMigrationExecutor;
import com.twincheck.preservation.PreservationEvaluator;
import com.twincheck.report.EvidenceReporter;
import com.twincheck.report.FinalAssessment;
import com.twincheck.report.RunReport;
import com.twincheck.report.RunRequest;
import com.twincheck.report.RunService;
import com.twincheck.scenario.HttpCaller;
import com.twincheck.scenario.JsonPointerResolver;
import com.twincheck.scenario.ScenarioExecutor;
import com.twincheck.scenario.ScenarioLoader;
import com.twincheck.scenario.TemplateRenderer;
import com.twincheck.schema.SchemaComparator;
import com.twincheck.schema.SchemaInspector;
import com.twincheck.sqlevidence.SqlEvidenceCollector;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class Phase4MigrationAwareEndToEndTest {

    @Test
    void safeMigrationPassesAndUnsafeMigrationIsDetected() throws Exception {
        Path root = Phase1EndToEndTest.root();
        RunnerConfig safe = new ConfigLoader().load(root.resolve("examples/migration-aware/safe.yaml"));
        RunnerConfig unsafe = new ConfigLoader().load(root.resolve("examples/migration-aware/unsafe.yaml"));
        for (RunnerConfig cfg : List.of(safe, unsafe)) {
            cfg.setOldJava(Phase1EndToEndTest.java17());
            cfg.setNewJava(Phase1EndToEndTest.java21());
            cfg.setSkipBuild(true);
            cfg.setReportDirectory(root.resolve("reports").toString());
            cfg.setOldDatabaseScripts(cfg.getOldDatabaseScripts().stream().map(s -> root.resolve(s).toString()).toList());
            cfg.setDatabaseScripts(cfg.getDatabaseScripts().stream().map(s -> root.resolve(s).toString()).toList());
            cfg.setMigrationScripts(cfg.getMigrationScripts().stream().map(s -> root.resolve(s).toString()).toList());
            if (cfg.getInvariantsFile() != null) cfg.setInvariantsFile(root.resolve(cfg.getInvariantsFile()).toString());
            // keep test fast/stable
            cfg.setSqlEvidenceEnabled(false);
        }

        AppSpec oldApp = new AppSpec("old", root.resolve("demo/bank-v1"), safe.getOldJava(), "bank-v1");
        AppSpec newApp = new AppSpec("new", root.resolve("demo/bank-v2"), safe.getNewJava(), "bank-v2");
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
        RunService runService = new RunService(
                new ScenarioLoader(),
                new ScenarioExecutor(new HttpCaller(mapper, redactor), new TemplateRenderer(), pointer, new ResponseComparator(pointer)),
                launcher, new EvidenceReporter(), redactor,
                new DatabaseSnapshotter(), new DbComparator(), new AdversarialGenerator(),
                new SqlMigrationExecutor(), new SchemaInspector(), new SchemaComparator(),
                new PreservationEvaluator(), new InvariantEvaluator(), new SqlEvidenceCollector(),
                new ImpactEvidenceService(new ChangeInventoryBuilder()),
                new com.twincheck.statecompat.StateCompatibilityExecutor(new HttpCaller(mapper, redactor), new TemplateRenderer(), pointer),
                null);

        List<Path> scenarios = List.of(root.resolve("examples/scenarios/phase1-baseline.yaml"));

        RunReport safeReport = runService.run(new RunRequest(oldApp, newApp, scenarios, safe));
        assertThat(safeReport.isMigrationAware()).isTrue();
        assertThat(safeReport.getMigrationExecution()).isNotNull();
        assertThat(safeReport.getMigrationExecution().isSuccess()).isTrue();
        assertThat(safeReport.getSchemaEvolution()).isNotNull();
        assertThat(safeReport.getSchemaEvolution().getDifferences()).anySatisfy(d -> {
            assertThat(d.category()).isIn("COLUMN_ADDED", "NULLABILITY_TIGHTENED", "COLUMN_RENAMED");
        });
        assertThat(safeReport.getDataPreservation()).isNotNull();
        assertThat(safeReport.getDataPreservation().hasFailures()).isFalse();
        FinalAssessment safeAssessment = safeReport.getFinalAssessment();
        assertThat(safeAssessment).isNotNull();
        assertThat(safeAssessment.getMigrationExecution()).isEqualTo("PASS");
        assertThat(safeAssessment.getDataPreservation()).isEqualTo("PASS");
        assertThat(safeAssessment.getApplicationBehaviour()).isEqualTo("PASS");

        RunReport unsafeReport = runService.run(new RunRequest(oldApp, newApp, scenarios, unsafe));
        assertThat(unsafeReport.getMigrationExecution().isSuccess()).isTrue();
        assertThat(unsafeReport.getDataPreservation().hasFailures()).isTrue();
        assertThat(unsafeReport.getDataPreservation().getContracts()).flatExtracting(c -> c.getFindings())
                .anySatisfy(f -> {
                    assertThat(f.category()).isIn("RECORD_MISSING", "ROW_COUNT_REDUCED", "VALUE_CHANGED", "LOSSY_CONVERSION");
                    assertThat(f.contractTable()).isIn("payments", "accounts");
                });
        assertThat(unsafeReport.getFinalAssessment().getDataPreservation()).isEqualTo("FAIL");
        assertThat(unsafeReport.getSchemaEvolution().getDifferences()).anySatisfy(d -> {
            assertThat(d.category()).isIn("PRECISION_REDUCED", "TYPE_CHANGED");
        });
    }
}
