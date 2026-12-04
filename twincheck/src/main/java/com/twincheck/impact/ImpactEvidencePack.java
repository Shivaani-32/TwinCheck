package com.twincheck.impact;

import java.util.ArrayList;
import java.util.List;

public final class ImpactEvidencePack {
    private boolean enabled = true;
    private ChangeInventory changeInventory = new ChangeInventory();
    private List<RegressionCorrelation> correlations = new ArrayList<>();
    private ImpactAnalysis impactAnalysis = new ImpactAnalysis();
    private List<String> limitations = new ArrayList<>();

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public ChangeInventory getChangeInventory() { return changeInventory; }
    public void setChangeInventory(ChangeInventory changeInventory) { this.changeInventory = changeInventory; }
    public List<RegressionCorrelation> getCorrelations() { return correlations; }
    public void setCorrelations(List<RegressionCorrelation> correlations) { this.correlations = correlations; }
    public ImpactAnalysis getImpactAnalysis() { return impactAnalysis; }
    public void setImpactAnalysis(ImpactAnalysis impactAnalysis) { this.impactAnalysis = impactAnalysis; }
    public List<String> getLimitations() { return limitations; }
    public void setLimitations(List<String> limitations) { this.limitations = limitations; }
}
