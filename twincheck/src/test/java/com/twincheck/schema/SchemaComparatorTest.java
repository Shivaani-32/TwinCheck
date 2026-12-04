package com.twincheck.schema;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaComparatorTest {
    private final SchemaComparator comparator = new SchemaComparator();

    @Test
    void detectsDroppedColumnTypeChangeNullabilityAndIndexRemoval() {
        SchemaSnapshot pre = snapshot(table("accounts",
                List.of(col("id", "int8", 64, 0, false), col("balance", "numeric", 19, 4, false), col("legacy", "text", null, null, true)),
                List.of("id"), List.of(), List.of(idx("accounts_pkey", List.of("id"), true, true), idx("accounts_owner_idx", List.of("owner"), false, false))));
        SchemaSnapshot post = snapshot(table("accounts",
                List.of(col("id", "int8", 64, 0, false), col("balance", "numeric", 19, 2, false)),
                List.of("id"), List.of(), List.of(idx("accounts_pkey", List.of("id"), true, true))));

        SchemaComparisonResult r = comparator.compare(pre, post);
        assertThat(r.getDifferences()).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("COLUMN_DROPPED");
            assertThat(d.object()).isEqualTo("accounts.legacy");
            assertThat(d.classification()).isEqualTo("POTENTIALLY_DESTRUCTIVE");
        });
        assertThat(r.getDifferences()).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("PRECISION_REDUCED");
            assertThat(d.object()).isEqualTo("accounts.balance");
        });
        assertThat(r.getDifferences()).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("INDEX_REMOVED");
            assertThat(d.object()).contains("accounts_owner_idx");
        });
    }

    @Test
    void detectsNullableToNotNullAndPkFkChanges() {
        SchemaSnapshot pre = snapshot(table("payments",
                List.of(col("id", "int8", 64, 0, false), col("reference", "varchar", null, null, true)),
                List.of("id"),
                List.of(fk("payments_account_fk", "account_id", "accounts", "id")),
                List.of()));
        SchemaSnapshot post = snapshot(table("payments",
                List.of(col("id", "int8", 64, 0, false), col("reference", "varchar", null, null, false)),
                List.of("id"), List.of(), List.of()));

        SchemaComparisonResult r = comparator.compare(pre, post);
        assertThat(r.getDifferences()).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("NULLABILITY_TIGHTENED");
            assertThat(d.classification()).isEqualTo("COMPATIBILITY_IMPACTING");
        });
        assertThat(r.getDifferences()).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("FOREIGN_KEY_REMOVED");
        });
    }

    @Test
    void renameMappingIsClassifiedAsInformational() {
        SchemaSnapshot pre = snapshot(table("transaction_tags",
                List.of(col("transaction_id", "int8", 64, 0, false), col("tag", "varchar", null, null, false), col("note", "varchar", null, null, true)),
                List.of("transaction_id", "tag"), List.of(), List.of()));
        SchemaSnapshot post = snapshot(table("transaction_tags",
                List.of(col("transaction_id", "int8", 64, 0, false), col("tag", "varchar", null, null, false), col("annotation", "varchar", null, null, true)),
                List.of("transaction_id", "tag"), List.of(), List.of()));

        SchemaComparisonResult r = comparator.compare(pre, post, Map.of("transaction_tags", Map.of("note", "annotation")));
        assertThat(r.getDifferences()).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("COLUMN_RENAMED");
            assertThat(d.classification()).isEqualTo("INFORMATIONAL");
        });
        assertThat(r.getDifferences()).noneMatch(d -> "COLUMN_DROPPED".equals(d.category()) && d.object().contains("note"));
    }

    private SchemaSnapshot snapshot(SchemaSnapshot.TableSchema... tables) {
        SchemaSnapshot s = new SchemaSnapshot();
        s.setTables(List.of(tables));
        return s;
    }
    private SchemaSnapshot.TableSchema table(String name, List<SchemaSnapshot.ColumnSchema> cols, List<String> pk,
                                             List<SchemaSnapshot.ForeignKeySchema> fks, List<SchemaSnapshot.IndexSchema> idxs) {
        SchemaSnapshot.TableSchema t = new SchemaSnapshot.TableSchema();
        t.setName(name); t.setColumns(cols); t.setPrimaryKey(pk); t.setForeignKeys(fks); t.setIndexes(idxs);
        return t;
    }
    private SchemaSnapshot.ColumnSchema col(String name, String type, Integer precision, Integer scale, boolean nullable) {
        SchemaSnapshot.ColumnSchema c = new SchemaSnapshot.ColumnSchema();
        c.setName(name); c.setTypeName(type); c.setDataType(type);
        c.setNumericPrecision(precision); c.setNumericScale(scale); c.setNullable(nullable);
        return c;
    }
    private SchemaSnapshot.ForeignKeySchema fk(String name, String col, String refTable, String refCol) {
        SchemaSnapshot.ForeignKeySchema f = new SchemaSnapshot.ForeignKeySchema();
        f.setName(name); f.setColumn(col); f.setReferencedTable(refTable); f.setReferencedColumn(refCol); return f;
    }
    private SchemaSnapshot.IndexSchema idx(String name, List<String> cols, boolean unique, boolean primary) {
        SchemaSnapshot.IndexSchema i = new SchemaSnapshot.IndexSchema();
        i.setName(name); i.setColumns(cols); i.setUnique(unique); i.setPrimary(primary); return i;
    }
}
