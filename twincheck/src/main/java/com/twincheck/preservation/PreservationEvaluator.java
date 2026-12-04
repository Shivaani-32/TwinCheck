package com.twincheck.preservation;

import com.twincheck.config.PreservationContract;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public final class PreservationEvaluator {
    private static final Pattern SAFE = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    public record Cell(String text, boolean isNull, String sqlType) {}
    public record CapturedTable(String table, String primaryKeyColumn, List<String> columns,
                                Map<String, Map<String, Cell>> rowsByPk, int rowCount) {}

    public CapturedTable capture(String jdbcUrl, String user, String password, PreservationContract contract) {
        validate(contract.getTable());
        List<String> pkCols = contract.effectivePrimaryKeys();
        if (pkCols.isEmpty()) throw new IllegalArgumentException("Preservation contract for " + contract.getTable() + " requires primary key");
        for (String pk : pkCols) validate(pk);
        List<String> cols = resolveColumns(contract);
        for (String c : cols) validate(c);
        String sql = "SELECT " + String.join(", ", quoted(cols)) + " FROM " + qi(contract.getTable());
        if (contract.getWhere() != null && !contract.getWhere().isBlank()) {
            sql += " WHERE " + contract.getWhere();
        }
        sql += " ORDER BY " + String.join(", ", quoted(pkCols));
        Map<String, Map<String, Cell>> rows = new LinkedHashMap<>();
        try (Connection conn = DriverManager.getConnection(jdbcUrl, user, password);
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData meta = rs.getMetaData();
            Map<String, String> types = new LinkedHashMap<>();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                types.put(meta.getColumnLabel(i), meta.getColumnTypeName(i));
            }
            while (rs.next()) {
                Map<String, Cell> row = new LinkedHashMap<>();
                for (String col : cols) {
                    row.put(col, readCell(rs, col, types.getOrDefault(col, "")));
                }
                String pk = compositePk(pkCols, row);
                rows.put(pk, row);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to capture preservation table " + contract.getTable()
                    + " at " + jdbcUrl + ": " + root(e), e);
        }
        return new CapturedTable(contract.getTable(), String.join(",", pkCols), cols, rows, rows.size());
    }

    public PreservationResult.ContractResult evaluate(PreservationContract contract, CapturedTable pre,
                                                      String postJdbcUrl, String user, String password) {
        PreservationResult.ContractResult result = new PreservationResult.ContractResult();
        result.setTable(contract.getTable());
        result.setPrimaryKey(contract.getPrimaryKey());
        result.setPreservedFields(new ArrayList<>(contract.getPreserve()));
        result.setPreMigrationRowCount(pre.rowCount());
        List<PreservationFinding> findings = new ArrayList<>();
        result.setFindings(findings);

        CapturedTable post;
        try {
            post = capture(postJdbcUrl, user, password, contractForPost(contract, pre));
        } catch (Exception e) {
            findings.add(new PreservationFinding(contract.getTable(), "-", "-",
                    "POST_CAPTURE_FAILED", "POTENTIALLY_DESTRUCTIVE",
                    "Unable to capture post-migration preservation data: " + root(e),
                    "capturable", "<error>"));
            result.setPostMigrationRowCount(-1);
            result.setPassed(false);
            return result;
        }
        result.setPostMigrationRowCount(post.rowCount());

        // Row count reduction
        if (post.rowCount() < pre.rowCount()) {
            findings.add(new PreservationFinding(contract.getTable(), "-", "-",
                    "ROW_COUNT_REDUCED", "POTENTIALLY_DESTRUCTIVE",
                    "Row count reduced after migration",
                    String.valueOf(pre.rowCount()), String.valueOf(post.rowCount())));
        }

        Set<String> allPks = new LinkedHashSet<>();
        allPks.addAll(pre.rowsByPk().keySet());
        allPks.addAll(post.rowsByPk().keySet());

        for (String pk : pre.rowsByPk().keySet()) {
            Map<String, Cell> preRow = pre.rowsByPk().get(pk);
            Map<String, Cell> postRow = post.rowsByPk().get(pk);
            if (postRow == null) {
                findings.add(new PreservationFinding(contract.getTable(), pk, "-",
                        "RECORD_MISSING", "POTENTIALLY_DESTRUCTIVE",
                        "Record present before migration but missing after migration",
                        summarizeRow(preRow), "<absent>"));
                continue;
            }
            for (String preCol : contract.getPreserve()) {
                if (contract.getExclude().contains(preCol)) continue;
                String postCol = contract.getMappings().getOrDefault(preCol, preCol);
                Cell expected = preRow.get(preCol);
                Cell observed = postRow.get(postCol);
                if (observed == null) {
                    // Try mapped column in post capture by pre name? post capture used mapped names.
                    observed = postRow.get(preCol);
                }
                if (expected == null) continue;
                if (observed == null) {
                    findings.add(new PreservationFinding(contract.getTable(), pk, preCol,
                            "FIELD_MISSING", "POTENTIALLY_DESTRUCTIVE",
                            "Protected field missing after migration (expected column " + postCol + ")",
                            cellText(expected), "<absent>"));
                    continue;
                }
                compareCells(contract.getTable(), pk, preCol, postCol, expected, observed, findings);
            }
        }

        checkRelationships(contract, postJdbcUrl, user, password, findings);
        result.setPassed(findings.stream().noneMatch(f -> isFailure(f.classification())));
        return result;
    }

    private void compareCells(String table, String pk, String preCol, String postCol,
                              Cell expected, Cell observed, List<PreservationFinding> findings) {
        if (expected.isNull() && observed.isNull()) return;
        if (expected.isNull() != observed.isNull()) {
            String cat = !expected.isNull() && observed.isNull() ? "NULL_INTRODUCED" : "NULL_REMOVED";
            String cls = !expected.isNull() && observed.isNull() ? "POTENTIALLY_DESTRUCTIVE" : "INFORMATIONAL";
            findings.add(new PreservationFinding(table, pk, preCol, cat, cls,
                    "Nullability changed for protected field " + preCol + " -> " + postCol,
                    cellText(expected), cellText(observed)));
            return;
        }
        String e = expected.text();
        String o = observed.text();
        if (Objects.equals(e, o)) return;
        // numeric comparison
        if (looksNumeric(expected.sqlType()) && looksNumeric(observed.sqlType())) {
            try {
                BigDecimal eb = new BigDecimal(e);
                BigDecimal ob = new BigDecimal(o);
                if (eb.compareTo(ob) != 0) {
                    findings.add(new PreservationFinding(table, pk, preCol, "VALUE_CHANGED", "POTENTIALLY_DESTRUCTIVE",
                            "Protected numeric value changed after migration (" + preCol + " -> " + postCol + ")",
                            e, o));
                } else if (eb.scale() != ob.scale()) {
                    findings.add(new PreservationFinding(table, pk, preCol, "LOSSY_CONVERSION", "COMPATIBILITY_IMPACTING",
                            "Numeric scale changed for protected field (" + preCol + " -> " + postCol + ")",
                            e, o));
                }
                return;
            } catch (NumberFormatException ignored) { }
        }
        // possible lossy string conversion
        String cat = "VALUE_CHANGED";
        String cls = "POTENTIALLY_DESTRUCTIVE";
        if (o.length() < e.length() && e.startsWith(o)) {
            cat = "LOSSY_CONVERSION";
        }
        findings.add(new PreservationFinding(table, pk, preCol, cat, cls,
                "Protected field changed after migration (" + preCol + " -> " + postCol + ")", e, o));
    }

    private void checkRelationships(PreservationContract contract, String jdbcUrl, String user, String password,
                                    List<PreservationFinding> findings) {
        for (String rel : contract.getRelationships()) {
            // format: column->referenced_table.referenced_column
            if (rel == null || !rel.contains("->") || !rel.contains(".")) continue;
            String[] parts = rel.split("->", 2);
            String col = parts[0].trim();
            String[] ref = parts[1].trim().split("\\.", 2);
            if (ref.length != 2) continue;
            String refTable = ref[0].trim();
            String refCol = ref[1].trim();
            try { validate(col); validate(refTable); validate(refCol); validate(contract.getTable()); }
            catch (Exception e) { continue; }
            String sql = "SELECT t." + qi(col) + " AS val FROM " + qi(contract.getTable()) + " t "
                    + "LEFT JOIN " + qi(refTable) + " r ON t." + qi(col) + " = r." + qi(refCol)
                    + " WHERE t." + qi(col) + " IS NOT NULL AND r." + qi(refCol) + " IS NULL";
            try (Connection conn = DriverManager.getConnection(jdbcUrl, user, password);
                 Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(sql)) {
                int count = 0;
                String sample = null;
                while (rs.next()) {
                    count++;
                    if (sample == null) sample = String.valueOf(rs.getObject("val"));
                }
                if (count > 0) {
                    findings.add(new PreservationFinding(contract.getTable(), "-", col,
                            "BROKEN_RELATIONSHIP", "POTENTIALLY_DESTRUCTIVE",
                            "Found " + count + " rows with broken relationship " + rel + " (sample=" + sample + ")",
                            "valid reference", count + " broken"));
                }
            } catch (Exception e) {
                findings.add(new PreservationFinding(contract.getTable(), "-", col,
                        "RELATIONSHIP_CHECK_ERROR", "INCONCLUSIVE",
                        "Could not evaluate relationship " + rel + ": " + root(e),
                        "checkable", "<error>"));
            }
        }
    }

    private PreservationContract contractForPost(PreservationContract contract, CapturedTable pre) {
        PreservationContract post = new PreservationContract();
        post.setTable(contract.getTable());
        post.setPrimaryKey(contract.getPrimaryKey());
        post.setPrimaryKeys(new ArrayList<>(contract.effectivePrimaryKeys()));
        post.setWhere(contract.getWhere());
        // select preserved fields mapped to post-migration names
        Set<String> cols = new LinkedHashSet<>();
        cols.addAll(contract.effectivePrimaryKeys());
        for (String p : contract.getPreserve()) {
            cols.add(contract.getMappings().getOrDefault(p, p));
        }
        post.setPreserve(new ArrayList<>(cols));
        post.setMappings(new LinkedHashMap<>());
        post.setExclude(new ArrayList<>());
        post.setRelationships(new ArrayList<>());
        return post;
    }

    private List<String> resolveColumns(PreservationContract contract) {
        Set<String> cols = new LinkedHashSet<>();
        cols.addAll(contract.effectivePrimaryKeys());
        cols.addAll(contract.getPreserve());
        return new ArrayList<>(cols);
    }

    private String compositePk(List<String> pkCols, Map<String, Cell> row) {
        StringBuilder sb = new StringBuilder();
        for (String pk : pkCols) {
            if (sb.length() > 0) sb.append('|');
            String v = cellText(row.get(pk));
            sb.append(v.replace("\\", "\\\\").replace("|", "\\|"));
        }
        return sb.toString();
    }

    private Cell readCell(ResultSet rs, String col, String sqlType) throws SQLException {
        Object obj = rs.getObject(col);
        if (obj == null) return new Cell(null, true, sqlType);
        String text;
        if (obj instanceof BigDecimal bd) text = bd.toPlainString();
        else text = String.valueOf(obj);
        // normalize numeric strings for stable comparison
        if (looksNumeric(sqlType)) {
            try { text = new BigDecimal(text).toPlainString(); } catch (Exception ignored) {}
        }
        return new Cell(text, false, sqlType);
    }

    private String cellText(Cell c) {
        if (c == null) return "<absent>";
        return c.isNull() ? "<null>" : c.text();
    }
    private String summarizeRow(Map<String, Cell> row) {
        StringBuilder sb = new StringBuilder("{");
        row.forEach((k,v) -> sb.append(k).append("=").append(cellText(v)).append(", "));
        if (sb.length() > 1) sb.setLength(sb.length() - 2);
        return sb.append("}").toString();
    }
    private boolean isFailure(String classification) {
        return "POTENTIALLY_DESTRUCTIVE".equals(classification) || "COMPATIBILITY_IMPACTING".equals(classification);
    }
    private boolean looksNumeric(String type) {
        if (type == null) return false;
        String t = type.toLowerCase();
        return t.contains("int") || t.contains("numeric") || t.contains("decimal") || t.contains("double")
                || t.contains("float") || t.contains("real") || t.contains("serial");
    }
    private void validate(String ident) {
        if (ident == null || !SAFE.matcher(ident).matches()) throw new IllegalArgumentException("Unsafe SQL identifier: " + ident);
    }
    private String qi(String ident) { validate(ident); return "\"" + ident + "\""; }
    private List<String> quoted(List<String> cols) { List<String> out = new ArrayList<>(); for (String c : cols) out.add(qi(c)); return out; }
    private String root(Throwable e) { Throwable t=e; while(t.getCause()!=null && t.getCause()!=t) t=t.getCause(); return t.getMessage()==null?t.getClass().getSimpleName():t.getMessage(); }
}
