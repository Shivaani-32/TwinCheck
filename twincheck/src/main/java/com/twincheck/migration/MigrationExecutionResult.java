package com.twincheck.migration;

import java.util.ArrayList;
import java.util.List;

public final class MigrationExecutionResult {
    private boolean success;
    private String executor;
    private long totalDurationMs;
    private List<MigrationScriptResult> scripts = new ArrayList<>();
    private String error;
    private String targetJdbcUrl;

    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }
    public String getExecutor() { return executor; }
    public void setExecutor(String executor) { this.executor = executor; }
    public long getTotalDurationMs() { return totalDurationMs; }
    public void setTotalDurationMs(long totalDurationMs) { this.totalDurationMs = totalDurationMs; }
    public List<MigrationScriptResult> getScripts() { return scripts; }
    public void setScripts(List<MigrationScriptResult> scripts) { this.scripts = scripts; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
    public String getTargetJdbcUrl() { return targetJdbcUrl; }
    public void setTargetJdbcUrl(String targetJdbcUrl) { this.targetJdbcUrl = targetJdbcUrl; }
}
