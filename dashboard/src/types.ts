export type RunStatus = 'queued' | 'running' | 'completed' | 'failed' | 'cancelled';

export interface VersionInfo {
  role?: string;
  sourcePath?: string;
  javaExecutable?: string;
  jarPath?: string;
  buildLog?: string;
}

export interface Difference {
  id?: string;
  scenario?: string;
  step?: string;
  category?: string;
  path?: string;
  detail?: string;
  oldValue?: string;
  newValue?: string;
  severity?: string;
}

export interface DbDifference {
  id?: string;
  scenario?: string;
  table?: string;
  primaryKey?: string;
  column?: string;
  category?: string;
  detail?: string;
  oldValue?: string;
  newValue?: string;
  severity?: string;
}

export interface IgnoredEvidence {
  rule?: string;
  path?: string;
  reason?: string;
  oldValue?: string;
  newValue?: string;
}

export interface RecordedExchange {
  stepName?: string;
  method?: string;
  path?: string;
  requestHeaders?: Record<string, unknown>;
  requestBody?: string;
  status?: number;
  responseHeaders?: Record<string, unknown>;
  responseBody?: string;
  durationMs?: number;
}

export interface StepResult {
  name?: string;
  oldExchange?: RecordedExchange;
  newExchange?: RecordedExchange;
  differences?: Difference[];
  ignored?: IgnoredEvidence[];
}

export interface ScenarioResult {
  name?: string;
  description?: string;
  steps?: StepResult[];
  differences?: Difference[];
  ignored?: IgnoredEvidence[];
}

export interface ScenarioDatabaseResult {
  scenarioName?: string;
  oldSnapshot?: unknown;
  newSnapshot?: unknown;
  differences?: DbDifference[];
  ignored?: IgnoredEvidence[];
}

export interface FinalAssessment {
  migrationExecution?: string;
  schemaCompatibility?: string;
  dataPreservation?: string;
  applicationBehaviour?: string;
  businessCorrectness?: string;
  overallUpgradeVerdict?: string;
  summary?: string;
}

export interface CoveragePhase { phase?: string; status?: string; detail?: string; }
export interface CoverageEndpoint { method?: string; path?: string; hitCount?: number; scenarios?: string[]; }
export interface CoverageTable { table?: string; columnsObserved?: string[]; maxRowsObservedOld?: number; maxRowsObservedNew?: number; }
export interface CoverageReport {
  phases?: CoveragePhase[];
  scenarios?: { totalExecuted?: number; withHttpDifferences?: number; withDatabaseDifferences?: number; adversarial?: number; scenarioNames?: string[] };
  endpoints?: CoverageEndpoint[];
  database?: { snapshotAllTables?: boolean; tablesObserved?: number; totalRowsObservedOld?: number; totalRowsObservedNew?: number; tables?: CoverageTable[] };
  invariants?: { total?: number; passed?: number; failed?: number; inconclusive?: number };
  notes?: string[];
}

export interface RunReport {
  runId?: string;
  startedAt?: string;
  finishedAt?: string;
  oldVersion?: VersionInfo;
  newVersion?: VersionInfo;
  postgresImage?: string;
  databaseScripts?: string[];
  normalizationRules?: string[];
  scenarios?: ScenarioResult[];
  differences?: Difference[];
  ignoredDifferences?: IgnoredEvidence[];
  databaseNormalizationRules?: string[];
  databaseResults?: ScenarioDatabaseResult[];
  summary?: {
    scenariosExecuted?: number;
    stepsExecuted?: number;
    differenceCount?: number;
    regressionDetected?: boolean;
  };
  limitations?: string[];
  migrationAware?: boolean;
  migrationExecution?: any;
  schemaEvolution?: any;
  dataPreservation?: any;
  invariantResults?: any[];
  sqlEvidence?: any[];
  finalAssessment?: FinalAssessment;
  impactEvidencePack?: any;
  stateCompatibility?: any;
  operationalResilience?: any;
  coverage?: CoverageReport;
  capabilities?: { capabilities?: { name?: string; status?: string; detail?: string }[] };
}

export interface ReportListItem {
  runId: string;
  reportPath: string;
  htmlPath?: string | null;
  mtime: string;
  size: number;
  summary?: RunReport['summary'] | null;
  startedAt?: string | null;
  finishedAt?: string | null;
  oldSource?: string | null;
  newSource?: string | null;
}

export interface Settings {
  workspaceRoot: string;
  reportsDir: string;
  engineJar: string;
  defaultOldJava: string;
  defaultNewJava: string;
  approvedRoots: string[];
}

export interface BrowseEntry { name: string; path: string; isDirectory: boolean; }
export interface BrowseResponse { path: string; parent: string | null; entries: BrowseEntry[]; approvedRoots: string[]; }

export interface ProjectValidation {
  exists: boolean;
  valid: boolean;
  path: string;
  projectName?: string;
  buildTool?: string;
  hasPom?: boolean;
  hasGradle?: boolean;
  javaHint?: string;
}

export interface RunRecord {
  id: string;
  status: RunStatus;
  startedAt: string;
  finishedAt?: string;
  command: string[];
  cwd: string;
  logs: string[];
  exitCode?: number | null;
  error?: string;
  reportRunId?: string;
  reportDir?: string;
}
