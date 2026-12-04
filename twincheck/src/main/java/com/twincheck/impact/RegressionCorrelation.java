package com.twincheck.impact;

import java.util.ArrayList;
import java.util.List;

public final class RegressionCorrelation {
    public static final String DIRECT_EVIDENCE = "DIRECT_EVIDENCE";
    public static final String STRONG_CORRELATION = "STRONG_CORRELATION";
    public static final String POSSIBLE_CORRELATION = "POSSIBLE_CORRELATION";
    public static final String INCONCLUSIVE = "INCONCLUSIVE";

    private String id;
    private RegressionRef regression;
    private List<ChangeRef> changes = new ArrayList<>();
    private String classification;
    private String rationale;
    private List<String> supportingEvidence = new ArrayList<>();
    private String uncertainty;
    private ImpactedArea impacted = new ImpactedArea();

    public record RegressionRef(String source, String id, String scenario, String category,
                                String detail, String path, String oldValue, String newValue) {}

    public record ChangeRef(String changeId, String kind, String changeType, String path, String detail) {}

    public static final class ImpactedArea {
        private List<String> endpoints = new ArrayList<>();
        private List<String> tables = new ArrayList<>();
        private List<String> columns = new ArrayList<>();
        private List<String> invariants = new ArrayList<>();
        private List<String> scenarios = new ArrayList<>();
        private List<String> components = new ArrayList<>();

        public List<String> getEndpoints() { return endpoints; }
        public void setEndpoints(List<String> endpoints) { this.endpoints = endpoints; }
        public List<String> getTables() { return tables; }
        public void setTables(List<String> tables) { this.tables = tables; }
        public List<String> getColumns() { return columns; }
        public void setColumns(List<String> columns) { this.columns = columns; }
        public List<String> getInvariants() { return invariants; }
        public void setInvariants(List<String> invariants) { this.invariants = invariants; }
        public List<String> getScenarios() { return scenarios; }
        public void setScenarios(List<String> scenarios) { this.scenarios = scenarios; }
        public List<String> getComponents() { return components; }
        public void setComponents(List<String> components) { this.components = components; }
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public RegressionRef getRegression() { return regression; }
    public void setRegression(RegressionRef regression) { this.regression = regression; }
    public List<ChangeRef> getChanges() { return changes; }
    public void setChanges(List<ChangeRef> changes) { this.changes = changes; }
    public String getClassification() { return classification; }
    public void setClassification(String classification) { this.classification = classification; }
    public String getRationale() { return rationale; }
    public void setRationale(String rationale) { this.rationale = rationale; }
    public List<String> getSupportingEvidence() { return supportingEvidence; }
    public void setSupportingEvidence(List<String> supportingEvidence) { this.supportingEvidence = supportingEvidence; }
    public String getUncertainty() { return uncertainty; }
    public void setUncertainty(String uncertainty) { this.uncertainty = uncertainty; }
    public ImpactedArea getImpacted() { return impacted; }
    public void setImpacted(ImpactedArea impacted) { this.impacted = impacted; }
}
