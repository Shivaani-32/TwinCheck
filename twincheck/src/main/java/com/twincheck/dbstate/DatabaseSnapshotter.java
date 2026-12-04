package com.twincheck.dbstate;

import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Reads actual persisted rows from one isolated database in a single consistent snapshot. */
@Component
public final class DatabaseSnapshotter {
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final String USER = "bank";
    private static final String PASSWORD = "bank";

    public List<TableSnapshot> snapshot(String jdbcUrl, List<String> tables,
                                        Map<String, List<String>> primaryKeys) {
        return snapshot(jdbcUrl, tables, primaryKeys, false, null);
    }

    /**
     * @param discoverAllTables include every business table found in the public schema
     * @param afterFirstTable   test hook: runs after the first table is read, while the
     *                          repeatable-read transaction is still open
     */
    public List<TableSnapshot> snapshot(String jdbcUrl, List<String> tables,
                                        Map<String, List<String>> primaryKeys,
                                        boolean discoverAllTables, Runnable afterFirstTable) {
        List<TableSnapshot> snapshots = new ArrayList<>();
        try (Connection connection = DriverManager.getConnection(jdbcUrl, USER, PASSWORD)) {
            // One repeatable-read transaction so concurrent writes cannot make
            // different tables reflect different moments in time.
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            connection.setReadOnly(true);

            List<String> resolvedTables = discoverAllTables ? discoverTables(connection, tables) : tables;
            for (String table : resolvedTables) {
                snapshots.add(snapshotTable(connection, table, primaryKeys));
                if (snapshots.size() == 1 && afterFirstTable != null) {
                    afterFirstTable.run();
                }
            }
            connection.rollback();
            return snapshots;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to snapshot database at " + jdbcUrl, e);
        }
    }

    private List<String> discoverTables(Connection connection, List<String> configured) throws SQLException {
        Set<String> discovered = new TreeSet<>();
        try (ResultSet rs = connection.getMetaData().getTables(null, "public", "%",
                new String[]{"TABLE"})) {
            while (rs.next()) {
                String name = rs.getString("TABLE_NAME");
                if (SAFE_NAME.matcher(name).matches() && !name.startsWith("pg_") && !name.startsWith("twincheck_")) {
                    discovered.add(name);
                }
            }
        }
        // When discovering all tables, only include configured names that actually exist.
        // This avoids failing on demo-default tables in real-world schemas.
        for (String t : configured) {
            if (discovered.contains(t)) {
                discovered.add(t); // no-op, keeps explicit intent clear
            }
        }
        return List.copyOf(discovered);
    }

