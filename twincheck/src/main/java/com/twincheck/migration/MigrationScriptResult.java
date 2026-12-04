package com.twincheck.migration;

public record MigrationScriptResult(String script, int order, long durationMs,
                                    boolean success, String error) {
}
