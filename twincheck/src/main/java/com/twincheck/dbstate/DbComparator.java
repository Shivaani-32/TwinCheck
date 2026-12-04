package com.twincheck.dbstate;

import com.twincheck.compare.IgnoredEvidence;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Matches rows by primary key and compares every column with explicit normalization. */
@Component
public final class DbComparator {

    public DbComparison compare(String scenario, List<TableSnapshot> oldTables,
                                List<TableSnapshot> newTables, DatabaseRules rules) {
        Map<String, TableSnapshot> old = TableSnapshot.byName(oldTables);
        Map<String, TableSnapshot> newer = TableSnapshot.byName(newTables);
        List<DbDifference> differences = new ArrayList<>();
        List<IgnoredEvidence> ignored = new ArrayList<>();

        Set<String> tableNames = new TreeSet<>();
        tableNames.addAll(old.keySet());
        tableNames.addAll(newer.keySet());
        for (String table : tableNames) {
            if (!old.containsKey(table) || !newer.containsKey(table)) {
                add(differences, scenario, table, "-", "-", "TABLE_MISSING",
                        "Table present in only one version",
                        old.containsKey(table) ? "present" : "absent",
                        newer.containsKey(table) ? "present" : "absent");
                continue;
            }
            compareTable(scenario, old.get(table), newer.get(table), rules, differences, ignored);
        }
        return new DbComparison(List.copyOf(differences), List.copyOf(ignored));
    }

    private void compareTable(String scenario, TableSnapshot oldTable, TableSnapshot newTable,
                              DatabaseRules rules, List<DbDifference> differences,
                              List<IgnoredEvidence> ignored) {
        String table = oldTable.table();
        Set<String> columns = new TreeSet<>();
        columns.addAll(oldTable.columns().keySet());
        columns.addAll(newTable.columns().keySet());
        for (String column : columns) {
            TableSnapshot.ColumnMeta oldMeta = oldTable.columns().get(column);
            TableSnapshot.ColumnMeta newMeta = newTable.columns().get(column);
            if (oldMeta == null || newMeta == null) {
                add(differences, scenario, table, "-", column, "COLUMN_MISSING",
                        "Column present in only one version",
                        oldMeta == null ? "absent" : oldMeta.typeName(),
                        newMeta == null ? "absent" : newMeta.typeName());
            } else if (!oldMeta.typeName().equals(newMeta.typeName())) {
                add(differences, scenario, table, "-", column, "COLUMN_TYPE",
                        "Database column type differs", oldMeta.typeName(), newMeta.typeName());
            }
        }

        Set<String> foreignKeyColumns = new TreeSet<>();
        oldTable.foreignKeys().forEach(fk -> foreignKeyColumns.add(fk.table() + "." + fk.column()));
        newTable.foreignKeys().forEach(fk -> foreignKeyColumns.add(fk.table() + "." + fk.column()));

        if (!oldTable.primaryKeyColumns().equals(newTable.primaryKeyColumns())) {
            add(differences, scenario, table, "-", "-", "PRIMARY_KEY_MISMATCH",
                    "Primary key columns differ between versions",
                    String.join(", ", oldTable.primaryKeyColumns()),
                    String.join(", ", newTable.primaryKeyColumns()));
        }

        Map<String, TableSnapshot.RowSnapshot> oldRows = oldTable.rowsByKey();
        Map<String, TableSnapshot.RowSnapshot> newRows = new LinkedHashMap<>();
        for (var entry : newTable.rowsByKey().entrySet()) {
            List<String> applied = new ArrayList<>();
            String canonicalKey = rules.canonicalizePrimaryKey(table, newTable.primaryKeyColumns(),
                    entry.getKey(), applied, foreignKeyColumns);
            if (!applied.isEmpty()) {
                ignored.add(new IgnoredEvidence(String.join(", ", applied),
                        table + "." + entry.getKey() + ".primaryKey",
                        "Configured generated-ID mapping on primary key",
                        canonicalKey, entry.getKey()));
            }
            detectBlockedForeignKeyMappings(scenario, table, entry.getKey(),
                    newTable.primaryKeyColumns(), foreignKeyColumns, rules, differences);
            newRows.put(canonicalKey, entry.getValue());
        }
        for (String key : oldRows.keySet()) {
            if (!newRows.containsKey(key)) {
                add(differences, scenario, table, key, "-", "ROW_DELETED",
                        "Row present only in old version", render(oldRows.get(key)), "<absent>");
            }
        }
        for (String key : newRows.keySet()) {
            if (!oldRows.containsKey(key)) {
                add(differences, scenario, table, key, "-", "ROW_INSERTED",
                        "Row present only in new version", "<absent>", render(newRows.get(key)));
            }
        }
        for (String key : oldRows.keySet()) {
            if (!newRows.containsKey(key)) {
                continue;
            }
            for (String column : columns) {
                compareColumn(scenario, table, key, column,
                        oldRows.get(key).values().get(column),
                        newRows.get(key).values().get(column), rules,
                        foreignKeyColumns.contains(table + "." + column), differences, ignored);
            }
        }
    }

