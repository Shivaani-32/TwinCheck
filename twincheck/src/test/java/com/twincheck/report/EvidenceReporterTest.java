package com.twincheck.report;

import com.twincheck.compare.Difference;
import com.twincheck.compare.IgnoredEvidence;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EvidenceReporterTest {

    @Test
    void writesJsonAndHtmlContainingEvidenceAndNormalizationRules() throws Exception {
        RunReport report = new RunReport();
        report.setRunId("run-test");
        report.setStartedAt("2026-01-01T00:00:00");
        report.setFinishedAt("2026-01-01T00:00:10");
        report.setOldVersion(new RunReport.VersionInfo("old", "/demo/bank-v1", "/java17", "/bank-v1.jar", "/build-old.log"));
        report.setNewVersion(new RunReport.VersionInfo("new", "/demo/bank-v2", "/java21", "/bank-v2.jar", "/build-new.log"));
        report.setPostgresImage("postgres:16");
        report.setDatabaseScripts(List.of("demo/shared/schema.sql", "demo/shared/data.sql"));
        report.setNormalizationRules(List.of("Ignored HTTP headers: [Date]", "Date normalization: NONE"));
        report.setDifferences(List.of(new Difference("id-1", "date", "step", "DATE_SERIALIZATION",
                "$.createdAt", "Date text/format differs", "2024-01-15 09:30:00",
                "2024-01-15T09:30:00", "MAJOR")));
        report.setDatabaseNormalizationRules(List.of("Timestamp strategy: IGNORE"));
        report.setDatabaseResults(List.of(new com.twincheck.dbstate.ScenarioDatabaseResult(
                "date", List.of(), List.of(), List.of(),
                List.of(new IgnoredEvidence("created_at", "accounts.1.created_at",
                        "Timestamp strategy IGNORE", "2024-01-15 09:30:00", "2024-01-15T09:30:00")))));
        report.setSummary(new RunReport.Summary(1, 2, 1, true));
        report.setLimitations(List.of("Phase 1 compares HTTP responses only"));

        Path dir = Files.createTempDirectory("twincheck-report");
        new EvidenceReporter().write(dir, report);

        String json = Files.readString(dir.resolve("report.json"));
        String html = Files.readString(dir.resolve("report.html"));
        assertThat(json).contains("DATE_SERIALIZATION", "2024-01-15T09:30:00");
        assertThat(html).contains("DATE_SERIALIZATION", "2024-01-15 09:30:00",
                "2024-01-15T09:30:00", "Date normalization: NONE", "postgres:16",
                "Timestamp strategy: IGNORE", "accounts.1.created_at",
                "Suppressed / ignored database differences");
        assertThat(html).doesNotContain("<script");
    }

    @Test
    void sqlEvidenceShowsUnavailableWhenQueryInstrumentationMissing() throws Exception {
        RunReport report = new RunReport();
        report.setRunId("run-sql");
        report.setStartedAt("2026-01-01T00:00:00");
        report.setFinishedAt("2026-01-01T00:00:10");
        report.setOldVersion(new RunReport.VersionInfo("old", "/d", "/j", "/j.jar", "/b"));
        report.setNewVersion(new RunReport.VersionInfo("new", "/d", "/j", "/j.jar", "/b"));
        report.setPostgresImage("postgres:16");
        report.setDatabaseScripts(List.of("s.sql"));
        report.setNormalizationRules(List.of());
        report.setDatabaseNormalizationRules(List.of());
        report.setSummary(new RunReport.Summary(0, 0, 0, false));
        report.setLimitations(List.of());

        SqlEvidence ev = new SqlEvidence();
        ev.setScenario("s1");
        ev.setVersion("old");
        ev.setAvailable(true);
        ev.setSource("pg_stat_database");
        ev.setQueryInstrumentationAvailable(false);
        ev.setQueryCountDelta(0);
        ev.setCommitDelta(1);
        ev.setRollbackDelta(0);
        ev.setLimitations("pg_stat_statements unavailable");
        report.setSqlEvidence(List.of(ev));

        Path dir = Files.createTempDirectory("twincheck-report-sql");
        new EvidenceReporter().write(dir, report);
        String html = Files.readString(dir.resolve("report.html"));
        String json = Files.readString(dir.resolve("report.json"));
        assertThat(html).contains("queries=unavailable");
        assertThat(json).contains("queryInstrumentationAvailable");
    }

    @Test
    void migrationAwareReportShowsOverallUpgradeVerdict() throws Exception {
        RunReport report = new RunReport();
        report.setRunId("run-ma");
        report.setStartedAt("2026-01-01T00:00:00");
        report.setFinishedAt("2026-01-01T00:00:10");
        report.setMigrationAware(true);
        report.setOldVersion(new RunReport.VersionInfo("old", "/d", "/j", "/j.jar", "/b"));
        report.setNewVersion(new RunReport.VersionInfo("new", "/d", "/j", "/j.jar", "/b"));
        report.setPostgresImage("postgres:16");
        report.setDatabaseScripts(List.of("s.sql"));
        report.setNormalizationRules(List.of());
        report.setDatabaseNormalizationRules(List.of());
        report.setSummary(new RunReport.Summary(1, 1, 0, false));
        report.setLimitations(List.of());
        FinalAssessment fa = new FinalAssessment();
        fa.setMigrationExecution("PASS");
        fa.setSchemaCompatibility("PASS");
        fa.setDataPreservation("PASS");
        fa.setApplicationBehaviour("PASS");
        fa.setBusinessCorrectness("PASS");
        fa.setOverallUpgradeVerdict("SAFE");
        fa.setSummary("all good");
        report.setFinalAssessment(fa);

        Path dir = Files.createTempDirectory("twincheck-report-ma");
        new EvidenceReporter().write(dir, report);
        String html = Files.readString(dir.resolve("report.html"));
        assertThat(html).contains("Overall upgrade verdict");
        assertThat(html).contains("SAFE");
    }
}
