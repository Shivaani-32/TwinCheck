package com.twincheck.impact;

import java.util.ArrayList;
import java.util.List;

public final class ChangeInventory {
    private String oldSource;
    private String newSource;
    private List<ChangeItem> dependencyChanges = new ArrayList<>();
    private List<ChangeItem> runtimeChanges = new ArrayList<>();
    private List<ChangeItem> configChanges = new ArrayList<>();
    private List<ChangeItem> sourceCodeChanges = new ArrayList<>();
    private List<ChangeItem> migrationScriptChanges = new ArrayList<>();
    private Summary summary = new Summary(0, 0, 0, 0, 0, 0);

    public record Summary(int dependencyChanges, int runtimeChanges, int configChanges,
                          int sourceCodeChanges, int migrationScriptChanges, int totalChanges) {
        public static Summary from(ChangeInventory inv) {
            int deps = inv.dependencyChanges.size();
            int runtime = inv.runtimeChanges.size();
            int config = inv.configChanges.size();
            int source = inv.sourceCodeChanges.size();
            int migrations = inv.migrationScriptChanges.size();
            return new Summary(deps, runtime, config, source, migrations,
                    deps + runtime + config + source + migrations);
        }
    }

    public String getOldSource() { return oldSource; }
    public void setOldSource(String oldSource) { this.oldSource = oldSource; }
    public String getNewSource() { return newSource; }
    public void setNewSource(String newSource) { this.newSource = newSource; }
    public List<ChangeItem> getDependencyChanges() { return dependencyChanges; }
    public void setDependencyChanges(List<ChangeItem> dependencyChanges) { this.dependencyChanges = dependencyChanges; }
    public List<ChangeItem> getRuntimeChanges() { return runtimeChanges; }
    public void setRuntimeChanges(List<ChangeItem> runtimeChanges) { this.runtimeChanges = runtimeChanges; }
    public List<ChangeItem> getConfigChanges() { return configChanges; }
    public void setConfigChanges(List<ChangeItem> configChanges) { this.configChanges = configChanges; }
    public List<ChangeItem> getSourceCodeChanges() { return sourceCodeChanges; }
    public void setSourceCodeChanges(List<ChangeItem> sourceCodeChanges) { this.sourceCodeChanges = sourceCodeChanges; }
    public List<ChangeItem> getMigrationScriptChanges() { return migrationScriptChanges; }
    public void setMigrationScriptChanges(List<ChangeItem> migrationScriptChanges) { this.migrationScriptChanges = migrationScriptChanges; }
    public Summary getSummary() { return summary; }
    public void setSummary(Summary summary) { this.summary = summary; }

    public List<ChangeItem> allChanges() {
        List<ChangeItem> all = new ArrayList<>();
        all.addAll(dependencyChanges);
        all.addAll(runtimeChanges);
        all.addAll(configChanges);
        all.addAll(sourceCodeChanges);
        all.addAll(migrationScriptChanges);
        return all;
    }
}
