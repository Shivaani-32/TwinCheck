package com.twincheck;

import com.twincheck.config.RunnerConfig;
import com.twincheck.db.RedisFixture;
import com.twincheck.report.EvidenceReporter;
import com.twincheck.report.RunReport;
import com.twincheck.scenario.RecordedExchange;
import com.twincheck.scenario.StepResult;
import com.twincheck.scenario.ScenarioExecutor;
import com.twincheck.statecompat.StateCompatibilityReport;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Phase6AStateCompatibilityTest {

    @Test
    void reportRedactsCookiesAndSessionTokens() throws Exception {
        RunReport report = new RunReport();
        report.setRunId("run-redact");
        report.setStartedAt("2026-01-01T00:00:00");
        report.setFinishedAt("2026-01-01T00:00:01");
        report.setOldVersion(new RunReport.VersionInfo("old","/d","/j","/j","/b"));
        report.setNewVersion(new RunReport.VersionInfo("new","/d","/j","/j","/b"));
        report.setPostgresImage("postgres:16");
        report.setDatabaseScripts(List.of("s.sql"));
        report.setNormalizationRules(List.of());
        report.setDatabaseNormalizationRules(List.of());
        report.setScenarios(List.of(new ScenarioExecutor.ScenarioResult("s", "d", List.of(
                new StepResult("step",
                        new RecordedExchange("step", "GET", "/redis/session",
                                Map.of("Cookie", "SESSION=supersecret; JSESSIONID=abc123"),
                                "",
                                200, Map.of("Set-Cookie", List.of("SESSION=supersecret; Path=/; HttpOnly")),
                                "{\"sessionId\":\"secret-session-id\",\"user\":\"alice\"}", 1),
                        new RecordedExchange("step", "GET", "/redis/session",
                                Map.of("Cookie", "SESSION=supersecret; JSESSIONID=abc123"),
                                "",
                                200, Map.of("Set-Cookie", List.of("SESSION=supersecret; Path=/; HttpOnly")),
                                "{\"sessionId\":\"secret-session-id\",\"user\":\"alice\"}", 1),
                        List.of(), List.of())))));
        report.setDatabaseResults(List.of());
        report.setDifferences(List.of());
        report.setIgnoredDifferences(List.of());
        report.setSummary(new RunReport.Summary(1,1,0,false));
        report.setLimitations(List.of());

        StateCompatibilityReport scr = new StateCompatibilityReport();
        scr.setEnabled(true);
        scr.setProvider("redis");
        scr.setTtlToleranceSeconds(2);
        StateCompatibilityReport.Entry entry = new StateCompatibilityReport.Entry();
        entry.setScenario("redis-session-compat");
        entry.setStateType("session");
        entry.setDirection("OLD_WRITES_NEW_READS");
        entry.setWriterVersion("old");
        entry.setReaderVersion("new");
        entry.setVerdict("PASS");
        StateCompatibilityReport.StateObservation obs = new StateCompatibilityReport.StateObservation();
        obs.setKey("spring:session:sessions:secret-session-id");
        obs.setDataType("hash");
        obs.setTtlSeconds(1800L);
        obs.setSizeBytes(128L);
        obs.setValueHash("hash");
        obs.setStatus("PRESENT");
        entry.setObservations(List.of(obs));
        scr.setEntries(List.of(entry));
        report.setStateCompatibility(scr);

        Path dir = Files.createTempDirectory("twincheck-redact-report");
        new EvidenceReporter(new Redactor()).write(dir, report);
        String json = Files.readString(dir.resolve("report.json"));
        String html = Files.readString(dir.resolve("report.html"));

        assertThat(json).doesNotContain("supersecret");
        assertThat(json).doesNotContain("abc123");
        assertThat(json).doesNotContain("secret-session-id");
        assertThat(html).doesNotContain("supersecret");
        assertThat(html).doesNotContain("abc123");
        assertThat(html).doesNotContain("secret-session-id");
        assertThat(json).contains("***REDACTED***");
        assertThat(html).contains("State compatibility (Phase 6A)");
    }

    @Test
    void redisFixtureRefusesCleanupWhenSentinelMismatch() {
        // Unit-level guard: verifyTarget requires started container; we test the safety contract directly
        // by simulating mismatch through a subclassed behavior is hard here, so test via actual Redis if docker available.
        // This test uses a real Redis Testcontainers instance.
        try (RedisFixture fixture = new RedisFixture("redis:7")) {
            fixture.start();
            fixture.verifyTarget();
            fixture.reset();
            // Corrupt sentinel to simulate wrong target
            try (var jedis = fixture.jedis()) {
                jedis.set("__twincheck:redis:instance", "wrong");
            }
            assertThatThrownBy(fixture::reset)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("sentinel mismatch");
        }
    }

    @Test
    void redisFixtureRefusesCleanupWhenNotStarted() {
        RedisFixture fixture = new RedisFixture("redis:7");
        assertThatThrownBy(fixture::verifyTarget)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not started");
    }
}
