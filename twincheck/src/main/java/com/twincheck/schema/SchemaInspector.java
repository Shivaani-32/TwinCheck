package com.twincheck.schema;

import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Generic PostgreSQL schema metadata inspection. */
@Component
public final class SchemaInspector {

    public SchemaSnapshot inspect(String jdbcUrl, String user, String password) {
        SchemaSnapshot snapshot = new SchemaSnapshot();
        try (Connection conn = DriverManager.getConnection(jdbcUrl, user, password)) {
            List<String> tableNames = listTables(conn);
            for (String table : tableNames) {
                SchemaSnapshot.TableSchema ts = new SchemaSnapshot.TableSchema();
                ts.setName(table);
                ts.setColumns(listColumns(conn, table));
                ts.setPrimaryKey(listPrimaryKey(conn, table));
                ts.setForeignKeys(listForeignKeys(conn, table));
                ts.setIndexes(listIndexes(conn, table));
                snapshot.getTables().add(ts);
            }
            return snapshot;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to inspect schema at " + jdbcUrl, e);
        }
    }

    private List<String> listTables(Connection conn) throws SQLException {
        List<String> tables = new ArrayList<>();
        DatabaseMetaData meta = conn.getMetaData();
        try (ResultSet rs = meta.getTables(null, "public", "%", new String[]{"TABLE"})) {
            while (rs.next()) {
                String name = rs.getString("TABLE_NAME");
                if (name != null && !name.startsWith("pg_") && !name.startsWith("twincheck_")) {
                    tables.add(name);
                }
            }
        }
        tables.sort(String::compareTo);
        return tables;
    }

    private List<SchemaSnapshot.ColumnSchema> listColumns(Connection conn, String table) throws SQLException {
        String sql = "SELECT column_name, data_type, udt_name, character_maximum_length, "
                + "numeric_precision, numeric_scale, is_nullable, column_default, ordinal_position "
                + "FROM information_schema.columns WHERE table_schema='public' AND table_name=? "
                + "ORDER BY ordinal_position";
        List<SchemaSnapshot.ColumnSchema> cols = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SchemaSnapshot.ColumnSchema c = new SchemaSnapshot.ColumnSchema();
                    c.setName(rs.getString("column_name"));
                    c.setDataType(rs.getString("data_type"));
                    c.setTypeName(rs.getString("udt_name"));
                    c.setColumnSize((Integer) rs.getObject("character_maximum_length"));
                    c.setNumericPrecision((Integer) rs.getObject("numeric_precision"));
                    c.setNumericScale((Integer) rs.getObject("numeric_scale"));
                    c.setNullable("YES".equalsIgnoreCase(rs.getString("is_nullable")));
                    c.setColumnDefault(rs.getString("column_default"));
                    cols.add(c);
                }
            }
        }
        return cols;
    }

    private List<String> listPrimaryKey(Connection conn, String table) throws SQLException {
        Map<Integer, String> ordered = new TreeMap<>();
        try (ResultSet rs = conn.getMetaData().getPrimaryKeys(null, "public", table)) {
            while (rs.next()) {
                ordered.put(rs.getInt("KEY_SEQ"), rs.getString("COLUMN_NAME"));
            }
        }
        return new ArrayList<>(ordered.values());
    }

    private List<SchemaSnapshot.ForeignKeySchema> listForeignKeys(Connection conn, String table) throws SQLException {
        List<SchemaSnapshot.ForeignKeySchema> fks = new ArrayList<>();
        try (ResultSet rs = conn.getMetaData().getImportedKeys(null, "public", table)) {
            while (rs.next()) {
                SchemaSnapshot.ForeignKeySchema fk = new SchemaSnapshot.ForeignKeySchema();
                fk.setName(rs.getString("FK_NAME"));
                fk.setColumn(rs.getString("FKCOLUMN_NAME"));
                fk.setReferencedTable(rs.getString("PKTABLE_NAME"));
                fk.setReferencedColumn(rs.getString("PKCOLUMN_NAME"));
                fks.add(fk);
            }
        }
        fks.sort((a, b) -> {
            String an = a.getName() == null ? "" : a.getName();
            String bn = b.getName() == null ? "" : b.getName();
            int c = an.compareTo(bn);
            if (c != 0) return c;
            return (a.getColumn() + "->" + a.getReferencedTable() + "." + a.getReferencedColumn())
                    .compareTo(b.getColumn() + "->" + b.getReferencedTable() + "." + b.getReferencedColumn());
        });
        return fks;
    }

    private List<SchemaSnapshot.IndexSchema> listIndexes(Connection conn, String table) throws SQLException {
        Map<String, SchemaSnapshot.IndexSchema> byName = new LinkedHashMap<>();
        try (ResultSet rs = conn.getMetaData().getIndexInfo(null, "public", table, false, false)) {
            while (rs.next()) {
                String name = rs.getString("INDEX_NAME");
                if (name == null) continue;
                SchemaSnapshot.IndexSchema idx = byName.computeIfAbsent(name, n -> {
                    SchemaSnapshot.IndexSchema i = new SchemaSnapshot.IndexSchema();
                    i.setName(n);
                    try {
                        i.setUnique(!rs.getBoolean("NON_UNIQUE"));
                    } catch (SQLException ignored) { }
                    return i;
                });
                String col = rs.getString("COLUMN_NAME");
                if (col != null) idx.getColumns().add(col);
                if (name.toLowerCase().endsWith("_pkey") || name.equalsIgnoreCase(table + "_pkey")) {
                    idx.setPrimary(true);
                }
            }
        }
        // Mark primary indexes by PK columns match as fallback
        List<String> pk = listPrimaryKey(conn, table);
        for (SchemaSnapshot.IndexSchema idx : byName.values()) {
            if (!idx.isPrimary() && !pk.isEmpty() && idx.getColumns().equals(pk)) {
                idx.setPrimary(true);
            }
        }
        List<SchemaSnapshot.IndexSchema> indexes = new ArrayList<>(byName.values());
        indexes.sort((a, b) -> a.getName().compareTo(b.getName()));
        return indexes;
    }
}
