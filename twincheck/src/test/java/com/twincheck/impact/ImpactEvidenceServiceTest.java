package com.twincheck.impact;

import com.twincheck.app.AppSpec;
import com.twincheck.compare.Difference;
import com.twincheck.config.RunnerConfig;
import com.twincheck.dbstate.DbDifference;
import com.twincheck.dbstate.ScenarioDatabaseResult;
import com.twincheck.report.RunReport;
import com.twincheck.report.RunRequest;
import com.twincheck.scenario.RecordedExchange;
import com.twincheck.scenario.ScenarioExecutor.ScenarioResult;
import com.twincheck.scenario.StepResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ImpactEvidenceServiceTest {

    @TempDir
    Path temp;

    @Test
    void detectsDependencyRuntimeConfigSourceAndMigrationChanges() throws Exception {
        Path oldDir = temp.resolve("old");
        Path newDir = temp.resolve("new");
        Files.createDirectories(oldDir);
        Files.createDirectories(newDir);

        Files.writeString(oldDir.resolve("pom.xml"), pom("2.7.18", "17", "postgresql", "42.6.0"));
        Files.writeString(newDir.resolve("pom.xml"), pom("3.5.16", "21", "postgresql", "42.7.0"));

        Files.createDirectories(oldDir.resolve("src/main/resources"));
        Files.createDirectories(newDir.resolve("src/main/resources"));
        Files.writeString(oldDir.resolve("src/main/resources/application.properties"), "server.port=8080\nfeature.flag=false\n");
        Files.writeString(newDir.resolve("src/main/resources/application.properties"), "server.port=8080\nfeature.flag=true\n");

        Files.createDirectories(oldDir.resolve("src/main/java/com/example"));
        Files.createDirectories(newDir.resolve("src/main/java/com/example"));
        Files.writeString(oldDir.resolve("src/main/java/com/example/App.java"), "class App { String v(){ return \"old\"; } }\n");
        Files.writeString(newDir.resolve("src/main/java/com/example/App.java"), "class App { String v(){ return \"new\"; } }\n");
        Files.writeString(newDir.resolve("src/main/java/com/example/NewOnly.java"), "class NewOnly {}\n");

        Path migOld = temp.resolve("mig-old.sql");
        Path migNew = temp.resolve("mig-new.sql");
        Files.writeString(migOld, "CREATE TABLE t(id int);\n");
        Files.writeString(migNew, "CREATE TABLE t(id bigint);\n");

        RunnerConfig config = new RunnerConfig();
        config.setOldDatabaseScripts(List.of(migOld.toString()));
        config.setMigrationScripts(List.of(migNew.toString()));

        ChangeInventory inv = new ChangeInventoryBuilder().build(oldDir, newDir, config);

        assertThat(inv.getDependencyChanges()).anySatisfy(c -> {
            assertThat(c.kind()).isEqualTo("DEPENDENCY");
            assertThat(c.detail()).contains("postgresql");
        });
        assertThat(inv.getRuntimeChanges()).anySatisfy(c -> assertThat(c.kind()).isEqualTo("SPRING_BOOT_VERSION"));
        assertThat(inv.getRuntimeChanges()).anySatisfy(c -> assertThat(c.kind()).isEqualTo("JAVA_VERSION"));
        assertThat(inv.getConfigChanges()).anySatisfy(c -> {
            assertThat(c.path()).contains("application.properties");
            assertThat(c.changeType()).isEqualTo("MODIFIED");
        });
        assertThat(inv.getSourceCodeChanges()).anySatisfy(c -> assertThat(c.path()).contains("App.java"));
        assertThat(inv.getSourceCodeChanges()).anySatisfy(c -> {
            assertThat(c.path()).contains("NewOnly.java");
            assertThat(c.changeType()).isEqualTo("ADDED");
        });
        assertThat(inv.getMigrationScriptChanges()).isNotEmpty();
        assertThat(inv.getSummary().totalChanges()).isGreaterThan(0);
    }

    @Test
    void correlatesDateSerializationRegressionToActualSourceChange() throws Exception {
        Path oldDir = temp.resolve("old-date");
        Path newDir = temp.resolve("new-date");
        writeDateApp(oldDir, "yyyy-MM-dd HH:mm:ss");
        writeDateApp(newDir, "yyyy-MM-dd'T'HH:mm:ss");

        RunReport report = baseReport();
        Difference diff = new Difference("sc/step/DATE_SERIALIZATION/$.createdAt", "sc", "step",
                "DATE_SERIALIZATION", "$.createdAt", "Date format differs",
                "2024-01-15 09:30:00", "2024-01-15T09:30:00", "MAJOR");
        report.setDifferences(List.of(diff));
        report.setScenarios(List.of(scenarioWithStep("sc", "step", "/accounts/1")));

        ImpactEvidencePack pack = analyze(oldDir, newDir, report, new RunnerConfig());

        assertThat(pack.getCorrelations()).isNotEmpty();
        RegressionCorrelation c = pack.getCorrelations().get(0);
        assertThat(c.getRegression().id()).isEqualTo(diff.id());
        assertThat(c.getRegression().category()).isEqualTo("DATE_SERIALIZATION");
        assertThat(c.getChanges()).isNotEmpty();
        assertThat(c.getClassification()).isIn(
                RegressionCorrelation.DIRECT_EVIDENCE, RegressionCorrelation.STRONG_CORRELATION);
        assertThat(c.getSupportingEvidence()).isNotEmpty();
        assertThat(c.getUncertainty()).isNotBlank();
        assertThat(c.getChanges()).anySatisfy(ch -> assertThat(ch.path()).contains("DateFormats.java"));
    }

    @Test
    void correlatesNumericDbRegressionToActualSourceChange() throws Exception {
        Path oldDir = temp.resolve("old-num");
        Path newDir = temp.resolve("new-num");
        writeMoneyApp(oldDir, false);
        writeMoneyApp(newDir, true);

        RunReport report = baseReport();
        DbDifference diff = new DbDifference("sc/accounts/3/balance/DB_NUMERIC_VALUE", "sc", "accounts", "3",
                "balance", "DB_NUMERIC_VALUE", "Numeric value differs", "11.0100", "11.0000", "MAJOR");
        report.setDatabaseResults(List.of(new ScenarioDatabaseResult("sc", List.of(), List.of(), List.of(diff), List.of())));

        ImpactEvidencePack pack = analyze(oldDir, newDir, report, new RunnerConfig());

        assertThat(pack.getCorrelations()).anySatisfy(c -> {
            assertThat(c.getRegression().source()).isEqualTo("DB_DIFFERENCE");
            assertThat(c.getRegression().category()).isEqualTo("DB_NUMERIC_VALUE");
            assertThat(c.getChanges()).isNotEmpty();
            assertThat(c.getClassification()).isIn(RegressionCorrelation.DIRECT_EVIDENCE, RegressionCorrelation.STRONG_CORRELATION, RegressionCorrelation.POSSIBLE_CORRELATION);
            assertThat(c.getImpacted().getTables()).contains("accounts");
        });
    }

    @Test
    void noCorrelationWhenNoSupportingChangeEvidence() throws Exception {
        Path oldDir = temp.resolve("old-none");
        Path newDir = temp.resolve("new-none");
        Files.createDirectories(oldDir.resolve("src/main/java"));
        Files.createDirectories(newDir.resolve("src/main/java"));
        Files.writeString(oldDir.resolve("src/main/java/A.java"), "class A {}");
        Files.writeString(newDir.resolve("src/main/java/A.java"), "class A {}");

        RunReport report = baseReport();
        report.setDifferences(List.of(new Difference("id", "sc", "step", "STATUS", "$",
                "status differs", "200", "500", "MAJOR")));
        report.setScenarios(List.of(scenarioWithStep("sc", "step", "/x")));

        ImpactEvidencePack pack = analyze(oldDir, newDir, report, new RunnerConfig());
        assertThat(pack.getCorrelations()).isEmpty();
        assertThat(pack.getLimitations()).anyMatch(l -> l.toLowerCase().contains("correlation") || l.toLowerCase().contains("causation"));
    }

    @Test
    void reportGenerationIncludesImpactEvidencePack() throws Exception {
        Path oldDir = temp.resolve("old-rpt");
        Path newDir = temp.resolve("new-rpt");
        writeDateApp(oldDir, "yyyy-MM-dd HH:mm:ss");
        writeDateApp(newDir, "yyyy-MM-dd'T'HH:mm:ss");

        RunReport report = baseReport();
        report.setDifferences(List.of(new Difference("sc/step/DATE_SERIALIZATION/$.createdAt", "sc", "step",
                "DATE_SERIALIZATION", "$.createdAt", "Date format differs",
                "2024-01-15 09:30:00", "2024-01-15T09:30:00", "MAJOR")));
        report.setScenarios(List.of(scenarioWithStep("sc", "step", "/accounts/1")));
        ImpactEvidencePack pack = analyze(oldDir, newDir, report, new RunnerConfig());
        report.setImpactEvidencePack(pack);

        com.twincheck.report.EvidenceReporter reporter = new com.twincheck.report.EvidenceReporter();
        Path dir = temp.resolve("report");
        reporter.write(dir, report);

        String json = Files.readString(dir.resolve("report.json"));
        String html = Files.readString(dir.resolve("report.html"));
        assertThat(json).contains("\"impactEvidencePack\"");
        assertThat(json).contains("\"changeInventory\"");
        assertThat(json).contains("DATE_SERIALIZATION");
        assertThat(html).contains("Upgrade impact evidence pack");
        assertThat(html).contains("Correlation does not prove causation");
        assertThat(html).contains("DateFormats.java");
    }

    private ImpactEvidencePack analyze(Path oldDir, Path newDir, RunReport report, RunnerConfig config) {
        config.setImpactAnalysis(true);
        ImpactEvidenceService service = new ImpactEvidenceService(new ChangeInventoryBuilder());
        RunRequest request = new RunRequest(new AppSpec("old", oldDir, "java", "old"),
                new AppSpec("new", newDir, "java", "new"), List.of(), config);
        return service.analyze(request, report);
    }

    private static RunReport baseReport() {
        RunReport r = new RunReport();
        r.setRunId("run-test");
        r.setStartedAt("now");
        r.setFinishedAt("now");
        r.setOldVersion(new RunReport.VersionInfo("old", "/old", "java", "old.jar", "old.log"));
        r.setNewVersion(new RunReport.VersionInfo("new", "/new", "java", "new.jar", "new.log"));
        r.setPostgresImage("postgres:16");
        r.setDatabaseScripts(List.of());
        r.setNormalizationRules(List.of());
        r.setDatabaseNormalizationRules(List.of());
        r.setScenarios(List.of());
        r.setDifferences(List.of());
        r.setIgnoredDifferences(List.of());
        r.setDatabaseResults(List.of());
        r.setSummary(new RunReport.Summary(0, 0, 0, false));
        r.setLimitations(List.of());
        return r;
    }

    private static ScenarioResult scenarioWithStep(String scenario, String step, String path) {
        RecordedExchange oldEx = new RecordedExchange(step, "GET", path, Map.of(), "", 200, Map.of(), "{}", 1);
        RecordedExchange newEx = new RecordedExchange(step, "GET", path, Map.of(), "", 200, Map.of(), "{}", 1);
        StepResult sr = new StepResult(step, oldEx, newEx, List.of(), List.of());
        return new ScenarioResult(scenario, "desc", List.of(sr));
    }

    private static void writeDateApp(Path dir, String pattern) throws Exception {
        Files.createDirectories(dir.resolve("src/main/java/com/example"));
        Files.writeString(dir.resolve("pom.xml"), pom("3.5.16", "21", "spring-boot-starter-web", "managed"));
        Files.writeString(dir.resolve("src/main/java/com/example/DateFormats.java"),
                "package com.example;\npublic final class DateFormats {\n  public static final String TIMESTAMP_PATTERN = \"" + pattern + "\";\n}\n");
    }

    private static void writeMoneyApp(Path dir, boolean withPersist) throws Exception {
        Files.createDirectories(dir.resolve("src/main/java/com/example"));
        Files.writeString(dir.resolve("pom.xml"), pom("3.5.16", "21", "spring-boot-starter-web", "managed"));
        String persist = withPersist
                ? "  public static java.math.BigDecimal persist(java.math.BigDecimal v){ return v.setScale(2, java.math.RoundingMode.HALF_EVEN); }\n"
                : "";
        Files.writeString(dir.resolve("src/main/java/com/example/Money.java"),
                "package com.example;\npublic final class Money {\n  public static java.math.BigDecimal normalize(java.math.BigDecimal v){ return v.setScale(4, java.math.RoundingMode.HALF_UP); }\n"
                        + persist + "}\n");
    }

    @Test
    void correlatesTransactionRelatedConcurrencyRegressionToSourceChange() throws Exception {
        Path oldDir = temp.resolve("old-tx");
        Path newDir = temp.resolve("new-tx");
        Files.createDirectories(oldDir.resolve("src/main/java/com/example"));
        Files.createDirectories(newDir.resolve("src/main/java/com/example"));
        Files.writeString(oldDir.resolve("pom.xml"), pom("3.5.16","21","spring-boot-starter-web","managed"));
        Files.writeString(newDir.resolve("pom.xml"), pom("3.5.16","21","spring-boot-starter-web","managed"));
        Files.writeString(oldDir.resolve("src/main/java/com/example/BankService.java"),
                "class BankService { void withdraw(){ jdbc.query(\"SELECT balance FROM accounts WHERE id=? FOR UPDATE\"); } }\n");
        Files.writeString(newDir.resolve("src/main/java/com/example/BankService.java"),
                "class BankService { void withdraw(){ jdbc.query(\"SELECT balance FROM accounts WHERE id=?\"); } }\n");

        RunReport report = baseReport();
        report.setDifferences(List.of(new Difference("sc/CONCURRENT_DISTRIBUTION", "sc", "withdraw",
                "CONCURRENT_DISTRIBUTION", "$", "Concurrent response status distribution differs",
                "200x10 (total=10)", "200x8, 400x2 (total=10)", "MAJOR")));
        report.setScenarios(List.of(scenarioWithStep("sc", "withdraw", "/accounts/1/withdraw")));

        ImpactEvidencePack pack = analyze(oldDir, newDir, report, new RunnerConfig());
        assertThat(pack.getCorrelations()).anySatisfy(c -> {
            assertThat(c.getRegression().category()).isEqualTo("CONCURRENT_DISTRIBUTION");
            assertThat(c.getChanges()).isNotEmpty();
            assertThat(c.getClassification()).isIn(RegressionCorrelation.POSSIBLE_CORRELATION, RegressionCorrelation.STRONG_CORRELATION, RegressionCorrelation.DIRECT_EVIDENCE);
            assertThat(c.getSupportingEvidence().toString().toLowerCase()).contains("concurrency");
        });
    }

    private static String pom(String boot, String java, String depArtifact, String depVersion) {
        return """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <parent><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-parent</artifactId><version>%s</version></parent>
                  <groupId>com.example</groupId><artifactId>demo</artifactId><version>0.1.0</version>
                  <properties><java.version>%s</java.version></properties>
                  <dependencies><dependency><groupId>org.postgresql</groupId><artifactId>%s</artifactId><version>%s</version></dependency></dependencies>
                </project>
                """.formatted(boot, java, depArtifact, depVersion);
    }
}
