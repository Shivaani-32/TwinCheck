package com.twincheck.statecompat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class StateCompatibilityReport {
    private boolean enabled;
    private String provider = "redis";
    private int ttlToleranceSeconds;
    private List<Entry> entries = new ArrayList<>();
    private List<String> limitations = new ArrayList<>();

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public int getTtlToleranceSeconds() { return ttlToleranceSeconds; }
    public void setTtlToleranceSeconds(int ttlToleranceSeconds) { this.ttlToleranceSeconds = ttlToleranceSeconds; }
    public List<Entry> getEntries() { return entries; }
    public void setEntries(List<Entry> entries) { this.entries = entries; }
    public List<String> getLimitations() { return limitations; }
    public void setLimitations(List<String> limitations) { this.limitations = limitations; }

    public static final class Entry {
        private String scenario;
        private String stateType;
        private String direction; // OLD_WRITES_NEW_READS, NEW_WRITES_OLD_READS
        private String writerVersion;
        private String readerVersion;
        private String verdict; // PASS, FAIL, INCONCLUSIVE
        private List<String> reasonCodes = new ArrayList<>();
        private String detail;
        private ControlOutcome control;
        private List<StepEvidence> steps = new ArrayList<>();
        private List<StateObservation> observations = new ArrayList<>();
        private List<String> differences = new ArrayList<>();
        private List<String> evidence = new ArrayList<>();

        public String getScenario() { return scenario; }
        public void setScenario(String scenario) { this.scenario = scenario; }
        public String getStateType() { return stateType; }
        public void setStateType(String stateType) { this.stateType = stateType; }
        public String getDirection() { return direction; }
        public void setDirection(String direction) { this.direction = direction; }
        public String getWriterVersion() { return writerVersion; }
        public void setWriterVersion(String writerVersion) { this.writerVersion = writerVersion; }
        public String getReaderVersion() { return readerVersion; }
        public void setReaderVersion(String readerVersion) { this.readerVersion = readerVersion; }
        public String getVerdict() { return verdict; }
        public void setVerdict(String verdict) { this.verdict = verdict; }
        public List<String> getReasonCodes() { return reasonCodes; }
        public void setReasonCodes(List<String> reasonCodes) { this.reasonCodes = reasonCodes; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
        public ControlOutcome getControl() { return control; }
        public void setControl(ControlOutcome control) { this.control = control; }
        public List<StepEvidence> getSteps() { return steps; }
        public void setSteps(List<StepEvidence> steps) { this.steps = steps; }
        public List<StateObservation> getObservations() { return observations; }
        public void setObservations(List<StateObservation> observations) { this.observations = observations; }
        public List<String> getDifferences() { return differences; }
        public void setDifferences(List<String> differences) { this.differences = differences; }
        public List<String> getEvidence() { return evidence; }
        public void setEvidence(List<String> evidence) { this.evidence = evidence; }
    }

    public static final class ControlOutcome {
        private String direction; // SAME_VERSION_OLD or SAME_VERSION_NEW
        private String verdict;
        private List<String> reasonCodes = new ArrayList<>();
        private String detail;

        public String getDirection() { return direction; }
        public void setDirection(String direction) { this.direction = direction; }
        public String getVerdict() { return verdict; }
        public void setVerdict(String verdict) { this.verdict = verdict; }
        public List<String> getReasonCodes() { return reasonCodes; }
        public void setReasonCodes(List<String> reasonCodes) { this.reasonCodes = reasonCodes; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
    }

    public static final class StepEvidence {
        private String name;
        private String target;
        private String method;
        private String path;
        private int status;
        private String outcome; // PASS/FAIL
        private String detail;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getTarget() { return target; }
        public void setTarget(String target) { this.target = target; }
        public String getMethod() { return method; }
        public void setMethod(String method) { this.method = method; }
        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
        public int getStatus() { return status; }
        public void setStatus(int status) { this.status = status; }
        public String getOutcome() { return outcome; }
        public void setOutcome(String outcome) { this.outcome = outcome; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
    }

    public static final class StateObservation {
        private String key;
        private String writerVersion;
        private String readerVersion;
        private String dataType;
        private Long ttlSeconds;
        private Long sizeBytes;
        private String valueHash;
        private Map<String, String> metadata = new LinkedHashMap<>();
        private String status; // PRESENT, MISSING, UNREADABLE
        private String detail;

        public String getKey() { return key; }
        public void setKey(String key) { this.key = key; }
        public String getWriterVersion() { return writerVersion; }
        public void setWriterVersion(String writerVersion) { this.writerVersion = writerVersion; }
        public String getReaderVersion() { return readerVersion; }
        public void setReaderVersion(String readerVersion) { this.readerVersion = readerVersion; }
        public String getDataType() { return dataType; }
        public void setDataType(String dataType) { this.dataType = dataType; }
        public Long getTtlSeconds() { return ttlSeconds; }
        public void setTtlSeconds(Long ttlSeconds) { this.ttlSeconds = ttlSeconds; }
        public Long getSizeBytes() { return sizeBytes; }
        public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
        public String getValueHash() { return valueHash; }
        public void setValueHash(String valueHash) { this.valueHash = valueHash; }
        public Map<String, String> getMetadata() { return metadata; }
        public void setMetadata(Map<String, String> metadata) { this.metadata = metadata; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
    }
}