    private void detectBlockedForeignKeyMappings(String scenario, String table, String primaryKey,
                                                  List<String> keyColumns, Set<String> foreignKeyColumns,
                                                  DatabaseRules rules, List<DbDifference> differences) {
        List<String> originalTokens = PrimaryKey.split(primaryKey);
        for (int i = 0; i < originalTokens.size() && i < keyColumns.size(); i++) {
            String column = keyColumns.get(i);
            String original = originalTokens.get(i);
            if (!foreignKeyColumns.contains(table + "." + column)
                    || !rules.hasGlobalMappingMatching(original)) {
                continue;
            }
            List<String> scopedApplied = new ArrayList<>();
            rules.canonicalize(table, column, original, scopedApplied, true);
            if (!scopedApplied.isEmpty()) {
                continue;
            }
            List<String> globalApplied = new ArrayList<>();
            String wouldBe = rules.canonicalize(table, column, original, globalApplied, false);
            if (!globalApplied.isEmpty()) {
                add(differences, scenario, table, primaryKey, column, "FK_GLOBAL_MAPPING_BLOCKED",
                        "Global ID mapping was not applied to a foreign-key primary-key component; reference may be broken",
                        wouldBe, original);
            }
        }
    }

    private void compareColumn(String scenario, String table, String key, String column,
                               TableSnapshot.ColumnValue oldValue, TableSnapshot.ColumnValue newValue,
                               DatabaseRules rules, boolean foreignKeyColumn,
                               List<DbDifference> differences, List<IgnoredEvidence> ignored) {
        if (oldValue == null || newValue == null) {
            return; // already reported as COLUMN_MISSING
        }
        String path = table + "." + key + "." + column;
        String oldText = oldValue.text();
        String newText = newValue.text();

        String timestampRule = rules.timestampRuleFor(table, column);
        if (timestampRule != null && !DatabaseRules.NONE.equals(rules.getTimestampStrategy())) {
            if (DatabaseRules.IGNORE.equals(rules.getTimestampStrategy())) {
                if (!java.util.Objects.equals(oldText, newText)) {
                    ignored.add(new IgnoredEvidence(timestampRule, path,
                            "Timestamp strategy IGNORE", oldText, newText));
                }
                return;
            }
            String oldTruncated = truncate(oldText);
            String newTruncated = truncate(newText);
            if (!java.util.Objects.equals(oldText, newText)) {
                ignored.add(new IgnoredEvidence(timestampRule, path,
                        "Timestamp strategy TRUNCATE_TO_SECONDS", oldText, newText));
            }
            oldText = oldTruncated;
            newText = newTruncated;
        }

        String ignoredRule = rules.ignoredColumnRuleFor(table, column);
        if (ignoredRule != null) {
            if (!java.util.Objects.equals(oldText, newText)) {
                ignored.add(new IgnoredEvidence(ignoredRule, path,
                        "Explicitly ignored database column", oldText, newText));
            }
            return;
        }

        List<String> appliedRules = new ArrayList<>();
        String canonicalNew = rules.canonicalize(table, column, newText, appliedRules, foreignKeyColumn);
        if (foreignKeyColumn && appliedRules.isEmpty() && rules.hasGlobalMappingMatching(newText)) {
            add(differences, scenario, table, key, column, "FK_GLOBAL_MAPPING_BLOCKED",
                    "Global ID mapping was not applied to a foreign-key column; reference may be broken",
                    oldText, newText);
            return;
        }
        if (!appliedRules.isEmpty()) {
            ignored.add(new IgnoredEvidence(String.join(", ", appliedRules), path,
                    "Configured generated-ID mapping", oldText, newText));
        }
        String canonicalOld = oldText;

        if (oldValue.isNull() || newValue.isNull()) {
            if (oldValue.isNull() != newValue.isNull()) {
                add(differences, scenario, table, key, column, "NULLABILITY",
                        "Column nullable in only one version", text(oldValue), text(newValue));
            }
            return;
        }
        if (!java.util.Objects.equals(canonicalOld, canonicalNew)) {
            if (looksNumeric(oldValue.typeName()) && looksNumeric(newValue.typeName())) {
                try {
                    BigDecimal left = new BigDecimal(canonicalOld);
                    BigDecimal right = new BigDecimal(canonicalNew);
                    if (left.compareTo(right) != 0) {
                        add(differences, scenario, table, key, column, "DB_NUMERIC_VALUE",
                                "Persisted numeric value differs", canonicalOld, canonicalNew);
                    } else if (left.scale() != right.scale()) {
                        add(differences, scenario, table, key, column, "DB_NUMERIC_SCALE",
                                "Persisted numeric scale differs (" + left.scale() + " vs " + right.scale() + ")",
                                canonicalOld, canonicalNew);
                    }
                    return;
                } catch (NumberFormatException ignoredFormat) {
                    // fall through to textual comparison
                }
            }
            add(differences, scenario, table, key, column, "DB_VALUE",
                    "Persisted column value differs", canonicalOld, canonicalNew);
        }
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() >= 19 ? value.substring(0, 19) : value;
    }

    private boolean looksNumeric(String typeName) {
        String name = typeName.toLowerCase();
        return name.contains("numeric") || name.contains("decimal") || name.contains("int")
                || name.contains("float") || name.contains("double") || name.contains("real");
    }

    private String text(TableSnapshot.ColumnValue value) {
        return value.isNull() ? "<null>" : value.text();
    }

    private String render(TableSnapshot.RowSnapshot row) {
        StringBuilder builder = new StringBuilder("{");
        row.values().forEach((key, value) -> builder.append(key).append("=").append(text(value)).append(", "));
        return builder.append("}").toString();
    }

    private void add(List<DbDifference> differences, String scenario, String table, String key,
                     String column, String category, String detail, String oldValue, String newValue) {
        String id = scenario + "/" + table + "/" + key + "/" + column + "/" + category;
        differences.add(new DbDifference(id, scenario, table, key, column, category, detail,
                oldValue, newValue, "MAJOR"));
    }

    public record DbComparison(List<DbDifference> differences, List<IgnoredEvidence> ignored) {
    }
}
