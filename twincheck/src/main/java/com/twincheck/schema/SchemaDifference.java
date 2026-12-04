package com.twincheck.schema;

/** Evidence-backed schema evolution finding. */
public record SchemaDifference(String id, String table, String object, String category,
                               String classification, String detail,
                               String oldValue, String newValue) {
}
