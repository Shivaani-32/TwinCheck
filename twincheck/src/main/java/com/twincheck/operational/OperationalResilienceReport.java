package com.twincheck.operational;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class OperationalResilienceReport {
    private boolean enabled;
    private OperationalVerdict verdict = OperationalVerdict.UNAVAILABLE;
    private String verdictReason;
    private WorkloadConfig workloadConfig = new WorkloadConfig();
    private EnvironmentInfo environment = new EnvironmentInfo();
    private List<MeasurementCategory> enabledCategories = new ArrayList<>();
    private List<RunMeasurement> oldRuns = new ArrayList<>();
    private List<RunMeasurement> newRuns = new ArrayList<>();
    private VersionSummary oldSummary = new VersionSummary();
    private VersionSummary newSummary = new VersionSummary();
    private List<MetricComparison> comparisons = new ArrayList<>();
    private List<WorkAmplificationFinding> workAmplification = new ArrayList<>();
    private CorrectnessUnderStress correctness = new CorrectnessUnderStress();
    private List<RegressionFinding> regressions = new ArrayList<>();
    private List<AttributionFinding> attributions = new ArrayList<>();
    private List<String> limitations = new ArrayList<>();
    private List<String> unavailableMeasurements = new ArrayList<>();
    private List<String> recommendations = new ArrayList<>();
    private Map<String, Object> instrumentationOverhead = new LinkedHashMap<>();

    public enum MeasurementCategory { HTTP, JVM_RESOURCES, DATABASE, DOWNSTREAM }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public OperationalVerdict getVerdict() { return verdict; }
    public void setVerdict(OperationalVerdict verdict) { this.verdict = verdict; }
    public String getVerdictReason() { return verdictReason; }
    public void setVerdictReason(String verdictReason) { this.verdictReason = verdictReason; }
    public WorkloadConfig getWorkloadConfig() { return workloadConfig; }
    public void setWorkloadConfig(WorkloadConfig workloadConfig) { this.workloadConfig = workloadConfig; }
    public EnvironmentInfo getEnvironment() { return environment; }
    public void setEnvironment(EnvironmentInfo environment) { this.environment = environment; }
    public List<MeasurementCategory> getEnabledCategories() { return enabledCategories; }
    public void setEnabledCategories(List<MeasurementCategory> enabledCategories) { this.enabledCategories = enabledCategories; }
    public List<RunMeasurement> getOldRuns() { return oldRuns; }
    public void setOldRuns(List<RunMeasurement> oldRuns) { this.oldRuns = oldRuns; }
    public List<RunMeasurement> getNewRuns() { return newRuns; }
    public void setNewRuns(List<RunMeasurement> newRuns) { this.newRuns = newRuns; }
    public VersionSummary getOldSummary() { return oldSummary; }
    public void setOldSummary(VersionSummary oldSummary) { this.oldSummary = oldSummary; }
    public VersionSummary getNewSummary() { return newSummary; }
    public void setNewSummary(VersionSummary newSummary) { this.newSummary = newSummary; }
    public List<MetricComparison> getComparisons() { return comparisons; }
    public void setComparisons(List<MetricComparison> comparisons) { this.comparisons = comparisons; }
    public List<WorkAmplificationFinding> getWorkAmplification() { return workAmplification; }
    public void setWorkAmplification(List<WorkAmplificationFinding> workAmplification) { this.workAmplification = workAmplification; }
    public CorrectnessUnderStress getCorrectness() { return correctness; }
    public void setCorrectness(CorrectnessUnderStress correctness) { this.correctness = correctness; }
    public List<RegressionFinding> getRegressions() { return regressions; }
    public void setRegressions(List<RegressionFinding> regressions) { this.regressions = regressions; }
    public List<AttributionFinding> getAttributions() { return attributions; }
    public void setAttributions(List<AttributionFinding> attributions) { this.attributions = attributions; }
    public List<String> getLimitations() { return limitations; }
    public void setLimitations(List<String> limitations) { this.limitations = limitations; }
    public List<String> getUnavailableMeasurements() { return unavailableMeasurements; }
    public void setUnavailableMeasurements(List<String> unavailableMeasurements) { this.unavailableMeasurements = unavailableMeasurements; }
    public List<String> getRecommendations() { return recommendations; }
    public void setRecommendations(List<String> recommendations) { this.recommendations = recommendations; }
    public Map<String, Object> getInstrumentationOverhead() { return instrumentationOverhead; }
    public void setInstrumentationOverhead(Map<String, Object> instrumentationOverhead) { this.instrumentationOverhead = instrumentationOverhead; }

    public static final class WorkloadConfig {
        private int concurrency = 4;
        private int requestRatePerSecond = 0; // 0 = unthrottled
        private int warmupSeconds = 5;
        private int measurementSeconds = 15;
        private int repetitions = 1;
        private int timeoutSeconds = 30;
        private List<ScenarioWorkload> scenarios = new ArrayList<>();
        private Map<String, Double> thresholds = new LinkedHashMap<>();

        public int getConcurrency() { return concurrency; }
        public void setConcurrency(int concurrency) { this.concurrency = concurrency; }
        public int getRequestRatePerSecond() { return requestRatePerSecond; }
        public void setRequestRatePerSecond(int requestRatePerSecond) { this.requestRatePerSecond = requestRatePerSecond; }
        public int getWarmupSeconds() { return warmupSeconds; }
        public void setWarmupSeconds(int warmupSeconds) { this.warmupSeconds = warmupSeconds; }
        public int getMeasurementSeconds() { return measurementSeconds; }
        public void setMeasurementSeconds(int measurementSeconds) { this.measurementSeconds = measurementSeconds; }
        public int getRepetitions() { return repetitions; }
        public void setRepetitions(int repetitions) { this.repetitions = repetitions; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
        public List<ScenarioWorkload> getScenarios() { return scenarios; }
        public void setScenarios(List<ScenarioWorkload> scenarios) { this.scenarios = scenarios; }
        public Map<String, Double> getThresholds() { return thresholds; }
        public void setThresholds(Map<String, Double> thresholds) { this.thresholds = thresholds; }
    }

    public static final class ScenarioWorkload {
        private String name;
        private String scenarioFile;
        private int weight = 1;
        private String operationType = "BUSINESS";

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getScenarioFile() { return scenarioFile; }
        public void setScenarioFile(String scenarioFile) { this.scenarioFile = scenarioFile; }
        public int getWeight() { return weight; }
        public void setWeight(int weight) { this.weight = weight; }
        public String getOperationType() { return operationType; }
        public void setOperationType(String operationType) { this.operationType = operationType; }
    }

    public static final class EnvironmentInfo {
        private String os;
        private String javaVersion;
        private int availableProcessors;
        private long maxMemoryBytes;
        private String postgresImage;
        private String oldJavaExecutable;
        private String newJavaExecutable;
        private Map<String, String> details = new LinkedHashMap<>();

        public String getOs() { return os; }
        public void setOs(String os) { this.os = os; }
        public String getJavaVersion() { return javaVersion; }
        public void setJavaVersion(String javaVersion) { this.javaVersion = javaVersion; }
        public int getAvailableProcessors() { return availableProcessors; }
        public void setAvailableProcessors(int availableProcessors) { this.availableProcessors = availableProcessors; }
        public long getMaxMemoryBytes() { return maxMemoryBytes; }
        public void setMaxMemoryBytes(long maxMemoryBytes) { this.maxMemoryBytes = maxMemoryBytes; }
        public String getPostgresImage() { return postgresImage; }
        public void setPostgresImage(String postgresImage) { this.postgresImage = postgresImage; }
        public String getOldJavaExecutable() { return oldJavaExecutable; }
        public void setOldJavaExecutable(String oldJavaExecutable) { this.oldJavaExecutable = oldJavaExecutable; }
        public String getNewJavaExecutable() { return newJavaExecutable; }
        public void setNewJavaExecutable(String newJavaExecutable) { this.newJavaExecutable = newJavaExecutable; }
        public Map<String, String> getDetails() { return details; }
        public void setDetails(Map<String, String> details) { this.details = details; }
    }

    public static final class RunMeasurement {
        private int runIndex;
        private String version; // old/new
        private long startedAtEpochMs;
        private long finishedAtEpochMs;
        private long warmupRequests;
        private long measuredRequests;
        private long successfulOperations;
        private long failedOperations;
        private HttpMetrics http = new HttpMetrics();
        private ResourceMetrics resources = new ResourceMetrics();
        private DatabaseMetrics database = new DatabaseMetrics();
        private DownstreamMetrics downstream = new DownstreamMetrics();
        private List<String> notes = new ArrayList<>();

        public int getRunIndex() { return runIndex; }
        public void setRunIndex(int runIndex) { this.runIndex = runIndex; }
        public String getVersion() { return version; }
        public void setVersion(String version) { this.version = version; }
        public long getStartedAtEpochMs() { return startedAtEpochMs; }
        public void setStartedAtEpochMs(long startedAtEpochMs) { this.startedAtEpochMs = startedAtEpochMs; }
        public long getFinishedAtEpochMs() { return finishedAtEpochMs; }
        public void setFinishedAtEpochMs(long finishedAtEpochMs) { this.finishedAtEpochMs = finishedAtEpochMs; }
        public long getWarmupRequests() { return warmupRequests; }
        public void setWarmupRequests(long warmupRequests) { this.warmupRequests = warmupRequests; }
        public long getMeasuredRequests() { return measuredRequests; }
        public void setMeasuredRequests(long measuredRequests) { this.measuredRequests = measuredRequests; }
        public long getSuccessfulOperations() { return successfulOperations; }
        public void setSuccessfulOperations(long successfulOperations) { this.successfulOperations = successfulOperations; }
        public long getFailedOperations() { return failedOperations; }
        public void setFailedOperations(long failedOperations) { this.failedOperations = failedOperations; }
        public HttpMetrics getHttp() { return http; }
        public void setHttp(HttpMetrics http) { this.http = http; }
        public ResourceMetrics getResources() { return resources; }
        public void setResources(ResourceMetrics resources) { this.resources = resources; }
        public DatabaseMetrics getDatabase() { return database; }
        public void setDatabase(DatabaseMetrics database) { this.database = database; }
        public DownstreamMetrics getDownstream() { return downstream; }
        public void setDownstream(DownstreamMetrics downstream) { this.downstream = downstream; }
        public List<String> getNotes() { return notes; }
        public void setNotes(List<String> notes) { this.notes = notes; }
    }

    public static final class HttpMetrics {
        private Double throughputPerSecond;
        private Double p50LatencyMs;
        private Double p95LatencyMs;
        private Double p99LatencyMs;
        private Double meanLatencyMs;
        private Double maxLatencyMs;
        private long successCount;
        private long errorCount;
        private Double errorRate;
        private String status = "AVAILABLE";
        private String detail;

        public Double getThroughputPerSecond() { return throughputPerSecond; }
        public void setThroughputPerSecond(Double throughputPerSecond) { this.throughputPerSecond = throughputPerSecond; }
        public Double getP50LatencyMs() { return p50LatencyMs; }
        public void setP50LatencyMs(Double p50LatencyMs) { this.p50LatencyMs = p50LatencyMs; }
        public Double getP95LatencyMs() { return p95LatencyMs; }
        public void setP95LatencyMs(Double p95LatencyMs) { this.p95LatencyMs = p95LatencyMs; }
        public Double getP99LatencyMs() { return p99LatencyMs; }
        public void setP99LatencyMs(Double p99LatencyMs) { this.p99LatencyMs = p99LatencyMs; }
        public Double getMeanLatencyMs() { return meanLatencyMs; }
        public void setMeanLatencyMs(Double meanLatencyMs) { this.meanLatencyMs = meanLatencyMs; }
        public Double getMaxLatencyMs() { return maxLatencyMs; }
        public void setMaxLatencyMs(Double maxLatencyMs) { this.maxLatencyMs = maxLatencyMs; }
        public long getSuccessCount() { return successCount; }
        public void setSuccessCount(long successCount) { this.successCount = successCount; }
        public long getErrorCount() { return errorCount; }
        public void setErrorCount(long errorCount) { this.errorCount = errorCount; }
        public Double getErrorRate() { return errorRate; }
        public void setErrorRate(Double errorRate) { this.errorRate = errorRate; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
    }

    public static final class ResourceMetrics {
        private Double processCpuPercent;
        private Double systemCpuPercent;
        private Double heapUsedBytes;
        private Double heapMaxBytes;
        private Double nonHeapUsedBytes;
        private Double gcPauseMsTotal;
        private Double gcPauseCount;
        private Double liveThreads;
        private Double peakThreads;
        private Double threadPoolActive;
        private Double threadPoolSaturation;
        private Double memoryGrowthBytesPerMinute;
        private String status = "UNAVAILABLE";
        private String detail;
        private Map<String, Double> raw = new LinkedHashMap<>();

        public Double getProcessCpuPercent() { return processCpuPercent; }
        public void setProcessCpuPercent(Double processCpuPercent) { this.processCpuPercent = processCpuPercent; }
        public Double getSystemCpuPercent() { return systemCpuPercent; }
        public void setSystemCpuPercent(Double systemCpuPercent) { this.systemCpuPercent = systemCpuPercent; }
        public Double getHeapUsedBytes() { return heapUsedBytes; }
        public void setHeapUsedBytes(Double heapUsedBytes) { this.heapUsedBytes = heapUsedBytes; }
        public Double getHeapMaxBytes() { return heapMaxBytes; }
        public void setHeapMaxBytes(Double heapMaxBytes) { this.heapMaxBytes = heapMaxBytes; }
        public Double getNonHeapUsedBytes() { return nonHeapUsedBytes; }
        public void setNonHeapUsedBytes(Double nonHeapUsedBytes) { this.nonHeapUsedBytes = nonHeapUsedBytes; }
        public Double getGcPauseMsTotal() { return gcPauseMsTotal; }
        public void setGcPauseMsTotal(Double gcPauseMsTotal) { this.gcPauseMsTotal = gcPauseMsTotal; }
        public Double getGcPauseCount() { return gcPauseCount; }
        public void setGcPauseCount(Double gcPauseCount) { this.gcPauseCount = gcPauseCount; }
        public Double getLiveThreads() { return liveThreads; }
        public void setLiveThreads(Double liveThreads) { this.liveThreads = liveThreads; }
        public Double getPeakThreads() { return peakThreads; }
        public void setPeakThreads(Double peakThreads) { this.peakThreads = peakThreads; }
        public Double getThreadPoolActive() { return threadPoolActive; }
        public void setThreadPoolActive(Double threadPoolActive) { this.threadPoolActive = threadPoolActive; }
        public Double getThreadPoolSaturation() { return threadPoolSaturation; }
        public void setThreadPoolSaturation(Double threadPoolSaturation) { this.threadPoolSaturation = threadPoolSaturation; }
        public Double getMemoryGrowthBytesPerMinute() { return memoryGrowthBytesPerMinute; }
        public void setMemoryGrowthBytesPerMinute(Double memoryGrowthBytesPerMinute) { this.memoryGrowthBytesPerMinute = memoryGrowthBytesPerMinute; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
        public Map<String, Double> getRaw() { return raw; }
        public void setRaw(Map<String, Double> raw) { this.raw = raw; }
    }

    public static final class DatabaseMetrics {
        private Double sqlStatementsTotal;
        private Double sqlStatementsPerSuccessfulOperation;
        private Double connectionPoolActive;
        private Double connectionPoolMax;
        private Double connectionPoolUsage;
        private Double connectionAcquireWaitMsTotal;
        private Double connectionAcquireWaitMsPerOp;
        private Double dbErrors;
        private Double transactionsCommitted;
        private Double transactionsRolledBack;
        private Double transactionDurationMsTotal;
        private Double transactionDurationMsPerOp;
        private String status = "UNAVAILABLE";
        private String detail;
        private Map<String, Double> raw = new LinkedHashMap<>();

        public Double getSqlStatementsTotal() { return sqlStatementsTotal; }
        public void setSqlStatementsTotal(Double sqlStatementsTotal) { this.sqlStatementsTotal = sqlStatementsTotal; }
        public Double getSqlStatementsPerSuccessfulOperation() { return sqlStatementsPerSuccessfulOperation; }
        public void setSqlStatementsPerSuccessfulOperation(Double sqlStatementsPerSuccessfulOperation) { this.sqlStatementsPerSuccessfulOperation = sqlStatementsPerSuccessfulOperation; }
        public Double getConnectionPoolActive() { return connectionPoolActive; }
        public void setConnectionPoolActive(Double connectionPoolActive) { this.connectionPoolActive = connectionPoolActive; }
        public Double getConnectionPoolMax() { return connectionPoolMax; }
        public void setConnectionPoolMax(Double connectionPoolMax) { this.connectionPoolMax = connectionPoolMax; }
        public Double getConnectionPoolUsage() { return connectionPoolUsage; }
        public void setConnectionPoolUsage(Double connectionPoolUsage) { this.connectionPoolUsage = connectionPoolUsage; }
        public Double getConnectionAcquireWaitMsTotal() { return connectionAcquireWaitMsTotal; }
        public void setConnectionAcquireWaitMsTotal(Double connectionAcquireWaitMsTotal) { this.connectionAcquireWaitMsTotal = connectionAcquireWaitMsTotal; }
        public Double getConnectionAcquireWaitMsPerOp() { return connectionAcquireWaitMsPerOp; }
        public void setConnectionAcquireWaitMsPerOp(Double connectionAcquireWaitMsPerOp) { this.connectionAcquireWaitMsPerOp = connectionAcquireWaitMsPerOp; }
        public Double getDbErrors() { return dbErrors; }
        public void setDbErrors(Double dbErrors) { this.dbErrors = dbErrors; }
        public Double getTransactionsCommitted() { return transactionsCommitted; }
        public void setTransactionsCommitted(Double transactionsCommitted) { this.transactionsCommitted = transactionsCommitted; }
        public Double getTransactionsRolledBack() { return transactionsRolledBack; }
        public void setTransactionsRolledBack(Double transactionsRolledBack) { this.transactionsRolledBack = transactionsRolledBack; }
        public Double getTransactionDurationMsTotal() { return transactionDurationMsTotal; }
        public void setTransactionDurationMsTotal(Double transactionDurationMsTotal) { this.transactionDurationMsTotal = transactionDurationMsTotal; }
        public Double getTransactionDurationMsPerOp() { return transactionDurationMsPerOp; }
        public void setTransactionDurationMsPerOp(Double transactionDurationMsPerOp) { this.transactionDurationMsPerOp = transactionDurationMsPerOp; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
        public Map<String, Double> getRaw() { return raw; }
        public void setRaw(Map<String, Double> raw) { this.raw = raw; }
    }

    public static final class DownstreamMetrics {
        private Double outboundCallsTotal;
        private Double outboundCallsPerSuccessfulOperation;
        private Double retriesTotal;
        private Double retriesPerSuccessfulOperation;
        private Double messagesPublishedTotal;
        private Double messagesPublishedPerSuccessfulOperation;
        private Double failedOrRepeatedOperations;
        private String status = "UNAVAILABLE";
        private String detail;
        private Map<String, Double> raw = new LinkedHashMap<>();

        public Double getOutboundCallsTotal() { return outboundCallsTotal; }
        public void setOutboundCallsTotal(Double outboundCallsTotal) { this.outboundCallsTotal = outboundCallsTotal; }
        public Double getOutboundCallsPerSuccessfulOperation() { return outboundCallsPerSuccessfulOperation; }
        public void setOutboundCallsPerSuccessfulOperation(Double outboundCallsPerSuccessfulOperation) { this.outboundCallsPerSuccessfulOperation = outboundCallsPerSuccessfulOperation; }
        public Double getRetriesTotal() { return retriesTotal; }
        public void setRetriesTotal(Double retriesTotal) { this.retriesTotal = retriesTotal; }
        public Double getRetriesPerSuccessfulOperation() { return retriesPerSuccessfulOperation; }
        public void setRetriesPerSuccessfulOperation(Double retriesPerSuccessfulOperation) { this.retriesPerSuccessfulOperation = retriesPerSuccessfulOperation; }
        public Double getMessagesPublishedTotal() { return messagesPublishedTotal; }
        public void setMessagesPublishedTotal(Double messagesPublishedTotal) { this.messagesPublishedTotal = messagesPublishedTotal; }
        public Double getMessagesPublishedPerSuccessfulOperation() { return messagesPublishedPerSuccessfulOperation; }
        public void setMessagesPublishedPerSuccessfulOperation(Double messagesPublishedPerSuccessfulOperation) { this.messagesPublishedPerSuccessfulOperation = messagesPublishedPerSuccessfulOperation; }
        public Double getFailedOrRepeatedOperations() { return failedOrRepeatedOperations; }
        public void setFailedOrRepeatedOperations(Double failedOrRepeatedOperations) { this.failedOrRepeatedOperations = failedOrRepeatedOperations; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
        public Map<String, Double> getRaw() { return raw; }
        public void setRaw(Map<String, Double> raw) { this.raw = raw; }
    }

    public static final class VersionSummary {
        private int runCount;
        private long totalMeasuredRequests;
        private long totalSuccessfulOperations;
        private long totalFailedOperations;
        private Double throughputPerSecond;
        private Double p50LatencyMs;
        private Double p95LatencyMs;
        private Double p99LatencyMs;
        private Double errorRate;
        private String confidence = "UNKNOWN";
        private Map<String, Double> aggregated = new LinkedHashMap<>();

        public int getRunCount() { return runCount; }
        public void setRunCount(int runCount) { this.runCount = runCount; }
        public long getTotalMeasuredRequests() { return totalMeasuredRequests; }
        public void setTotalMeasuredRequests(long totalMeasuredRequests) { this.totalMeasuredRequests = totalMeasuredRequests; }
        public long getTotalSuccessfulOperations() { return totalSuccessfulOperations; }
        public void setTotalSuccessfulOperations(long totalSuccessfulOperations) { this.totalSuccessfulOperations = totalSuccessfulOperations; }
        public long getTotalFailedOperations() { return totalFailedOperations; }
        public void setTotalFailedOperations(long totalFailedOperations) { this.totalFailedOperations = totalFailedOperations; }
        public Double getThroughputPerSecond() { return throughputPerSecond; }
        public void setThroughputPerSecond(Double throughputPerSecond) { this.throughputPerSecond = throughputPerSecond; }
        public Double getP50LatencyMs() { return p50LatencyMs; }
        public void setP50LatencyMs(Double p50LatencyMs) { this.p50LatencyMs = p50LatencyMs; }
        public Double getP95LatencyMs() { return p95LatencyMs; }
        public void setP95LatencyMs(Double p95LatencyMs) { this.p95LatencyMs = p95LatencyMs; }
        public Double getP99LatencyMs() { return p99LatencyMs; }
        public void setP99LatencyMs(Double p99LatencyMs) { this.p99LatencyMs = p99LatencyMs; }
        public Double getErrorRate() { return errorRate; }
        public void setErrorRate(Double errorRate) { this.errorRate = errorRate; }
        public String getConfidence() { return confidence; }
        public void setConfidence(String confidence) { this.confidence = confidence; }
        public Map<String, Double> getAggregated() { return aggregated; }
        public void setAggregated(Map<String, Double> aggregated) { this.aggregated = aggregated; }
    }

    public static final class MetricComparison {
        private String metric;
        private String category;
        private Double oldValue;
        private Double newValue;
        private Double absoluteDelta;
        private Double relativeDeltaPercent;
        private String unit;
        private String status; // COMPARED, UNAVAILABLE, INCONCLUSIVE
        private String detail;
        private Integer sampleSizeOld;
        private Integer sampleSizeNew;

        public String getMetric() { return metric; }
        public void setMetric(String metric) { this.metric = metric; }
        public String getCategory() { return category; }
        public void setCategory(String category) { this.category = category; }
        public Double getOldValue() { return oldValue; }
        public void setOldValue(Double oldValue) { this.oldValue = oldValue; }
        public Double getNewValue() { return newValue; }
        public void setNewValue(Double newValue) { this.newValue = newValue; }
        public Double getAbsoluteDelta() { return absoluteDelta; }
        public void setAbsoluteDelta(Double absoluteDelta) { this.absoluteDelta = absoluteDelta; }
        public Double getRelativeDeltaPercent() { return relativeDeltaPercent; }
        public void setRelativeDeltaPercent(Double relativeDeltaPercent) { this.relativeDeltaPercent = relativeDeltaPercent; }
        public String getUnit() { return unit; }
        public void setUnit(String unit) { this.unit = unit; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
        public Integer getSampleSizeOld() { return sampleSizeOld; }
        public void setSampleSizeOld(Integer sampleSizeOld) { this.sampleSizeOld = sampleSizeOld; }
        public Integer getSampleSizeNew() { return sampleSizeNew; }
        public void setSampleSizeNew(Integer sampleSizeNew) { this.sampleSizeNew = sampleSizeNew; }
    }

    public static final class WorkAmplificationFinding {
        private String metric;
        private Double oldPerOperation;
        private Double newPerOperation;
        private Double absoluteDelta;
        private Double relativeDeltaPercent;
        private String unit;
        private String status; // COMPARED, UNAVAILABLE, INCONCLUSIVE
        private long oldSuccessfulOperations;
        private long newSuccessfulOperations;
        private String confidence;
        private String detail;

        public String getMetric() { return metric; }
        public void setMetric(String metric) { this.metric = metric; }
        public Double getOldPerOperation() { return oldPerOperation; }
        public void setOldPerOperation(Double oldPerOperation) { this.oldPerOperation = oldPerOperation; }
        public Double getNewPerOperation() { return newPerOperation; }
        public void setNewPerOperation(Double newPerOperation) { this.newPerOperation = newPerOperation; }
        public Double getAbsoluteDelta() { return absoluteDelta; }
        public void setAbsoluteDelta(Double absoluteDelta) { this.absoluteDelta = absoluteDelta; }
        public Double getRelativeDeltaPercent() { return relativeDeltaPercent; }
        public void setRelativeDeltaPercent(Double relativeDeltaPercent) { this.relativeDeltaPercent = relativeDeltaPercent; }
        public String getUnit() { return unit; }
        public void setUnit(String unit) { this.unit = unit; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public long getOldSuccessfulOperations() { return oldSuccessfulOperations; }
        public void setOldSuccessfulOperations(long oldSuccessfulOperations) { this.oldSuccessfulOperations = oldSuccessfulOperations; }
        public long getNewSuccessfulOperations() { return newSuccessfulOperations; }
        public void setNewSuccessfulOperations(long newSuccessfulOperations) { this.newSuccessfulOperations = newSuccessfulOperations; }
        public String getConfidence() { return confidence; }
        public void setConfidence(String confidence) { this.confidence = confidence; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
    }

    public static final class CorrectnessUnderStress {
        private OperationalVerdict verdict = OperationalVerdict.UNAVAILABLE;
        private String detail;
        private List<CorrectnessCheck> checks = new ArrayList<>();

        public OperationalVerdict getVerdict() { return verdict; }
        public void setVerdict(OperationalVerdict verdict) { this.verdict = verdict; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
        public List<CorrectnessCheck> getChecks() { return checks; }
        public void setChecks(List<CorrectnessCheck> checks) { this.checks = checks; }
    }

    public static final class CorrectnessCheck {
        private String name;
        private String category; // DUPLICATE, LOST_UPDATE, BALANCE, RELATIONSHIP, FINAL_STATE, MESSAGE
        private OperationalVerdict verdict;
        private String detail;
        private String evidence;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getCategory() { return category; }
        public void setCategory(String category) { this.category = category; }
        public OperationalVerdict getVerdict() { return verdict; }
        public void setVerdict(OperationalVerdict verdict) { this.verdict = verdict; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
        public String getEvidence() { return evidence; }
        public void setEvidence(String evidence) { this.evidence = evidence; }
    }

    public static final class RegressionFinding {
        private OperationalRegressionType type;
        private OperationalVerdict verdict;
        private String metric;
        private Double oldValue;
        private Double newValue;
        private Double threshold;
        private String detail;
        private String confidence;
        private List<String> evidence = new ArrayList<>();

        public OperationalRegressionType getType() { return type; }
        public void setType(OperationalRegressionType type) { this.type = type; }
        public OperationalVerdict getVerdict() { return verdict; }
        public void setVerdict(OperationalVerdict verdict) { this.verdict = verdict; }
        public String getMetric() { return metric; }
        public void setMetric(String metric) { this.metric = metric; }
        public Double getOldValue() { return oldValue; }
        public void setOldValue(Double oldValue) { this.oldValue = oldValue; }
        public Double getNewValue() { return newValue; }
        public void setNewValue(Double newValue) { this.newValue = newValue; }
        public Double getThreshold() { return threshold; }
        public void setThreshold(Double threshold) { this.threshold = threshold; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
        public String getConfidence() { return confidence; }
        public void setConfidence(String confidence) { this.confidence = confidence; }
        public List<String> getEvidence() { return evidence; }
        public void setEvidence(List<String> evidence) { this.evidence = evidence; }
    }

    public static final class AttributionFinding {
        private OperationalRegressionType regressionType;
        private AttributionClassification classification;
        private String changeId;
        private String changeType;
        private String changePath;
        private String changeDetail;
        private String rationale;
        private String uncertainty;
        private List<String> evidence = new ArrayList<>();

        public OperationalRegressionType getRegressionType() { return regressionType; }
        public void setRegressionType(OperationalRegressionType regressionType) { this.regressionType = regressionType; }
        public AttributionClassification getClassification() { return classification; }
        public void setClassification(AttributionClassification classification) { this.classification = classification; }
        public String getChangeId() { return changeId; }
        public void setChangeId(String changeId) { this.changeId = changeId; }
        public String getChangeType() { return changeType; }
        public void setChangeType(String changeType) { this.changeType = changeType; }
        public String getChangePath() { return changePath; }
        public void setChangePath(String changePath) { this.changePath = changePath; }
        public String getChangeDetail() { return changeDetail; }
        public void setChangeDetail(String changeDetail) { this.changeDetail = changeDetail; }
        public String getRationale() { return rationale; }
        public void setRationale(String rationale) { this.rationale = rationale; }
        public String getUncertainty() { return uncertainty; }
        public void setUncertainty(String uncertainty) { this.uncertainty = uncertainty; }
        public List<String> getEvidence() { return evidence; }
        public void setEvidence(List<String> evidence) { this.evidence = evidence; }
    }
}
