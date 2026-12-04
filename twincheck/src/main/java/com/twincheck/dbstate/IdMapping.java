package com.twincheck.dbstate;

/** "oldValue=newValue" (global) or "table.column:oldValue=newValue" (scoped). */
public record IdMapping(String scope, String oldValue, String newValue) {
    public static IdMapping parse(String definition) {
        String value = definition.trim();
        String scope = null;
        int colon = value.indexOf(':');
        if (colon > 0) {
            scope = value.substring(0, colon).trim();
            value = value.substring(colon + 1).trim();
        }
        int equals = value.indexOf('=');
        if (equals <= 0 || equals == value.length() - 1) {
            throw new IllegalArgumentException("Invalid id-mapping (expected old=new): " + definition);
        }
        return new IdMapping(scope, value.substring(0, equals).trim(), value.substring(equals + 1).trim());
    }

    public boolean isGlobal() {
        return scope == null;
    }

    public boolean appliesTo(String table, String column) {
        return scope == null || scope.equals(table + "." + column) || scope.equals(column);
    }

    public String canonicalize(String newValueCandidate) {
        return newValue.equals(newValueCandidate) ? oldValue : newValueCandidate;
    }

    @Override
    public String toString() {
        return (scope == null ? "" : scope + ":") + oldValue + "=" + newValue;
    }
}
