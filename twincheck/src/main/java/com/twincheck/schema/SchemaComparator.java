package com.twincheck.schema;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/** Compares pre-migration and post-migration schema metadata. */
@Component
public final class SchemaComparator {

    public SchemaComparisonResult compare(SchemaSnapshot pre, SchemaSnapshot post) {
        return compare(pre, post, Map.of());
    }

    public SchemaComparisonResult compare(SchemaSnapshot pre, SchemaSnapshot post,
                                          Map<String, Map<String, String>> columnRenames) {
        SchemaComparisonResult result = new SchemaComparisonResult();
        result.setPreMigration(pre);
        result.setPostMigration(post);
        List<SchemaDifference> diffs = new ArrayList<>();
        result.setDifferences(diffs);

        Map<String, SchemaSnapshot.TableSchema> preTables = pre.byName();
        Map<String, SchemaSnapshot.TableSchema> postTables = post.byName();
        Set<String> names = new TreeSet<>();
        names.addAll(preTables.keySet());
        names.addAll(postTables.keySet());

        for (String table : names) {
            SchemaSnapshot.TableSchema a = preTables.get(table);
            SchemaSnapshot.TableSchema b = postTables.get(table);
            if (a == null) {
                add(diffs, table, table, "TABLE_ADDED", "INFORMATIONAL",
                        "Table added during migration", "<absent>", "present");
                continue;
            }
            if (b == null) {
                add(diffs, table, table, "TABLE_DROPPED", "POTENTIALLY_DESTRUCTIVE",
                        "Table present before migration but missing after migration", "present", "<absent>");
                continue;
            }
            compareTable(a, b, diffs, columnRenames.getOrDefault(table, Map.of()));
        }
        return result;
    }

    private void compareTable(SchemaSnapshot.TableSchema pre, SchemaSnapshot.TableSchema post,
                              List<SchemaDifference> diffs, Map<String, String> renames) {
        String table = pre.getName();
        Map<String, SchemaSnapshot.ColumnSchema> preCols = byColumn(pre.getColumns());
        Map<String, SchemaSnapshot.ColumnSchema> postCols = byColumn(post.getColumns());
        Set<String> cols = new TreeSet<>();
        cols.addAll(preCols.keySet());
        cols.addAll(postCols.keySet());

        for (String col : cols) {
            SchemaSnapshot.ColumnSchema a = preCols.get(col);
            SchemaSnapshot.ColumnSchema b = postCols.get(col);
            String obj = table + "." + col;
            if (a == null) {
                // added - but check if it's a rename target
                String renameSource = renames.entrySet().stream()
                        .filter(e -> e.getValue().equals(col)).map(Map.Entry::getKey).findFirst().orElse(null);
                if (renameSource != null && preCols.containsKey(renameSource)) {
                    // handled when processing source
                    continue;
                }
                add(diffs, table, obj, "COLUMN_ADDED", "INFORMATIONAL",
                        "Column added during migration", "<absent>", describe(b));
                continue;
            }
            if (b == null) {
                String renamedTo = renames.get(col);
                if (renamedTo != null && postCols.containsKey(renamedTo)) {
                    SchemaSnapshot.ColumnSchema target = postCols.get(renamedTo);
                    add(diffs, table, table + "." + col + "->" + renamedTo, "COLUMN_RENAMED", "INFORMATIONAL",
                            "Column renamed during migration with explicit mapping " + col + "->" + renamedTo,
                            describe(a), describe(target));
                    // also compare types if changed
                    SchemaSnapshot.ColumnSchema synthetic = new SchemaSnapshot.ColumnSchema();
                    synthetic.setName(renamedTo);
                    synthetic.setDataType(a.getDataType());
                    synthetic.setTypeName(a.getTypeName());
                    synthetic.setColumnSize(a.getColumnSize());
                    synthetic.setNumericPrecision(a.getNumericPrecision());
                    synthetic.setNumericScale(a.getNumericScale());
                    synthetic.setNullable(a.isNullable());
                    synthetic.setColumnDefault(a.getColumnDefault());
                    compareColumn(table, synthetic, target, diffs);
                    continue;
                }
                add(diffs, table, obj, "COLUMN_DROPPED", "POTENTIALLY_DESTRUCTIVE",
                        "Column removed during migration; existing data may be lost", describe(a), "<absent>");
                continue;
            }
            compareColumn(table, a, b, diffs);
        }

        if (!pre.getPrimaryKey().equals(post.getPrimaryKey())) {
            add(diffs, table, table + ".primary_key", "PRIMARY_KEY_CHANGED", "COMPATIBILITY_IMPACTING",
                    "Primary key changed during migration",
                    String.join(", ", pre.getPrimaryKey()), String.join(", ", post.getPrimaryKey()));
        }

        compareForeignKeys(table, pre.getForeignKeys(), post.getForeignKeys(), diffs);
        compareIndexes(table, pre.getIndexes(), post.getIndexes(), diffs);
    }

