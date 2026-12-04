package com.twincheck.migration;

import com.twincheck.db.PostgresFixture;
import com.twincheck.db.PostgresFixtureIntegrationTest;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SqlMigrationExecutorIntegrationTest {
    @Test
    void executesOrderedScriptsAndRecordsHistory() throws Exception {
        Path dir = Files.createTempDirectory("tc-mig");
        Files.writeString(dir.resolve("001_add.sql"), "ALTER TABLE payments ADD COLUMN channel VARCHAR(32);");
        Files.writeString(dir.resolve("002_backfill.sql"), "UPDATE payments SET channel='legacy' WHERE channel IS NULL;");

        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start("postgres:16", PostgresFixtureIntegrationTest.scripts());
            SqlMigrationExecutor exec = new SqlMigrationExecutor();
            MigrationExecutionResult r = exec.execute(new MigrationExecutor.MigrationRequest(
                    fixture.jdbcUrl(PostgresFixture.NEW), "bank", "bank", List.of(dir), fixture.jdbcUrl(PostgresFixture.OLD)));
            assertThat(r.isSuccess()).isTrue();
            assertThat(r.getScripts()).hasSize(2);
            assertThat(r.getScripts().get(0).order()).isEqualTo(1);
            assertThat(r.getScripts().get(1).script()).contains("002_backfill.sql");

            try (Connection c = DriverManager.getConnection(fixture.jdbcUrl(PostgresFixture.NEW), "bank", "bank");
                 Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT column_name FROM information_schema.columns WHERE table_name='payments' AND column_name='channel'")) {
                assertThat(rs.next()).isTrue();
            }
            // old reference DB untouched
            try (Connection c = DriverManager.getConnection(fixture.jdbcUrl(PostgresFixture.OLD), "bank", "bank");
                 Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT column_name FROM information_schema.columns WHERE table_name='payments' AND column_name='channel'")) {
                assertThat(rs.next()).isFalse();
            }
        }
    }

    @Test
    void failsSafelyAndRefusesForbiddenTarget() throws Exception {
        Path dir = Files.createTempDirectory("tc-mig-fail");
        Files.writeString(dir.resolve("001_bad.sql"), "ALTER TABLE does_not_exist ADD COLUMN x INT;");

        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start("postgres:16", PostgresFixtureIntegrationTest.scripts());
            SqlMigrationExecutor exec = new SqlMigrationExecutor();
            MigrationExecutionResult r = exec.execute(new MigrationExecutor.MigrationRequest(
                    fixture.jdbcUrl(PostgresFixture.NEW), "bank", "bank", List.of(dir), fixture.jdbcUrl(PostgresFixture.OLD)));
            assertThat(r.isSuccess()).isFalse();
            assertThat(r.getError()).contains("001_bad.sql");

            MigrationExecutionResult forbidden = exec.execute(new MigrationExecutor.MigrationRequest(
                    fixture.jdbcUrl(PostgresFixture.OLD), "bank", "bank", List.of(dir), fixture.jdbcUrl(PostgresFixture.OLD)));
            assertThat(forbidden.isSuccess()).isFalse();
            assertThat(forbidden.getError()).contains("protected old reference database");
        }
    }
}
