package com.twincheck.preservation;

import com.twincheck.config.PreservationContract;
import com.twincheck.db.PostgresFixture;
import com.twincheck.db.PostgresFixtureIntegrationTest;
import com.twincheck.migration.MigrationExecutor;
import com.twincheck.migration.SqlMigrationExecutor;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PreservationEvaluatorIntegrationTest {
    @Test
    void detectsMissingRowsChangedValuesAndSupportsMapping() throws Exception {
        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start("postgres:16", List.of(
                    PostgresFixtureIntegrationTest.root().resolve("demo/migration-aware/schema.sql").toString(),
                    PostgresFixtureIntegrationTest.root().resolve("demo/migration-aware/data.sql").toString()));

            PreservationContract accounts = contract("accounts", "id", List.of("id", "balance"), Map.of(), List.of());
            PreservationContract payments = contract("payments", "id", List.of("id", "amount", "reference"), Map.of(), List.of());
            PreservationContract tags = contract("transaction_tags", "transaction_id,tag", List.of("transaction_id", "tag", "note"), Map.of("note", "annotation"), List.of());

            PreservationEvaluator eval = new PreservationEvaluator();
            String newJdbc = fixture.jdbcUrl(PostgresFixture.NEW);
            var preAccounts = eval.capture(newJdbc, "bank", "bank", accounts);
            var prePayments = eval.capture(newJdbc, "bank", "bank", payments);
            var preTags = eval.capture(newJdbc, "bank", "bank", tags);

            // Apply unsafe migration on NEW only
            new SqlMigrationExecutor().execute(new MigrationExecutor.MigrationRequest(
                    newJdbc, "bank", "bank",
                    List.of(PostgresFixtureIntegrationTest.root().resolve("demo/migration-aware/unsafe")),
                    fixture.jdbcUrl(PostgresFixture.OLD)));

            var accountsResult = eval.evaluate(accounts, preAccounts, newJdbc, "bank", "bank");
            assertThat(accountsResult.isPassed()).isFalse();
            assertThat(accountsResult.getFindings()).anySatisfy(f -> {
                assertThat(f.field()).isEqualTo("balance");
                assertThat(f.classification()).isIn("POTENTIALLY_DESTRUCTIVE", "COMPATIBILITY_IMPACTING");
            });

            var paymentsResult = eval.evaluate(payments, prePayments, newJdbc, "bank", "bank");
            assertThat(paymentsResult.isPassed()).isFalse();
            assertThat(paymentsResult.getFindings()).anySatisfy(f -> {
                assertThat(f.category()).isIn("RECORD_MISSING", "ROW_COUNT_REDUCED");
            });

            var tagsResult = eval.evaluate(tags, preTags, newJdbc, "bank", "bank");
            assertThat(tagsResult.isPassed()).isTrue(); // rename mapped
        }
    }

    private PreservationContract contract(String table, String pk, List<String> preserve,
                                          Map<String, String> mappings, List<String> exclude) {
        PreservationContract c = new PreservationContract();
        c.setTable(table);
        c.setPrimaryKey(pk);
        c.setPreserve(preserve);
        c.setMappings(mappings);
        c.setExclude(exclude);
        return c;
    }
}