    private void compareColumn(String table, SchemaSnapshot.ColumnSchema pre, SchemaSnapshot.ColumnSchema post,
                               List<SchemaDifference> diffs) {
        String obj = table + "." + pre.getName();
        String preType = normalizeType(pre);
        String postType = normalizeType(post);
        if (!preType.equals(postType) || !Objects.equals(pre.getTypeName(), post.getTypeName())) {
            String classification = classifyTypeChange(pre, post);
            add(diffs, table, obj, "TYPE_CHANGED", classification,
                    "Column type changed during migration", describe(pre), describe(post));
        }
        if (Objects.equals(pre.getNumericPrecision(), post.getNumericPrecision()) == false
                || Objects.equals(pre.getNumericScale(), post.getNumericScale()) == false) {
            if (isPrecisionOrScaleReduced(pre, post)) {
                add(diffs, table, obj, "PRECISION_REDUCED", "POTENTIALLY_DESTRUCTIVE",
                        "Numeric precision or scale reduced; existing values may be truncated or rounded",
                        describe(pre), describe(post));
            } else if (!Objects.equals(pre.getNumericPrecision(), post.getNumericPrecision())
                    || !Objects.equals(pre.getNumericScale(), post.getNumericScale())) {
                add(diffs, table, obj, "PRECISION_CHANGED", "INFORMATIONAL",
                        "Numeric precision or scale changed", describe(pre), describe(post));
            }
        }
        if (Objects.equals(pre.getColumnSize(), post.getColumnSize()) == false && isLengthReduced(pre, post)) {
            add(diffs, table, obj, "LENGTH_REDUCED", "POTENTIALLY_DESTRUCTIVE",
                    "Column length reduced; existing values may be truncated", describe(pre), describe(post));
        }
        if (pre.isNullable() && !post.isNullable()) {
            add(diffs, table, obj, "NULLABILITY_TIGHTENED", "COMPATIBILITY_IMPACTING",
                    "Column changed from nullable to NOT NULL; existing nulls or future null writes may fail",
                    "nullable", "not null");
        } else if (!pre.isNullable() && post.isNullable()) {
            add(diffs, table, obj, "NULLABILITY_RELAXED", "INFORMATIONAL",
                    "Column changed from NOT NULL to nullable", "not null", "nullable");
        }
    }

