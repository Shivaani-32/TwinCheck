package com.twincheck.db;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Real Testcontainers: two isolated databases initialized from one canonical script pair. */
public class PostgresFixtureIntegrationTest {
    public static Path root() {
        return Path.of(System.getProperty("user.dir")).getParent().toAbsolutePath();
    }

    public static List<String> scripts() {
        return List.of(
                root().resolve("demo/shared/schema.sql").toString(),
                root().resolve("demo/shared/data.sql").toString());
    }

    public static Map<String, List<String>> primaryKeys() {
        return Map.of("accounts", List.of("id"), "transactions", List.of("id"),
                "payments", List.of("id"), "transaction_tags", List.of("transaction_id", "tag"));
    }

    @Test
    void startsTwoEquivalentIsolatedDatabases() throws Exception {
        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start("postgres:16", scripts());
            assertThat(fixture.jdbcUrl(PostgresFixture.OLD))
                    .isNotEqualTo(fixture.jdbcUrl(PostgresFixture.NEW));

            List<List<String>> snapshots = new ArrayList<>();
            for (String role : List.of(PostgresFixture.OLD, PostgresFixture.NEW)) {
                try (Connection connection = DriverManager.getConnection(fixture.jdbcUrl(role), "bank", "bank")) {
                    List<String> rows = new ArrayList<>();
                    try (Statement statement = connection.createStatement()) {
                        try (ResultSet rs = statement.executeQuery(
                                "SELECT id, owner, balance, created_at FROM accounts ORDER BY id")) {
                            while (rs.next()) {
                                rows.add(rs.getLong("id") + "|" + rs.getString("owner") + "|"
                                        + rs.getBigDecimal("balance") + "|" + rs.getTimestamp("created_at"));
                            }
                        }
                        try (ResultSet rs = statement.executeQuery(
                                "SELECT id, account_id, type, amount FROM transactions ORDER BY id")) {
                            while (rs.next()) {
                                rows.add(rs.getLong("id") + "|" + rs.getLong("account_id") + "|"
                                        + rs.getString("type") + "|" + rs.getBigDecimal("amount"));
                            }
                        }
                        try (ResultSet rs = statement.executeQuery(
                                "SELECT transaction_id, tag FROM transaction_tags ORDER BY transaction_id, tag")) {
                            while (rs.next()) {
                                rows.add(rs.getLong("transaction_id") + "|" + rs.getString("tag"));
                            }
                        }
                    }
                    snapshots.add(rows);
                }
            }
            assertThat(snapshots.get(0)).isEqualTo(snapshots.get(1));
            assertThat(snapshots.get(0)).contains(
                    "1|alice|90.0000|2024-01-15 09:30:00.0",
                    "2|bob|50.0000|2024-02-20 14:45:00.0",
                    "1|seed", "2|seed");
            assertThat(snapshots.get(0)).hasSize(7); // 2 accounts + 3 transactions + 2 composite-key tags
        }
    }

    @Test
    void resetRestoresTheCanonicalSnapshot() throws Exception {
        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start("postgres:16", scripts());
            try (Connection connection = DriverManager.getConnection(
                    fixture.jdbcUrl(PostgresFixture.OLD), "bank", "bank");
                 Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO accounts(owner, balance) VALUES ('temp', 1.0000)");
                assertThat(statement.executeQuery("SELECT COUNT(*) FROM accounts").next()).isTrue();
            }
            fixture.reset(PostgresFixture.OLD, scripts());
            try (Connection connection = DriverManager.getConnection(
                    fixture.jdbcUrl(PostgresFixture.OLD), "bank", "bank");
                 Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM accounts")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(2);
            }
        }
    }
}