    private TableSnapshot snapshotTable(Connection connection, String table,
                                        Map<String, List<String>> primaryKeys) throws Exception {
        validate(table);
        List<String> keys = primaryKeys.getOrDefault(table, List.of());
        if (keys.isEmpty()) {
            keys = discoverPrimaryKeys(connection, table);
        }
        if (keys.isEmpty()) {
            keys = discoverUniqueKey(connection, table);
        }
        if (keys.isEmpty()) {
            throw new IllegalStateException("No primary key or unique key configured or discoverable for table " + table
                    + ". Add table-primary-keys for this table or exclude it from snapshot-tables.");
        }
        keys.forEach(this::validate);
        String orderBy = String.join(", ", keys);
        Map<String, TableSnapshot.ColumnMeta> columns = new LinkedHashMap<>();
        List<TableSnapshot.RowSnapshot> rows = new ArrayList<>();

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT * FROM " + table + " ORDER BY " + orderBy)) {
            ResultSetMetaData meta = rs.getMetaData();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                columns.put(meta.getColumnLabel(i),
                        new TableSnapshot.ColumnMeta(meta.getColumnLabel(i), meta.getColumnTypeName(i)));
            }
            while (rs.next()) {
                Map<String, TableSnapshot.ColumnValue> values = new LinkedHashMap<>();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    String name = meta.getColumnLabel(i);
                    String typeName = meta.getColumnTypeName(i);
                    int type = meta.getColumnType(i);
                    Object raw = rs.getObject(i);
                    TableSnapshot.ColumnValue value;
                    if (raw == null) {
                        value = new TableSnapshot.ColumnValue(typeName, null, true);
                    } else if (isNumeric(type)) {
                        value = new TableSnapshot.ColumnValue(typeName, rs.getBigDecimal(i).toString(), false);
                    } else if (type == Types.TIMESTAMP) {
                        value = new TableSnapshot.ColumnValue(typeName,
                                rs.getTimestamp(i).toLocalDateTime().toString(), false);
                    } else {
                        value = new TableSnapshot.ColumnValue(typeName, String.valueOf(raw), false);
                    }
                    values.put(name, value);
                }
                List<String> keyParts = keys.stream().map(key -> {
                    TableSnapshot.ColumnValue value = values.get(key);
                    return value == null || value.isNull() ? "<null>" : value.text();
                }).toList();
                rows.add(new TableSnapshot.RowSnapshot(PrimaryKey.of(keyParts), Map.copyOf(values)));
            }
        }
        return new TableSnapshot(table, keys, Map.copyOf(columns), rows,
                discoverForeignKeys(connection, table));
    }

    private List<String> discoverPrimaryKeys(Connection connection, String table) throws SQLException {
        Map<Integer, String> ordered = new LinkedHashMap<>();
        try (ResultSet rs = connection.getMetaData().getPrimaryKeys(null, "public", table)) {
            while (rs.next()) {
                ordered.put(rs.getInt("KEY_SEQ"), rs.getString("COLUMN_NAME"));
            }
        }
        return new TreeSet<>(ordered.keySet()).stream().map(ordered::get).toList();
    }

    /** Fallback for tables without PK (e.g. join tables with UNIQUE constraint). */
    private List<String> discoverUniqueKey(Connection connection, String table) throws SQLException {
        String sql = "SELECT i.relname, array_agg(a.attname::text ORDER BY x.n) AS cols "
                + "FROM pg_index ix "
                + "JOIN pg_class t ON t.oid = ix.indrelid "
                + "JOIN pg_class i ON i.oid = ix.indexrelid "
                + "JOIN pg_namespace n ON n.oid = t.relnamespace "
                + "JOIN unnest(ix.indkey) WITH ORDINALITY AS x(attnum, n) ON true "
                + "JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = x.attnum "
                + "WHERE n.nspname='public' AND t.relname=? AND ix.indisunique AND ix.indisvalid AND ix.indpred IS NULL "
                + "GROUP BY i.relname "
                + "ORDER BY count(*) ASC, i.relname ASC LIMIT 1";
        try (var ps = connection.prepareStatement(sql)) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    java.sql.Array arr = rs.getArray("cols");
                    if (arr != null) {
                        Object[] vals = (Object[]) arr.getArray();
                        List<String> cols = new ArrayList<>();
                        for (Object v : vals) cols.add(String.valueOf(v));
                        return cols;
                    }
                }
            }
        } catch (SQLException e) {
            // Fallback unavailable (non-Postgres or permissions) - ignore, caller will error clearly.
            return List.of();
        }
        return List.of();
    }

    private List<TableSnapshot.ForeignKey> discoverForeignKeys(Connection connection,
                                                               String table) throws SQLException {
        Set<TableSnapshot.ForeignKey> keys = new LinkedHashSet<>();
        try (ResultSet rs = connection.getMetaData().getImportedKeys(null, "public", table)) {
            while (rs.next()) {
                keys.add(new TableSnapshot.ForeignKey(table, rs.getString("FKCOLUMN_NAME"),
                        rs.getString("PKTABLE_NAME"), rs.getString("PKCOLUMN_NAME")));
            }
        }
        return List.copyOf(keys);
    }

    private boolean isNumeric(int type) {
        return type == Types.NUMERIC || type == Types.DECIMAL || type == Types.BIGINT
                || type == Types.INTEGER || type == Types.SMALLINT || type == Types.DOUBLE
                || type == Types.FLOAT || type == Types.REAL;
    }

    private void validate(String name) {
        if (!SAFE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Unsafe SQL identifier: " + name);
        }
    }
}
