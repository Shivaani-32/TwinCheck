package com.twincheck.dbstate;

/** Exact evidence: table, primary key, column, category and both values. */
public record DbDifference(String id, String scenario, String table, String primaryKey,
                           String column, String category, String detail,
                           String oldValue, String newValue, String severity) {
}