    private void compareForeignKeys(String table, List<SchemaSnapshot.ForeignKeySchema> pre,
                                    List<SchemaSnapshot.ForeignKeySchema> post, List<SchemaDifference> diffs) {
        Map<String, SchemaSnapshot.ForeignKeySchema> preMap = fkMap(pre);
        Map<String, SchemaSnapshot.ForeignKeySchema> postMap = fkMap(post);
        Set<String> keys = new TreeSet<>();
        keys.addAll(preMap.keySet());
        keys.addAll(postMap.keySet());
        for (String k : keys) {
            SchemaSnapshot.ForeignKeySchema a = preMap.get(k);
            SchemaSnapshot.ForeignKeySchema b = postMap.get(k);
            if (a != null && b == null) {
                add(diffs, table, table + ".fk." + k, "FOREIGN_KEY_REMOVED", "COMPATIBILITY_IMPACTING",
                        "Foreign key removed or modified during migration", describeFk(a), "<absent>");
            } else if (a == null && b != null) {
                add(diffs, table, table + ".fk." + k, "FOREIGN_KEY_ADDED", "INFORMATIONAL",
                        "Foreign key added during migration", "<absent>", describeFk(b));
            }
        }
        // detect modifications with same name but different target - handled by keying on name+shape; if name same shape different
        for (SchemaSnapshot.ForeignKeySchema a : pre) {
            for (SchemaSnapshot.ForeignKeySchema b : post) {
                if (Objects.equals(a.getName(), b.getName()) && a.getName() != null && !sameFk(a, b)) {
                    add(diffs, table, table + ".fk." + a.getName(), "FOREIGN_KEY_MODIFIED", "COMPATIBILITY_IMPACTING",
                            "Foreign key modified during migration", describeFk(a), describeFk(b));
                }
            }
        }
    }

    private void compareIndexes(String table, List<SchemaSnapshot.IndexSchema> pre,
                                List<SchemaSnapshot.IndexSchema> post, List<SchemaDifference> diffs) {
        Map<String, SchemaSnapshot.IndexSchema> preMap = idxMap(pre);
        Map<String, SchemaSnapshot.IndexSchema> postMap = idxMap(post);
        for (String name : preMap.keySet()) {
            if (!postMap.containsKey(name)) {
                SchemaSnapshot.IndexSchema idx = preMap.get(name);
                String cls = idx.isPrimary() ? "COMPATIBILITY_IMPACTING" : "COMPATIBILITY_IMPACTING";
                add(diffs, table, table + ".index." + name, "INDEX_REMOVED", cls,
                        "Index removed during migration; query behavior or constraints may change",
                        describeIdx(idx), "<absent>");
            }
        }
        for (String name : postMap.keySet()) {
            if (!preMap.containsKey(name)) {
                add(diffs, table, table + ".index." + name, "INDEX_ADDED", "INFORMATIONAL",
                        "Index added during migration", "<absent>", describeIdx(postMap.get(name)));
            }
        }
    }

    private boolean isPrecisionOrScaleReduced(SchemaSnapshot.ColumnSchema pre, SchemaSnapshot.ColumnSchema post) {
        Integer pp = pre.getNumericPrecision(), ps = pre.getNumericScale();
        Integer np = post.getNumericPrecision(), ns = post.getNumericScale();
        if (pp != null && np != null && np < pp) return true;
        if (ps != null && ns != null && ns < ps) return true;
        return false;
    }

    private boolean isLengthReduced(SchemaSnapshot.ColumnSchema pre, SchemaSnapshot.ColumnSchema post) {
        Integer a = pre.getColumnSize(), b = post.getColumnSize();
        return a != null && b != null && b < a;
    }

    private String classifyTypeChange(SchemaSnapshot.ColumnSchema pre, SchemaSnapshot.ColumnSchema post) {
        String a = normalizeType(pre);
        String b = normalizeType(post);
        if (a.equals(b)) return "INFORMATIONAL";
        if (isNumeric(a) && isNumeric(b)) {
            if (isPrecisionOrScaleReduced(pre, post)) return "POTENTIALLY_DESTRUCTIVE";
            return "COMPATIBILITY_IMPACTING";
        }
        if (isText(a) && isText(b)) {
            if (isLengthReduced(pre, post)) return "POTENTIALLY_DESTRUCTIVE";
            return "INFORMATIONAL";
        }
        if (isText(a) && !isText(b)) return "POTENTIALLY_DESTRUCTIVE";
        if (!isText(a) && isText(b)) return "COMPATIBILITY_IMPACTING";
        // unknown or cross-family type change
        return "POTENTIALLY_DESTRUCTIVE";
    }

