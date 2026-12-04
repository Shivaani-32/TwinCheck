package com.twincheck.dbstate;

import com.twincheck.db.PostgresFixture;
import com.twincheck.db.PostgresFixtureIntegrationTest;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Snapshots real rows from one isolated PostgreSQL container. */
class DatabaseSnapshotterIntegrationTest {

    @Test
    void snapshotsExactPersistedValuesAndPrimaryKey() throws Exception {
        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start("postgres:16", PostgresFixtureIntegrationTest.scripts());
            try (Connection connection = DriverManager.getConnection(
                    fixture.jdbcUrl(PostgresFixture.OLD), "bank", "bank");
                 Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO accounts(owner, balance) VALUES ('snapshot-test', 1.005)");
            }
            List<TableSnapshot> snapshots = new DatabaseSnapshotter().snapshot(
                    fixture.jdbcUrl(PostgresFixture.OLD),
                    List.of("accounts", "transactions", "payments"),
                    PostgresFixtureIntegrationTest.primaryKeys());

            assertThat(snapshots).extracting(TableSnapshot::table)
                    .containsExactly("accounts", "transactions", "payments");
            TableSnapshot accounts = snapshots.get(0);
            assertThat(accounts.rows()).hasSize(3);
            assertThat(accounts.columns().get("balance").typeName()).isEqualTo("numeric");
            TableSnapshot.RowSnapshot row = accounts.rows().stream()
                    .filter(r -> "snapshot-test".equals(r.values().get("owner").text())).findFirst().orElseThrow();
            assertThat(row.primaryKey()).isEqualTo("3");
            assertThat(row.values().get("balance").text()).isEqualTo("1.0050");
            assertThat(row.values().get("created_at").isNull()).isFalse();
        }
    }

    @Test
    void discoversAllBusinessTablesCompositeKeysAndForeignKeys() throws Exception {
        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start("postgres:16", PostgresFixtureIntegrationTest.scripts());
            List<TableSnapshot> snapshots = new DatabaseSnapshotter().snapshot(
                    fixture.jdbcUrl(PostgresFixture.OLD), List.of("accounts"), Map.of(), true, null);
            assertThat(snapshots).extracting(TableSnapshot::table)
                    .containsExactly("accounts", "payments", "transaction_tags", "transactions");
            TableSnapshot tags = snapshots.stream()
                    .filter(s -> s.table().equals("transaction_tags")).findFirst().orElseThrow();
            assertThat(tags.primaryKeyColumns()).containsExactly("transaction_id", "tag");
            assertThat(tags.rows()).hasSize(2);
            assertThat(tags.foreignKeys()).anySatisfy(fk -> {
                assertThat(fk.column()).isEqualTo("transaction_id");
                assertThat(fk.referencedTable()).isEqualTo("transactions");
                assertThat(fk.referencedColumn()).isEqualTo("id");
            });
        }
    }

    @Test
    void snapshotReadsRemainConsistentWhileAnotherConnectionWrites() throws Exception {
        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start("postgres:16", PostgresFixtureIntegrationTest.scripts());
            Runnable concurrentWrite = () -> {
                try (Connection connection = DriverManager.getConnection(
                        fixture.jdbcUrl(PostgresFixture.OLD), "bank", "bank");
                     Statement statement = connection.createStatement()) {
                    statement.execute("INSERT INTO accounts(owner, balance) VALUES ('late', 1.0000)");
                    statement.execute("INSERT INTO transactions(account_id, type, amount, balance_after) " +
                            "VALUES (3, 'DEPOSIT', 1.0000, 1.0000)");
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            };
            List<TableSnapshot> snapshots = new DatabaseSnapshotter().snapshot(
                    fixture.jdbcUrl(PostgresFixture.OLD),
                    List.of("accounts", "transactions"),
                    PostgresFixtureIntegrationTest.primaryKeys(), false, concurrentWrite);

            assertThat(snapshots.get(0).rows()).hasSize(2);
            assertThat(snapshots.get(1).rows()).hasSize(3); // write committed mid-snapshot is not visible
        }
    }
}
