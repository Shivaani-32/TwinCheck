import express from 'express';
import fs from 'node:fs';
import fsp from 'node:fs/promises';
import path from 'node:path';
import os from 'node:os';
import { spawn, type ChildProcessByStdio } from 'node:child_process';
import type { Readable } from 'node:stream';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const app = express();
app.use(express.json({ limit: '2mb' }));

const PORT = Number(process.env.TWINCHECK_DASHBOARD_PORT || 4310);
const HOST = '127.0.0.1';
const WORKSPACE_ROOT = path.resolve(process.env.TWINCHECK_WORKSPACE || path.resolve(__dirname, '..', '..'));
const SETTINGS_PATH = path.join(path.resolve(__dirname, '..'), '.dashboard-settings.json');

type Settings = {
  workspaceRoot: string;
  reportsDir: string;
  engineJar: string;
  defaultOldJava: string;
  defaultNewJava: string;
  approvedRoots: string[];
};

type RunStatus = 'queued' | 'running' | 'completed' | 'failed' | 'cancelled';

type RunRecord = {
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
};

const runs = new Map<string, RunRecord>();
const processes = new Map<string, ChildProcessByStdio<null, Readable, Readable>>();

function defaultSettings(): Settings {
  return {
    workspaceRoot: WORKSPACE_ROOT,
    reportsDir: path.join(WORKSPACE_ROOT, 'reports'),
    engineJar: path.join(WORKSPACE_ROOT, 'twincheck', 'target', 'twincheck.jar'),
    defaultOldJava: process.env.TWINCHECK_OLD_JAVA || '',
    defaultNewJava: process.env.TWINCHECK_NEW_JAVA || process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME as string, 'bin', 'java') : '',
    approvedRoots: [WORKSPACE_ROOT, os.homedir()],
  };
}

async function loadSettings(): Promise<Settings> {
  const base = defaultSettings();
  try {
    const raw = await fsp.readFile(SETTINGS_PATH, 'utf8');
    const parsed = JSON.parse(raw) as Partial<Settings>;
    const merged: Settings = {
      ...base,
      ...parsed,
      approvedRoots: Array.isArray(parsed.approvedRoots) && parsed.approvedRoots.length
        ? parsed.approvedRoots.map((p) => path.resolve(String(p)))
        : base.approvedRoots,
    };
    merged.workspaceRoot = path.resolve(merged.workspaceRoot || base.workspaceRoot);
    merged.reportsDir = path.resolve(merged.reportsDir || base.reportsDir);
    merged.engineJar = path.resolve(merged.engineJar || base.engineJar);
    return merged;
  } catch {
    return base;
  }
}

async function saveSettings(next: Settings): Promise<Settings> {
  const clean: Settings = {
    workspaceRoot: path.resolve(next.workspaceRoot),
    reportsDir: path.resolve(next.reportsDir),
    engineJar: path.resolve(next.engineJar),
    defaultOldJava: String(next.defaultOldJava || ''),
    defaultNewJava: String(next.defaultNewJava || ''),
    approvedRoots: (next.approvedRoots || []).map((p) => path.resolve(String(p))).filter(Boolean),
  };
  if (!clean.approvedRoots.length) clean.approvedRoots = [clean.workspaceRoot];
  await fsp.writeFile(SETTINGS_PATH, JSON.stringify(clean, null, 2), 'utf8');
  return clean;
}

function isWithinRoots(target: string, roots: string[]): boolean {
  const resolved = path.resolve(target);
  return roots.some((root) => {
    const r = path.resolve(root);
    return resolved === r || resolved.startsWith(r + path.sep);
  });
}

async function realExisting(p: string): Promise<string | null> {
  try {
    return await fsp.realpath(p);
  } catch {
    return null;
  }
}

