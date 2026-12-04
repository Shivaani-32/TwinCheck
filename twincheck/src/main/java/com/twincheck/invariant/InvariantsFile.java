package com.twincheck.invariant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.twincheck.config.InvariantConfig;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public final class InvariantsFile {
    private List<InvariantConfig> invariants = new ArrayList<>();
    public List<InvariantConfig> getInvariants() { return invariants; }
    public void setInvariants(List<InvariantConfig> invariants) { this.invariants = invariants; }
}