    private String normalizeType(SchemaSnapshot.ColumnSchema c) {
        String t = c.getTypeName();
        if (t == null) t = c.getDataType();
        if (t == null) return "";
        t = t.toLowerCase().trim();
        return switch (t) {
            case "int2", "smallint" -> "smallint";
            case "int4", "integer", "int" -> "integer";
            case "int8", "bigint" -> "bigint";
            case "float4", "real" -> "real";
            case "float8", "double precision" -> "double precision";
            case "bool", "boolean" -> "boolean";
            case "varchar", "character varying" -> "varchar";
            case "bpchar", "character" -> "char";
            case "text" -> "text";
            case "numeric", "decimal" -> "numeric";
            case "timestamp", "timestamp without time zone" -> "timestamp";
            case "timestamptz", "timestamp with time zone" -> "timestamptz";
            default -> t;
        };
    }

    private boolean isNumeric(String t) {
        return Set.of("smallint","integer","bigint","real","double precision","numeric").contains(t);
    }
    private boolean isText(String t) {
        return Set.of("text","varchar","char").contains(t);
    }

    private Map<String, SchemaSnapshot.ColumnSchema> byColumn(List<SchemaSnapshot.ColumnSchema> cols) {
        Map<String, SchemaSnapshot.ColumnSchema> map = new LinkedHashMap<>();
        for (SchemaSnapshot.ColumnSchema c : cols) map.put(c.getName(), c);
        return map;
    }
    private Map<String, SchemaSnapshot.ForeignKeySchema> fkMap(List<SchemaSnapshot.ForeignKeySchema> fks) {
        Map<String, SchemaSnapshot.ForeignKeySchema> map = new LinkedHashMap<>();
        for (SchemaSnapshot.ForeignKeySchema fk : fks) map.put(fkKey(fk), fk);
        return map;
    }
    private String fkKey(SchemaSnapshot.ForeignKeySchema fk) {
        String name = fk.getName() == null ? "" : fk.getName();
        return name + "|" + fk.getColumn() + "->" + fk.getReferencedTable() + "." + fk.getReferencedColumn();
    }
    private boolean sameFk(SchemaSnapshot.ForeignKeySchema a, SchemaSnapshot.ForeignKeySchema b) {
        return Objects.equals(a.getColumn(), b.getColumn())
                && Objects.equals(a.getReferencedTable(), b.getReferencedTable())
                && Objects.equals(a.getReferencedColumn(), b.getReferencedColumn());
    }
    private Map<String, SchemaSnapshot.IndexSchema> idxMap(List<SchemaSnapshot.IndexSchema> idxs) {
        Map<String, SchemaSnapshot.IndexSchema> map = new LinkedHashMap<>();
        for (SchemaSnapshot.IndexSchema i : idxs) map.put(i.getName(), i);
        return map;
    }
    private String describe(SchemaSnapshot.ColumnSchema c) {
        if (c == null) return "<absent>";
        StringBuilder sb = new StringBuilder();
        sb.append(c.getTypeName() == null ? c.getDataType() : c.getTypeName());
        if (c.getNumericPrecision() != null) {
            sb.append("(").append(c.getNumericPrecision());
            if (c.getNumericScale() != null) sb.append(",").append(c.getNumericScale());
            sb.append(")");
        } else if (c.getColumnSize() != null) {
            sb.append("(").append(c.getColumnSize()).append(")");
        }
        sb.append(c.isNullable() ? " null" : " not null");
        return sb.toString();
    }
    private String describeFk(SchemaSnapshot.ForeignKeySchema fk) {
        return fk.getColumn() + "->" + fk.getReferencedTable() + "." + fk.getReferencedColumn()
                + (fk.getName() == null ? "" : " (" + fk.getName() + ")");
    }
    private String describeIdx(SchemaSnapshot.IndexSchema idx) {
        return (idx.isUnique() ? "UNIQUE " : "") + (idx.isPrimary() ? "PRIMARY " : "")
                + idx.getName() + "(" + String.join(",", idx.getColumns()) + ")";
    }

    private void add(List<SchemaDifference> diffs, String table, String object, String category,
                     String classification, String detail, String oldValue, String newValue) {
        String id = table + "/" + object + "/" + category;
        diffs.add(new SchemaDifference(id, table, object, category, classification, detail, oldValue, newValue));
    }
}
