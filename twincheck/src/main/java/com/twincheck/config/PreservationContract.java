package com.twincheck.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Declares business-critical records/fields that must survive migration. */
@JsonIgnoreProperties(ignoreUnknown = true)
public final class PreservationContract {
    private String table;
    private String primaryKey;
    private List<String> primaryKeys = new ArrayList<>();
    private List<String> preserve = new ArrayList<>();
    /** oldColumn -> newColumn for renamed/transformed columns. */
    private Map<String, String> mappings = new LinkedHashMap<>();
    /** Explicitly excluded columns/fields from preservation checks. */
    private List<String> exclude = new ArrayList<>();
    /** Optional SQL WHERE clause to scope rows (without WHERE keyword). */
    private String where;
    /** Optional relationship checks: each entry "column->referenced_table.referenced_column". */
    private List<String> relationships = new ArrayList<>();

    public String getTable() { return table; }
    public void setTable(String table) { this.table = table; }
    public String getPrimaryKey() { return primaryKey; }
    public void setPrimaryKey(String primaryKey) { this.primaryKey = primaryKey; }
    public List<String> getPrimaryKeys() { return primaryKeys; }
    public void setPrimaryKeys(List<String> primaryKeys) { this.primaryKeys = primaryKeys; }
    public List<String> effectivePrimaryKeys() {
        if (primaryKeys != null && !primaryKeys.isEmpty()) return primaryKeys;
        if (primaryKey == null || primaryKey.isBlank()) return List.of();
        if (primaryKey.contains(",")) {
            List<String> out = new ArrayList<>();
            for (String p : primaryKey.split(",")) if (!p.trim().isEmpty()) out.add(p.trim());
            return out;
        }
        return List.of(primaryKey.trim());
    }
    public List<String> getPreserve() { return preserve; }
    public void setPreserve(List<String> preserve) { this.preserve = preserve; }
    public Map<String, String> getMappings() { return mappings; }
    public void setMappings(Map<String, String> mappings) { this.mappings = mappings; }
    public List<String> getExclude() { return exclude; }
    public void setExclude(List<String> exclude) { this.exclude = exclude; }
    public String getWhere() { return where; }
    public void setWhere(String where) { this.where = where; }
    public List<String> getRelationships() { return relationships; }
    public void setRelationships(List<String> relationships) { this.relationships = relationships; }
}
