package com.twincheck.dbstate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Typed snapshot of one table, with one row per primary key. */
public record TableSnapshot(String table, List<String> primaryKeyColumns,
                            Map<String, ColumnMeta> columns, List<RowSnapshot> rows,
                            List<ForeignKey> foreignKeys) {
    public record ColumnMeta(String name, String typeName) {
    }

    public record ForeignKey(String table, String column, String referencedTable, String referencedColumn) {
    }

    public record ColumnValue(String typeName, String text, boolean isNull) {
    }

    public record RowSnapshot(String primaryKey, Map<String, ColumnValue> values) {
    }

    public TableSnapshot {
        columns = new LinkedHashMap<>(columns);
        rows = List.copyOf(rows);
        primaryKeyColumns = List.copyOf(primaryKeyColumns);
        foreignKeys = List.copyOf(foreignKeys);
    }

    public Map<String, RowSnapshot> rowsByKey() {
        Map<String, RowSnapshot> byKey = new LinkedHashMap<>();
        rows.forEach(row -> byKey.put(row.primaryKey(), row));
        return byKey;
    }

    public static Map<String, TableSnapshot> byName(List<TableSnapshot> snapshots) {
        Map<String, TableSnapshot> result = new LinkedHashMap<>();
        snapshots.forEach(snapshot -> result.put(snapshot.table(), snapshot));
        return result;
    }
}
