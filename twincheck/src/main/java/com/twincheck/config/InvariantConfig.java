package com.twincheck.config;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Configurable SQL-backed business invariant assertion. */
@JsonIgnoreProperties(ignoreUnknown = true)
public final class InvariantConfig {
    private String name;
    private String severity = "CRITICAL";
    private String sql;
    /** Optional: "zero_rows" (default) means empty result passes; "non_empty" means non-empty passes. */
    private String condition = "zero_rows";
    private String description = "";

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public String getSql() { return sql; }
    public void setSql(String sql) { this.sql = sql; }
    public String getCondition() { return condition; }
    public void setCondition(String condition) { this.condition = condition; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
