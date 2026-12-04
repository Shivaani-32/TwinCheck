package com.twincheck.dbstate;

import com.twincheck.compare.IgnoredEvidence;
import com.twincheck.config.RunnerConfig;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DbComparatorTest {
    private final DbComparator comparator = new DbComparator();

    private DatabaseRules rules(String... idMappings) {
        RunnerConfig config = new RunnerConfig();
        config.setIdMappings(List.of(idMappings));
        config.setTimestampColumns(List.of("created_at"));
        config.setTimestampStrategy("IGNORE");
        return new DatabaseRules(config);
    }

    private TableSnapshot account(String balance) {
        return account("1", balance, "2024-01-15T09:30:00");
    }

    private TableSnapshot account(String balance, String createdAt) {
        return account("1", balance, createdAt);
    }

    private TableSnapshot account(String id, String balance, String createdAt) {
        Map<String, TableSnapshot.ColumnMeta> columns = new LinkedHashMap<>();
        columns.put("id", new TableSnapshot.ColumnMeta("id", "bigint"));
        columns.put("balance", new TableSnapshot.ColumnMeta("balance", "numeric(19,4)"));
        columns.put("created_at", new TableSnapshot.ColumnMeta("created_at", "timestamp"));
        Map<String, TableSnapshot.ColumnValue> values = new LinkedHashMap<>();
        values.put("id", new TableSnapshot.ColumnValue("bigint", id, false));
        values.put("balance", new TableSnapshot.ColumnValue("numeric(19,4)", balance, false));
        values.put("created_at", new TableSnapshot.ColumnValue("timestamp", createdAt, false));
        return new TableSnapshot("accounts", List.of("id"), columns,
                List.of(new TableSnapshot.RowSnapshot(id, values)), List.of());
    }

    private DbComparator.DbComparison compare(TableSnapshot oldTable, TableSnapshot newTable,
                                              DatabaseRules rules) {
        return comparator.compare("s", List.of(oldTable), List.of(newTable), rules);
    }

    @Test
    void identicalRowsProduceNoDifferences() {
        assertThat(compare(account("10.0050"), account("10.0050"), rules()).differences()).isEmpty();
    }

    @Test
    void detectsNumericValueAndScaleChangesWithExactLocation() {
        DbComparator.DbComparison value = compare(account("10.0050"), account("10.0000"), rules());
        assertThat(value.differences()).singleElement().satisfies(d -> {
            assertThat(d.category()).isEqualTo("DB_NUMERIC_VALUE");
            assertThat(d.table()).isEqualTo("accounts");
            assertThat(d.primaryKey()).isEqualTo("1");
            assertThat(d.column()).isEqualTo("balance");
            assertThat(d.oldValue()).isEqualTo("10.0050");
            assertThat(d.newValue()).isEqualTo("10.0000");
        });
        assertThat(compare(account("10.0"), account("10.00"), rules()).differences())
                .anySatisfy(d -> {
                    assertThat(d.category()).isEqualTo("DB_NUMERIC_SCALE");
                    assertThat(d.detail()).contains("scale");
                });
    }

    @Test
    void detectsInsertedAndDeletedRows() {
        assertThat(compare(account("1", "10.0000", "t"),
                account("2", "10.0000", "t"), rules()).differences())
                .anySatisfy(d -> assertThat(d.category()).isEqualTo("ROW_DELETED"));
        assertThat(compare(account("1", "10.0000", "t"),
                account("2", "10.0000", "t"), rules()).differences())
                .anySatisfy(d -> assertThat(d.category()).isEqualTo("ROW_INSERTED"));
    }

    @Test
    void detectsNullabilityAndColumnTypeDifferences() {
        TableSnapshot oldTable = account("10.0000", "t");
        Map<String, TableSnapshot.ColumnMeta> newColumns = new LinkedHashMap<>(oldTable.columns());
        newColumns.put("balance", new TableSnapshot.ColumnMeta("balance", "varchar"));
        var newRows = List.of(new TableSnapshot.RowSnapshot("1",
                Map.of("id", new TableSnapshot.ColumnValue("bigint", "1", false),
                        "balance", new TableSnapshot.ColumnValue("varchar", "10.0000", false),
                        "created_at", new TableSnapshot.ColumnValue("timestamp", "t", false))));
        assertThat(comparator.compare("s", List.of(oldTable),
                List.of(new TableSnapshot("accounts", List.of("id"), newColumns, newRows, List.of())), rules())
                .differences()).anySatisfy(d -> assertThat(d.category()).isEqualTo("COLUMN_TYPE"));

        var nullRows = List.of(new TableSnapshot.RowSnapshot("1",
                Map.of("id", new TableSnapshot.ColumnValue("bigint", "1", false),
                        "balance", new TableSnapshot.ColumnValue("numeric(19,4)", null, true),
                        "created_at", new TableSnapshot.ColumnValue("timestamp", "t", false))));
        assertThat(comparator.compare("s", List.of(oldTable),
                List.of(new TableSnapshot("accounts", List.of("id"), oldTable.columns(), nullRows, List.of())), rules())
                .differences()).anySatisfy(d -> assertThat(d.category()).isEqualTo("NULLABILITY"));
    }

    @Test
    void timestampNormalizationIsExplicitAndPreservesEvidence() {
        DbComparator.DbComparison result = compare(account("10.0000", "t-old"),
                account("10.0000", "t-new"), rules());
        assertThat(result.differences()).isEmpty();
        assertThat(result.ignored()).singleElement().satisfies((IgnoredEvidence evidence) -> {
            assertThat(evidence.rule()).isEqualTo("created_at");
            assertThat(evidence.path()).isEqualTo("accounts.1.created_at");
            assertThat(evidence.oldValue()).isEqualTo("t-old");
            assertThat(evidence.newValue()).isEqualTo("t-new");
        });
        assertThat(rules().describe()).anySatisfy(rule -> assertThat(rule).contains("IGNORE"));
    }

    @Test
    void compositePrimaryKeysUseEveryComponentAndEscapeSpecialCharacters() {
        TableSnapshot oldTable = composite("a|b", "x");
        assertThat(comparator.compare("s", List.of(oldTable),
                List.of(composite("a|b", "x")), rules()).differences()).isEmpty();
        var changed = comparator.compare("s", List.of(oldTable),
                List.of(composite("a|b", "y")), rules());
        assertThat(changed.differences()).anySatisfy(d ->
                assertThat(d.category()).isEqualTo("ROW_DELETED"));
        assertThat(changed.differences()).anySatisfy(d ->
                assertThat(d.category()).isEqualTo("ROW_INSERTED"));
        assertThat(PrimaryKey.split(oldTable.rows().get(0).primaryKey()))
                .containsExactly("a|b", "x");
    }

    @Test
    void globalIdMappingDoesNotHideForeignKeyDifferencesButScopedMappingDoes() {
        TableSnapshot oldTable = transaction("1", "3");
        TableSnapshot newTable = transaction("1", "4");
        assertThat(comparator.compare("s", List.of(oldTable), List.of(newTable), rules("3=4"))
                .differences()).anySatisfy(d -> {
                    assertThat(d.category()).isEqualTo("FK_GLOBAL_MAPPING_BLOCKED");
                    assertThat(d.column()).isEqualTo("account_id");
                });
        var scoped = comparator.compare("s", List.of(oldTable), List.of(newTable),
                rules("transactions.account_id:3=4"));
        assertThat(scoped.differences()).isEmpty();
        assertThat(scoped.ignored()).anySatisfy(evidence ->
                assertThat(evidence.path()).isEqualTo("transactions.1.account_id"));
    }

    private TableSnapshot transaction(String id, String accountId) {
        Map<String, TableSnapshot.ColumnMeta> columns = new LinkedHashMap<>();
        columns.put("id", new TableSnapshot.ColumnMeta("id", "bigint"));
        columns.put("account_id", new TableSnapshot.ColumnMeta("account_id", "bigint"));
        TableSnapshot.RowSnapshot row = new TableSnapshot.RowSnapshot(id, Map.of(
                "id", new TableSnapshot.ColumnValue("bigint", id, false),
                "account_id", new TableSnapshot.ColumnValue("bigint", accountId, false)));
        return new TableSnapshot("transactions", List.of("id"), columns, List.of(row),
                List.of(new TableSnapshot.ForeignKey("transactions", "account_id", "accounts", "id")));
    }

    private TableSnapshot composite(String owner, String tag) {
        Map<String, TableSnapshot.ColumnMeta> columns = new LinkedHashMap<>();
        columns.put("owner", new TableSnapshot.ColumnMeta("owner", "varchar"));
        columns.put("tag", new TableSnapshot.ColumnMeta("tag", "varchar"));
        TableSnapshot.RowSnapshot row = new TableSnapshot.RowSnapshot(
                PrimaryKey.of(List.of(owner, tag)), Map.of(
                        "owner", new TableSnapshot.ColumnValue("varchar", owner, false),
                        "tag", new TableSnapshot.ColumnValue("varchar", tag, false)));
        return new TableSnapshot("composite", List.of("owner", "tag"), columns, List.of(row), List.of());
    }

    @Test
    void configuredIdMappingSuppressesDifferenceAndRecordsEvidence() {
        DbComparator.DbComparison unmapped = compare(account("1", "10.0000", "t"),
                account("2", "10.0000", "t"), rules());
        assertThat(unmapped.differences()).anySatisfy(d ->
                assertThat(d.category()).isEqualTo("ROW_INSERTED"));

        DbComparator.DbComparison mapped = compare(account("1", "10.0000", "t"),
                account("2", "10.0000", "t"), rules("accounts.id:1=2"));
        assertThat(mapped.differences()).isEmpty();
        assertThat(mapped.ignored()).anySatisfy(evidence -> {
            assertThat(evidence.path()).isEqualTo("accounts.1.id");
            assertThat(evidence.oldValue()).isEqualTo("1");
            assertThat(evidence.newValue()).isEqualTo("2");
        });
    }

    @Test
    void globalIdMappingOnForeignKeyPrimaryKeyComponentIsNotHidden() {
        TableSnapshot oldTable = transactionTag("3", "audit");
        TableSnapshot newTable = transactionTag("4", "audit");
        DbComparator.DbComparison result = comparator.compare("s", List.of(oldTable),
                List.of(newTable), rules("3=4"));
        assertThat(result.differences()).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("FK_GLOBAL_MAPPING_BLOCKED");
            assertThat(d.table()).isEqualTo("transaction_tags");
            assertThat(d.column()).isEqualTo("transaction_id");
        });
    }

    private TableSnapshot transactionTag(String transactionId, String tag) {
        Map<String, TableSnapshot.ColumnMeta> columns = new LinkedHashMap<>();
        columns.put("transaction_id", new TableSnapshot.ColumnMeta("transaction_id", "bigint"));
        columns.put("tag", new TableSnapshot.ColumnMeta("tag", "varchar"));
        TableSnapshot.RowSnapshot row = new TableSnapshot.RowSnapshot(
                PrimaryKey.of(List.of(transactionId, tag)), Map.of(
                        "transaction_id", new TableSnapshot.ColumnValue("bigint", transactionId, false),
                        "tag", new TableSnapshot.ColumnValue("varchar", tag, false)));
        return new TableSnapshot("transaction_tags", List.of("transaction_id", "tag"), columns,
                List.of(row), List.of(new TableSnapshot.ForeignKey(
                        "transaction_tags", "transaction_id", "transactions", "id")));
    }
}