function redact(text: string): string {
  return String(text)
    .replace(/(authorization\s*:\s*bearer\s+)[^\s"',]+/ig, '$1[REDACTED]')
    .replace(/(api[_-]?key\s*[=:]\s*)[^\s"',]+/ig, '$1[REDACTED]')
    .replace(/(password\s*[=:]\s*)[^\s"',]+/ig, '$1[REDACTED]')
    .replace(/(secret\s*[=:]\s*)[^\s"',]+/ig, '$1[REDACTED]')
    .replace(/(token\s*[=:]\s*)[^\s"',]+/ig, '$1[REDACTED]');
}

function pushLog(run: RunRecord, chunk: string) {
  const lines = redact(chunk).split(/\r?\n/).filter((l) => l.length > 0);
  for (const line of lines) {
    run.logs.push(line);
    if (run.logs.length > 4000) run.logs.splice(0, run.logs.length - 4000);
  }
}

function safeName(name: string): string | null {
  if (!name || name.includes('..') || name.includes('/') || name.includes('\\')) return null;
  if (!/^[A-Za-z0-9._-]+$/.test(name)) return null;
  return name;
}

async function detectProjectInfo(dir: string) {
  const abs = path.resolve(dir);
  const exists = fs.existsSync(abs) && fs.statSync(abs).isDirectory();
  if (!exists) return { exists: false, valid: false, path: abs };
  const entries = await fsp.readdir(abs).catch(() => [] as string[]);
  const hasPom = entries.includes('pom.xml');
  const hasGradle = entries.includes('build.gradle') || entries.includes('build.gradle.kts');
  const hasMvnw = entries.includes('mvnw');
  const hasGradlew = entries.includes('gradlew');
  let projectName = path.basename(abs);
  let buildTool = hasPom ? 'Maven' : hasGradle ? 'Gradle' : 'Unknown';
  let javaHint: string | undefined;
  if (hasPom) {
    try {
      const pom = await fsp.readFile(path.join(abs, 'pom.xml'), 'utf8');
      const artifact = pom.match(/<artifactId>\s*([^<]+)\s*<\/artifactId>/);
      if (artifact) projectName = artifact[1].trim();
      const javaVersion = pom.match(/<java.version>\s*([^<]+)\s*<\/java.version>/) || pom.match(/<maven.compiler.release>\s*([^<]+)\s*<\/maven.compiler.release>/);
      if (javaVersion) javaHint = javaVersion[1].trim();
    } catch {}
  }
  return {
    exists: true,
    valid: hasPom || hasGradle,
    path: abs,
    projectName,
    buildTool,
    hasPom,
    hasGradle,
    hasMvnw,
    hasGradlew,
    javaHint,
  };
}

app.get('/api/health', async (_req, res) => {
  const settings = await loadSettings();
  res.json({ ok: true, host: HOST, workspaceRoot: settings.workspaceRoot });
});

app.get('/api/settings', async (_req, res) => {
  const settings = await loadSettings();
  res.json(settings);
});

app.put('/api/settings', async (req, res) => {
  try {
    const current = await loadSettings();
    const body = req.body || {};
    const next = await saveSettings({
      ...current,
      workspaceRoot: typeof body.workspaceRoot === 'string' && body.workspaceRoot ? body.workspaceRoot : current.workspaceRoot,
      reportsDir: typeof body.reportsDir === 'string' && body.reportsDir ? body.reportsDir : current.reportsDir,
      engineJar: typeof body.engineJar === 'string' && body.engineJar ? body.engineJar : current.engineJar,
      defaultOldJava: typeof body.defaultOldJava === 'string' ? body.defaultOldJava : current.defaultOldJava,
      defaultNewJava: typeof body.defaultNewJava === 'string' ? body.defaultNewJava : current.defaultNewJava,
      approvedRoots: Array.isArray(body.approvedRoots) ? body.approvedRoots.filter((r: unknown) => typeof r === 'string') : current.approvedRoots,
    });
    res.json(next);
  } catch (e: any) {
    res.status(400).json({ error: e?.message || 'Invalid settings' });
  }
});

app.post('/api/browse', async (req, res) => {
  try {
    const settings = await loadSettings();
    const requested = typeof req.body?.path === 'string' && req.body.path ? req.body.path : settings.workspaceRoot;
    const resolved = path.resolve(requested);
    if (!isWithinRoots(resolved, settings.approvedRoots)) {
      return res.status(403).json({ error: 'Path is outside approved roots', approvedRoots: settings.approvedRoots });
    }
    const real = await realExisting(resolved);
    if (!real) return res.status(404).json({ error: 'Path not found' });
    if (!isWithinRoots(real, settings.approvedRoots)) {
      return res.status(403).json({ error: 'Path resolves outside approved roots' });
    }
    const stat = await fsp.stat(real);
    if (!stat.isDirectory()) return res.status(400).json({ error: 'Path is not a directory' });
    const entries = await fsp.readdir(real, { withFileTypes: true });
    const dirs = entries
      .filter((e) => e.isDirectory() && !e.name.startsWith('.git'))
      .map((e) => ({
        name: e.name,
        path: path.join(real, e.name),
        isDirectory: true,
      }))
      .sort((a, b) => a.name.localeCompare(b.name));
    const parent = path.dirname(real);
    const parentAllowed = isWithinRoots(parent, settings.approvedRoots) && parent !== real;
    res.json({ path: real, parent: parentAllowed ? parent : null, entries: dirs, approvedRoots: settings.approvedRoots });
  } catch (e: any) {
    res.status(500).json({ error: e?.message || 'Browse failed' });
  }
});

app.post('/api/validate-project', async (req, res) => {
  try {
    const p = typeof req.body?.path === 'string' ? req.body.path : '';
    if (!p) return res.status(400).json({ error: 'path is required' });
    const abs = path.resolve(p);
    const real = await realExisting(abs);
    if (!real) return res.json({ exists: false, valid: false, path: abs });
    const info = await detectProjectInfo(real);
    res.json(info);
  } catch (e: any) {
    res.status(500).json({ error: e?.message || 'Validation failed' });
  }
});

app.get('/api/reports', async (_req, res) => {
  try {
    const settings = await loadSettings();
    const dir = settings.reportsDir;
    if (!fs.existsSync(dir)) return res.json({ reports: [] });
    const entries = await fsp.readdir(dir, { withFileTypes: true });
    const reports = [];
    for (const e of entries) {
      if (!e.isDirectory()) continue;
      const runId = e.name;
      const reportPath = path.join(dir, runId, 'report.json');
      if (!fs.existsSync(reportPath)) continue;
      try {
        const stat = await fsp.stat(reportPath);
        let summary: any = null;
        let startedAt: string | null = null;
        let finishedAt: string | null = null;
        let oldSource: string | null = null;
        let newSource: string | null = null;
        try {
          const raw = await fsp.readFile(reportPath, 'utf8');
          const parsed = JSON.parse(raw);
          summary = parsed.summary || null;
          startedAt = parsed.startedAt || null;
          finishedAt = parsed.finishedAt || null;
          oldSource = parsed.oldVersion?.sourcePath || null;
          newSource = parsed.newVersion?.sourcePath || null;
        } catch {}
        reports.push({
          runId,
          reportPath,
          htmlPath: fs.existsSync(path.join(dir, runId, 'report.html')) ? path.join(dir, runId, 'report.html') : null,
          mtime: stat.mtime.toISOString(),
          size: stat.size,
          summary,
          startedAt,
          finishedAt,
          oldSource,
          newSource,
        });
      } catch {}
    }
    reports.sort((a, b) => (b.startedAt || b.mtime).localeCompare(a.startedAt || a.mtime));
    res.json({ reports, reportsDir: dir });
  } catch (e: any) {
    res.status(500).json({ error: e?.message || 'Failed to list reports' });
  }
});

app.get('/api/reports/:runId', async (req, res) => {
  try {
    const runId = safeName(req.params.runId);
    if (!runId) return res.status(400).json({ error: 'Invalid runId' });
    const settings = await loadSettings();
    const reportPath = path.join(settings.reportsDir, runId, 'report.json');
    const real = await realExisting(reportPath);
    if (!real || !isWithinRoots(real, [settings.reportsDir])) return res.status(404).json({ error: 'Report not found' });
    const raw = await fsp.readFile(real, 'utf8');
    res.setHeader('Content-Type', 'application/json');
    res.send(raw);
  } catch (e: any) {
    res.status(500).json({ error: e?.message || 'Failed to read report' });
  }
});

app.get('/api/reports/:runId/file/:name', async (req, res) => {
  try {
    const runId = safeName(req.params.runId);
    const name = safeName(req.params.name);
    if (!runId || !name) return res.status(400).json({ error: 'Invalid path' });
    const allowed = new Set(['report.html', 'report.json']);
    if (!allowed.has(name)) return res.status(404).json({ error: 'File not allowed' });
    const settings = await loadSettings();
    const filePath = path.join(settings.reportsDir, runId, name);
    const real = await realExisting(filePath);
    if (!real || !isWithinRoots(real, [settings.reportsDir])) return res.status(404).json({ error: 'Not found' });
    if (name.endsWith('.html')) res.setHeader('Content-Type', 'text/html; charset=utf-8');
    if (name.endsWith('.json')) res.setHeader('Content-Type', 'application/json; charset=utf-8');
    res.send(await fsp.readFile(real));
  } catch (e: any) {
    res.status(500).json({ error: e?.message || 'Failed to read file' });
  }
});

app.get('/api/reports/:runId/logs', async (req, res) => {
  try {
    const runId = safeName(req.params.runId);
    if (!runId) return res.status(400).json({ error: 'Invalid runId' });
    const settings = await loadSettings();
    const logsDir = path.join(settings.reportsDir, runId, 'logs');
    if (!fs.existsSync(logsDir)) return res.json({ logs: [] });
    const entries = await fsp.readdir(logsDir, { withFileTypes: true });
    const logs = [];
    for (const e of entries) {
      if (!e.isFile()) continue;
      const name = safeName(e.name);
      if (!name) continue;
      const p = path.join(logsDir, name);
      const stat = await fsp.stat(p);
      logs.push({ name, size: stat.size, mtime: stat.mtime.toISOString() });
    }
    logs.sort((a, b) => a.name.localeCompare(b.name));
    res.json({ logs });
  } catch (e: any) {
    res.status(500).json({ error: e?.message || 'Failed to list logs' });
  }
});

app.get('/api/reports/:runId/logs/:name', async (req, res) => {
  try {
    const runId = safeName(req.params.runId);
    const name = safeName(req.params.name);
    if (!runId || !name) return res.status(400).json({ error: 'Invalid path' });
    const settings = await loadSettings();
    const filePath = path.join(settings.reportsDir, runId, 'logs', name);
    const real = await realExisting(filePath);
    if (!real || !isWithinRoots(real, [settings.reportsDir])) return res.status(404).json({ error: 'Not found' });
    const raw = await fsp.readFile(real, 'utf8');
    res.setHeader('Content-Type', 'text/plain; charset=utf-8');
    res.send(redact(raw));
  } catch (e: any) {
    res.status(500).json({ error: e?.message || 'Failed to read log' });
  }
});

type RunBody = {
  oldPath?: string;
  newPath?: string;
  scenarios?: string;
  configPath?: string;
  oldJava?: string;
  newJava?: string;
  skipBuild?: boolean;
  reportDir?: string;
  adversarial?: boolean;
  adversarialConcurrency?: number;
  adversarialIterations?: number;
  migrationAware?: boolean;
  migrationScripts?: string;
  migrationScriptsDir?: string;
  impactAnalysis?: boolean;
  redisEnabled?: boolean;
  redisImage?: string;
  redisTtlToleranceSeconds?: number;
  stateCompatibilityScenarios?: string;
  redisRegression?: string;
  operationalResilience?: boolean;
  operationalConcurrency?: number;
  operationalWarmupSeconds?: number;
  operationalMeasurementSeconds?: number;
  operationalRepetitions?: number;
  operationalRequestRate?: number;
  engineJar?: string;
  javaExecutable?: string;
};

function asString(v: unknown): string | undefined {
  return typeof v === 'string' && v.trim() ? v.trim() : undefined;
}
function asBool(v: unknown): boolean | undefined {
  return typeof v === 'boolean' ? v : undefined;
}
function asInt(v: unknown): number | undefined {
  if (typeof v === 'number' && Number.isFinite(v)) return Math.trunc(v);
  if (typeof v === 'string' && v.trim() && /^-?\d+$/.test(v.trim())) return parseInt(v.trim(), 10);
  return undefined;
}

function validateExistingPath(p: string, label: string): string {
  const abs = path.resolve(p);
  if (!fs.existsSync(abs)) throw new Error(`${label} does not exist: ${abs}`);
  return abs;
}

app.post('/api/runs', async (req, res) => {
  try {
    const settings = await loadSettings();
    const body = (req.body || {}) as RunBody;
    const oldPath = asString(body.oldPath);
    const newPath = asString(body.newPath);
    const scenarios = asString(body.scenarios);
    if (!oldPath || !newPath || !scenarios) {
      return res.status(400).json({ error: 'oldPath, newPath, and scenarios are required' });
    }
    const oldAbs = validateExistingPath(oldPath, 'oldPath');
    const newAbs = validateExistingPath(newPath, 'newPath');
    const scenAbs = validateExistingPath(scenarios, 'scenarios');

    const engineJar = path.resolve(asString(body.engineJar) || settings.engineJar);
    if (!fs.existsSync(engineJar)) {
      return res.status(400).json({ error: `Engine jar not found: ${engineJar}` });
    }
    const javaExec = asString(body.javaExecutable) || asString(body.newJava) || settings.defaultNewJava || 'java';

    const args: string[] = ['-jar', engineJar, 'run', '--old', oldAbs, '--new', newAbs, '--scenarios', scenAbs];

    const configPath = asString(body.configPath);
    if (configPath) args.push('--config', validateExistingPath(configPath, 'configPath'));
    const oldJava = asString(body.oldJava) || settings.defaultOldJava;
    if (oldJava) args.push('--old-java', oldJava);
    const newJava = asString(body.newJava) || settings.defaultNewJava;
    if (newJava) args.push('--new-java', newJava);
    if (asBool(body.skipBuild)) args.push('--skip-build');
    const reportDir = asString(body.reportDir) || settings.reportsDir;
    if (reportDir) args.push('--report-dir', path.resolve(reportDir));
    if (asBool(body.adversarial)) args.push('--adversarial');
    const advC = asInt(body.adversarialConcurrency);
    if (advC !== undefined) args.push('--adversarial-concurrency', String(advC));
    const advI = asInt(body.adversarialIterations);
    if (advI !== undefined) args.push('--adversarial-iterations', String(advI));
    if (asBool(body.migrationAware)) args.push('--migration-aware');
    const migrationScripts = asString(body.migrationScripts);
    if (migrationScripts) {
      for (const p of migrationScripts.split(',').map(s => s.trim()).filter(Boolean)) {
        args.push('--migration-scripts', validateExistingPath(p, 'migrationScripts'));
      }
    }
    const migrationScriptsDir = asString(body.migrationScriptsDir);
    if (migrationScriptsDir) args.push('--migration-scripts-dir', validateExistingPath(migrationScriptsDir, 'migrationScriptsDir'));
    if (asBool(body.impactAnalysis)) args.push('--impact-analysis');
    if (asBool(body.redisEnabled)) args.push('--redis-enabled');
    const redisImage = asString(body.redisImage);
    if (redisImage) args.push('--redis-image', redisImage);
    const redisTtl = asInt(body.redisTtlToleranceSeconds);
    if (redisTtl !== undefined) args.push('--redis-ttl-tolerance-seconds', String(redisTtl));
    const stateScen = asString(body.stateCompatibilityScenarios);
    if (stateScen) args.push('--state-compatibility-scenarios', validateExistingPath(stateScen, 'stateCompatibilityScenarios'));
    const redisReg = asString(body.redisRegression);
    if (redisReg && ['none', 'bidirectional', 'directional'].includes(redisReg)) args.push('--redis-regression', redisReg);
    if (asBool(body.operationalResilience)) args.push('--operational-resilience');
    const opC = asInt(body.operationalConcurrency);
    if (opC !== undefined) args.push('--operational-concurrency', String(opC));
    const opW = asInt(body.operationalWarmupSeconds);
    if (opW !== undefined) args.push('--operational-warmup-seconds', String(opW));
    const opM = asInt(body.operationalMeasurementSeconds);
    if (opM !== undefined) args.push('--operational-measurement-seconds', String(opM));
    const opR = asInt(body.operationalRepetitions);
    if (opR !== undefined) args.push('--operational-repetitions', String(opR));
    const opRate = asInt(body.operationalRequestRate);
    if (opRate !== undefined) args.push('--operational-request-rate', String(opRate));

    const id = crypto.randomUUID();
    const run: RunRecord = {
      id,
      status: 'running',
      startedAt: new Date().toISOString(),
      command: [javaExec, ...args],
      cwd: settings.workspaceRoot,
      logs: [],
    };
    runs.set(id, run);

    const child = spawn(javaExec, args, {
      cwd: settings.workspaceRoot,
      env: { ...process.env },
      stdio: ['ignore', 'pipe', 'pipe'],
    });
    processes.set(id, child);

    pushLog(run, `$ ${[javaExec, ...args].map((a) => a.includes(' ') ? `"${a}"` : a).join(' ')}`);

    child.stdout.on('data', (d) => {
      const text = d.toString();
      pushLog(run, text);
      // try to capture report path / run id
      const m = text.match(/reports\/(run-[^\s/]+)\/report\.(json|html)/);
      if (m) {
        run.reportRunId = m[1];
        run.reportDir = path.join(path.resolve(reportDir), m[1]);
      }
    });
    child.stderr.on('data', (d) => pushLog(run, d.toString()));
    child.on('error', (err) => {
      run.status = 'failed';
      run.error = redact(err.message);
      run.finishedAt = new Date().toISOString();
      processes.delete(id);
    });
    child.on('close', (code) => {
      run.exitCode = code;
      run.finishedAt = new Date().toISOString();
      if (run.status !== 'cancelled') {
        run.status = code === 0 ? 'completed' : 'failed';
      }
      if (!run.reportRunId) {
        // try to infer newest report in reports dir created after start
        try {
          const rd = path.resolve(reportDir);
          if (fs.existsSync(rd)) {
            const dirs = fs.readdirSync(rd).filter((n) => n.startsWith('run-'))
              .map((n) => ({ n, p: path.join(rd, n) }))
              .filter((x) => fs.existsSync(path.join(x.p, 'report.json')))
              .map((x) => ({ ...x, t: fs.statSync(path.join(x.p, 'report.json')).mtimeMs }))
              .sort((a, b) => b.t - a.t);
            const started = Date.parse(run.startedAt) - 5000;
            const found = dirs.find((d) => d.t >= started);
            if (found) { run.reportRunId = found.n; run.reportDir = found.p; }
          }
        } catch {}
      }
      processes.delete(id);
    });

    res.status(202).json({ runId: id, status: run.status });
  } catch (e: any) {
    res.status(400).json({ error: redact(e?.message || 'Failed to start run') });
  }
});

app.get('/api/runs/:id', (req, res) => {
  const run = runs.get(req.params.id);
  if (!run) return res.status(404).json({ error: 'Run not found' });
  res.json({ ...run, logs: run.logs.slice(-500) });
});

app.get('/api/runs/:id/logs', (req, res) => {
  const run = runs.get(req.params.id);
  if (!run) return res.status(404).json({ error: 'Run not found' });
  const after = asInt(req.query.after) ?? 0;
  const slice = run.logs.slice(Math.max(0, after), Math.max(0, after) + 1000);
  res.json({ logs: slice, next: Math.max(0, after) + slice.length, total: run.logs.length, status: run.status });
});

app.post('/api/runs/:id/cancel', (req, res) => {
  const run = runs.get(req.params.id);
  if (!run) return res.status(404).json({ error: 'Run not found' });
  const child = processes.get(req.params.id);
  if (child) {
    run.status = 'cancelled';
    child.kill('SIGTERM');
    setTimeout(() => { try { child.kill('SIGKILL'); } catch {} }, 5000);
  }
  res.json({ ok: true, status: run.status });
});

app.listen(PORT, HOST, () => {
  console.log(`[twincheck-dashboard] server listening on http://${HOST}:${PORT}`);
  console.log(`[twincheck-dashboard] workspace: ${WORKSPACE_ROOT}`);
});
