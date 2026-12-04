package com.twincheck.contract;

import java.util.ArrayList;
import java.util.List;

/** Evidence-based OpenAPI/contract diff report. */
public final class ContractDiffReport {
    private String oldSpec;
    private String newSpec;
    private Summary summary = new Summary();
    private List<EndpointChange> endpointChanges = new ArrayList<>();
    private List<String> limitations = new ArrayList<>();

    public String getOldSpec() { return oldSpec; }
    public void setOldSpec(String oldSpec) { this.oldSpec = oldSpec; }
    public String getNewSpec() { return newSpec; }
    public void setNewSpec(String newSpec) { this.newSpec = newSpec; }
    public Summary getSummary() { return summary; }
    public void setSummary(Summary summary) { this.summary = summary; }
    public List<EndpointChange> getEndpointChanges() { return endpointChanges; }
    public void setEndpointChanges(List<EndpointChange> endpointChanges) { this.endpointChanges = endpointChanges; }
    public List<String> getLimitations() { return limitations; }
    public void setLimitations(List<String> limitations) { this.limitations = limitations; }

    public static final class Summary {
        private int added;
        private int removed;
        private int modified;
        private int breaking;
        private int total;

        public int getAdded() { return added; }
        public void setAdded(int added) { this.added = added; }
        public int getRemoved() { return removed; }
        public void setRemoved(int removed) { this.removed = removed; }
        public int getModified() { return modified; }
        public void setModified(int modified) { this.modified = modified; }
        public int getBreaking() { return breaking; }
        public void setBreaking(int breaking) { this.breaking = breaking; }
        public int getTotal() { return total; }
        public void setTotal(int total) { this.total = total; }
    }

    public static final class EndpointChange {
        private String id;
        private String changeType; // ADDED, REMOVED, MODIFIED
        private String method;
        private String path;
        private String category; // ENDPOINT, PARAMETER, REQUEST_BODY, RESPONSE, SCHEMA
        private String detail;
        private boolean breaking;
        private String oldValue;
        private String newValue;

        public EndpointChange() {}
        public EndpointChange(String id, String changeType, String method, String path, String category,
                              String detail, boolean breaking, String oldValue, String newValue) {
            this.id = id; this.changeType = changeType; this.method = method; this.path = path;
            this.category = category; this.detail = detail; this.breaking = breaking;
            this.oldValue = oldValue; this.newValue = newValue;
        }

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getChangeType() { return changeType; }
        public void setChangeType(String changeType) { this.changeType = changeType; }
        public String getMethod() { return method; }
        public void setMethod(String method) { this.method = method; }
        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
        public String getCategory() { return category; }
        public void setCategory(String category) { this.category = category; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
        public boolean isBreaking() { return breaking; }
        public void setBreaking(boolean breaking) { this.breaking = breaking; }
        public String getOldValue() { return oldValue; }
        public void setOldValue(String oldValue) { this.oldValue = oldValue; }
        public String getNewValue() { return newValue; }
        public void setNewValue(String newValue) { this.newValue = newValue; }
    }
}
