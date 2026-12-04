package com.twincheck.impact;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class ImpactAnalysis {
    private List<String> affectedEndpoints = new ArrayList<>();
    private List<String> affectedTables = new ArrayList<>();
    private List<String> affectedColumns = new ArrayList<>();
    private List<String> affectedInvariants = new ArrayList<>();
    private List<String> affectedScenarios = new ArrayList<>();
    private List<String> affectedComponents = new ArrayList<>();

    public static ImpactAnalysis fromCorrelations(List<RegressionCorrelation> correlations) {
        ImpactAnalysis analysis = new ImpactAnalysis();
        Set<String> endpoints = new LinkedHashSet<>();
        Set<String> tables = new LinkedHashSet<>();
        Set<String> columns = new LinkedHashSet<>();
        Set<String> invariants = new LinkedHashSet<>();
        Set<String> scenarios = new LinkedHashSet<>();
        Set<String> components = new LinkedHashSet<>();
        for (RegressionCorrelation c : correlations) {
            if (c.getImpacted() == null) continue;
            endpoints.addAll(c.getImpacted().getEndpoints());
            tables.addAll(c.getImpacted().getTables());
            columns.addAll(c.getImpacted().getColumns());
            invariants.addAll(c.getImpacted().getInvariants());
            scenarios.addAll(c.getImpacted().getScenarios());
            components.addAll(c.getImpacted().getComponents());
        }
        analysis.setAffectedEndpoints(new ArrayList<>(endpoints));
        analysis.setAffectedTables(new ArrayList<>(tables));
        analysis.setAffectedColumns(new ArrayList<>(columns));
        analysis.setAffectedInvariants(new ArrayList<>(invariants));
        analysis.setAffectedScenarios(new ArrayList<>(scenarios));
        analysis.setAffectedComponents(new ArrayList<>(components));
        return analysis;
    }

    public List<String> getAffectedEndpoints() { return affectedEndpoints; }
    public void setAffectedEndpoints(List<String> affectedEndpoints) { this.affectedEndpoints = affectedEndpoints; }
    public List<String> getAffectedTables() { return affectedTables; }
    public void setAffectedTables(List<String> affectedTables) { this.affectedTables = affectedTables; }
    public List<String> getAffectedColumns() { return affectedColumns; }
    public void setAffectedColumns(List<String> affectedColumns) { this.affectedColumns = affectedColumns; }
    public List<String> getAffectedInvariants() { return affectedInvariants; }
    public void setAffectedInvariants(List<String> affectedInvariants) { this.affectedInvariants = affectedInvariants; }
    public List<String> getAffectedScenarios() { return affectedScenarios; }
    public void setAffectedScenarios(List<String> affectedScenarios) { this.affectedScenarios = affectedScenarios; }
    public List<String> getAffectedComponents() { return affectedComponents; }
    public void setAffectedComponents(List<String> affectedComponents) { this.affectedComponents = affectedComponents; }
}
