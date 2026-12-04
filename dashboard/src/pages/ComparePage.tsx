import { useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Play, Square, FolderSearch, FileCode2, AlertCircle, CheckCircle2, Loader2 } from 'lucide-react';
import { api } from '../api';
import type { ProjectValidation, RunRecord, Settings } from '../types';
import { Card, PageHeader, Section, Badge } from '../components/ui';
import DirectoryBrowser from '../components/DirectoryBrowser';

type Recent = { oldPath: string; newPath: string; label: string; at: string };
const RECENT_KEY = 'twincheck_recent_projects';

function loadRecent(): Recent[] {
  try { return JSON.parse(localStorage.getItem(RECENT_KEY) || '[]'); } catch { return []; }
}
function saveRecent(r: Recent) {
  const items = [r, ...loadRecent().filter(x => !(x.oldPath === r.oldPath && x.newPath === r.newPath))].slice(0, 8);
  localStorage.setItem(RECENT_KEY, JSON.stringify(items));
}

function ProjectField({ label, value, onChange, onBrowse, validation }: { label: string; value: string; onChange: (v: string) => void; onBrowse: () => void; validation: ProjectValidation | null }) {
  return (
    <div>
      <label className="label">{label}</label>
      <div className="flex gap-2">
        <input className="input font-mono text-xs" value={value} onChange={e => onChange(e.target.value)} placeholder="/absolute/path/to/project" />
        <button className="btn-secondary" onClick={onBrowse}><FolderSearch className="w-4 h-4" />Browse</button>
      </div>
      {validation && (
        <div className={`mt-2 text-xs rounded-lg border px-3 py-2 ${validation.valid ? 'border-ok/20 bg-ok/5 text-ok' : validation.exists ? 'border-warn/20 bg-warn/5 text-warn' : 'border-edge bg-bg-soft text-zinc-500'}`}>
          {validation.exists ? (
            <div className="flex flex-wrap gap-x-4 gap-y-1">
              <span>{validation.valid ? 'Detected project' : 'Directory exists'}</span>
              {validation.projectName && <span>Name: {validation.projectName}</span>}
              {validation.buildTool && <span>Build: {validation.buildTool}</span>}
              {validation.javaHint && <span>Java: {validation.javaHint}</span>}
              {!validation.valid && <span>Warning: no pom.xml/build.gradle detected; TwinCheck may still accept a jar or supported layout.</span>}
            </div>
          ) : <span>Path not found.</span>}
        </div>
      )}
    </div>
  );
}

export default function ComparePage() {
  const nav = useNavigate();
  const [settings, setSettings] = useState<Settings | null>(null);
  const [oldPath, setOldPath] = useState('');
  const [newPath, setNewPath] = useState('');
  const [scenarios, setScenarios] = useState('');
  const [configPath, setConfigPath] = useState('');
  const [oldJava, setOldJava] = useState('');
  const [newJava, setNewJava] = useState('');
  const [skipBuild, setSkipBuild] = useState(false);
  const [adversarial, setAdversarial] = useState(false);
  const [migrationAware, setMigrationAware] = useState(false);
  const [migrationScripts, setMigrationScripts] = useState('');
  const [migrationScriptsDir, setMigrationScriptsDir] = useState('');
  const [impactAnalysis, setImpactAnalysis] = useState(false);
  const [redisEnabled, setRedisEnabled] = useState(false);
  const [stateCompat, setStateCompat] = useState('');
  const [operational, setOperational] = useState(false);
  const [oldVal, setOldVal] = useState<ProjectValidation | null>(null);
  const [newVal, setNewVal] = useState<ProjectValidation | null>(null);
  const [browseTarget, setBrowseTarget] = useState<null | 'old' | 'new' | 'scenarios' | 'config' | 'stateCompat'>(null);
  const [runId, setRunId] = useState<string | null>(null);
  const [run, setRun] = useState<RunRecord | null>(null);
  const [starting, setStarting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [recent, setRecent] = useState<Recent[]>(loadRecent());
  const logRef = useRef<HTMLDivElement>(null);

  useEffect(() => { api.getSettings().then(s => { setSettings(s); setOldJava(s.defaultOldJava || ''); setNewJava(s.defaultNewJava || ''); }).catch(() => {}); }, []);

  useEffect(() => {
    const t = setTimeout(() => { if (oldPath.trim()) api.validateProject(oldPath.trim()).then(setOldVal).catch(() => setOldVal(null)); else setOldVal(null); }, 300);
    return () => clearTimeout(t);
  }, [oldPath]);
  useEffect(() => {
    const t = setTimeout(() => { if (newPath.trim()) api.validateProject(newPath.trim()).then(setNewVal).catch(() => setNewVal(null)); else setNewVal(null); }, 300);
    return () => clearTimeout(t);
  }, [newPath]);

  useEffect(() => {
    if (!runId) return;
    let active = true;
    const tick = async () => {
      try {
        const r = await api.getRun(runId);
        if (!active) return;
        setRun(r);
        if (['completed', 'failed', 'cancelled'].includes(r.status)) return;
      } catch {}
      if (active) setTimeout(tick, 1500);
    };
    tick();
    return () => { active = false; };
  }, [runId]);

  useEffect(() => { logRef.current?.scrollTo({ top: logRef.current.scrollHeight }); }, [run?.logs?.length]);

  const canStart = oldPath.trim() && newPath.trim() && scenarios.trim() && !starting && !(run && run.status === 'running');

  const start = async () => {
    setError(null); setStarting(true);
    try {
      const body: Record<string, unknown> = {
        oldPath: oldPath.trim(), newPath: newPath.trim(), scenarios: scenarios.trim(),
        configPath: configPath.trim() || undefined,
        oldJava: oldJava.trim() || undefined, newJava: newJava.trim() || undefined,
        skipBuild, adversarial, migrationAware, impactAnalysis, redisEnabled,
        migrationScripts: migrationScripts.trim() || undefined,
        migrationScriptsDir: migrationScriptsDir.trim() || undefined,
        stateCompatibilityScenarios: stateCompat.trim() || undefined,
        operationalResilience: operational,
      };
      const r = await api.startRun(body);
      setRunId(r.runId);
      saveRecent({ oldPath: oldPath.trim(), newPath: newPath.trim(), label: `${oldVal?.projectName || 'old'} → ${newVal?.projectName || 'new'}`, at: new Date().toISOString() });
      setRecent(loadRecent());
    } catch (e: any) { setError(e.message); }
    finally { setStarting(false); }
  };

  const cancel = async () => { if (runId) await api.cancelRun(runId).catch(() => {}); };

  const onBrowseSelect = (p: string) => {
    if (browseTarget === 'old') setOldPath(p);
    if (browseTarget === 'new') setNewPath(p);
    if (browseTarget === 'scenarios') setScenarios(p);
    if (browseTarget === 'config') setConfigPath(p);
    if (browseTarget === 'stateCompat') setStateCompat(p);
    setBrowseTarget(null);
  };

  const browseInit = browseTarget === 'old' ? oldPath : browseTarget === 'new' ? newPath : browseTarget === 'scenarios' ? scenarios : browseTarget === 'config' ? configPath : browseTarget === 'stateCompat' ? stateCompat : settings?.workspaceRoot;

  return (
    <div>
      <PageHeader title="Compare" subtitle="Select two Spring Boot projects and run the existing TwinCheck CLI. The dashboard only orchestrates and displays actual engine output." />

      {error && <Card className="p-4 mb-6 border-bad/30 text-bad text-sm flex items-center gap-2"><AlertCircle className="w-4 h-4" />{error}</Card>}

      <div className="grid xl:grid-cols-3 gap-6">
        <div className="xl:col-span-2 space-y-6">
          <Card className="p-5 space-y-5">
            <Section title="Project Selection">
              <div className="grid md:grid-cols-2 gap-5">
                <ProjectField label="Previous / Old Project" value={oldPath} onChange={setOldPath} onBrowse={() => setBrowseTarget('old')} validation={oldVal} />
                <ProjectField label="Upgraded / New Project" value={newPath} onChange={setNewPath} onBrowse={() => setBrowseTarget('new')} validation={newVal} />
              </div>
            </Section>

            <Section title="Scenario & Config">
              <div className="grid md:grid-cols-2 gap-5">
                <div>
                  <label className="label">Scenarios (file or directory)</label>
                  <div className="flex gap-2">
                    <input className="input font-mono text-xs" value={scenarios} onChange={e => setScenarios(e.target.value)} placeholder="/path/to/scenarios" />
                    <button className="btn-secondary" onClick={() => setBrowseTarget('scenarios')}><FolderSearch className="w-4 h-4" /></button>
                  </div>
                </div>
                <div>
                  <label className="label">TwinCheck Config (optional)</label>
                  <div className="flex gap-2">
                    <input className="input font-mono text-xs" value={configPath} onChange={e => setConfigPath(e.target.value)} placeholder="twincheck-config.yaml" />
                    <button className="btn-secondary" onClick={() => setBrowseTarget('config')}><FileCode2 className="w-4 h-4" /></button>
                  </div>
                </div>
              </div>
            </Section>

            <Section title="Runtime Options">
              <div className="grid md:grid-cols-2 gap-5 mb-4">
                <div><label className="label">Old Java Executable</label><input className="input font-mono text-xs" value={oldJava} onChange={e => setOldJava(e.target.value)} placeholder="Defaults from settings" /></div>
                <div><label className="label">New Java Executable</label><input className="input font-mono text-xs" value={newJava} onChange={e => setNewJava(e.target.value)} placeholder="Defaults from settings" /></div>
              </div>
              <div className="flex flex-wrap gap-3">
                {[
                  ['skipBuild', skipBuild, setSkipBuild, 'Skip build (--skip-build)'],
                  ['adversarial', adversarial, setAdversarial, 'Adversarial'],
                  ['migrationAware', migrationAware, setMigrationAware, 'Migration-aware'],
                  ['impactAnalysis', impactAnalysis, setImpactAnalysis, 'Impact analysis'],
                  ['redisEnabled', redisEnabled, setRedisEnabled, 'Redis enabled'],
                  ['operational', operational, setOperational, 'Operational resilience'],
                ].map(([k, v, set, label]) => (
                  <label key={k as string} className={`flex items-center gap-2 px-3 py-2 rounded-lg border text-sm cursor-pointer transition ${v ? 'border-accent/40 bg-accent/10 text-zinc-100' : 'border-edge bg-bg-soft text-zinc-400 hover:text-zinc-200'}`}>
                    <input type="checkbox" checked={v as boolean} onChange={e => (set as any)(e.target.checked)} className="accent-violet-500" />
                    {label as string}
                  </label>
                ))}
              </div>
              {migrationAware && (
                <div className="mt-4 grid md:grid-cols-2 gap-4">
                  <div>
                    <label className="label">Migration Scripts (optional, comma-separated paths)</label>
                    <input className="input font-mono text-xs" value={migrationScripts} onChange={e => setMigrationScripts(e.target.value)} placeholder="demo/migration-aware/safe/001_migrate.sql" />
                  </div>
                  <div>
                    <label className="label">Migration Scripts Directory (optional)</label>
                    <input className="input font-mono text-xs" value={migrationScriptsDir} onChange={e => setMigrationScriptsDir(e.target.value)} placeholder="demo/migration-aware/safe" />
                  </div>
                  <div className="md:col-span-2 text-xs text-zinc-500">Migration-aware needs migration scripts/config. You can also provide them via the TwinCheck config file.</div>
                </div>
              )}
              {(redisEnabled) && (
                <div className="mt-4">
                  <label className="label">State Compatibility Scenarios (optional)</label>
                  <div className="flex gap-2">
                    <input className="input font-mono text-xs" value={stateCompat} onChange={e => setStateCompat(e.target.value)} placeholder="examples/state-compat" />
                    <button className="btn-secondary" onClick={() => setBrowseTarget('stateCompat')}><FolderSearch className="w-4 h-4" /></button>
                  </div>
                </div>
              )}
            </Section>

            <div className="flex items-center gap-3 pt-2">
              <button className="btn-primary" onClick={start} disabled={!canStart}>
                {starting || run?.status === 'running' ? <Loader2 className="w-4 h-4 animate-spin" /> : <Play className="w-4 h-4" />}
                {run?.status === 'running' ? 'Running…' : 'Start Comparison'}
              </button>
              {run?.status === 'running' && <button className="btn-secondary" onClick={cancel}><Square className="w-4 h-4" />Cancel</button>}
              {run?.reportRunId && <button className="btn-secondary" onClick={() => nav(`/results/${encodeURIComponent(run!.reportRunId!)}`)}>Open Results</button>}
            </div>
          </Card>

          <Card className="p-5">
            <div className="flex items-center justify-between mb-3">
              <div className="text-sm font-semibold text-zinc-200">Execution Logs</div>
              {run && <Badge tone={run.status === 'completed' ? 'ok' : run.status === 'failed' ? 'bad' : run.status === 'running' ? 'warn' : 'neutral'}>{run.status}</Badge>}
            </div>
            <div ref={logRef} className="bg-black/40 border border-edge rounded-lg p-3 h-80 overflow-auto font-mono text-xs text-zinc-300 whitespace-pre-wrap break-words">
              {run?.logs?.length ? run.logs.join('\n') : 'No run started yet. Logs from the existing TwinCheck CLI will appear here.'}
            </div>
            {run?.reportRunId && (
              <div className="mt-3 text-xs text-zinc-400">Detected report: <span className="text-accent-soft font-mono">{run.reportRunId}</span></div>
            )}
          </Card>
        </div>

        <div className="space-y-6">
          <Card className="p-5">
            <div className="text-sm font-semibold text-zinc-200 mb-3">Recent Project Pairs</div>
            {recent.length === 0 ? <div className="text-sm text-zinc-500">No recent selections yet.</div> : (
              <div className="space-y-2">
                {recent.map((r, i) => (
                  <button key={i} className="w-full text-left p-3 rounded-lg border border-edge hover:border-accent/30 hover:bg-bg-raised transition" onClick={() => { setOldPath(r.oldPath); setNewPath(r.newPath); }}>
                    <div className="text-sm text-zinc-200 font-medium">{r.label}</div>
                    <div className="text-[11px] text-zinc-500 font-mono mt-1 break-all">{r.oldPath}</div>
                    <div className="text-[11px] text-zinc-500 font-mono break-all">{r.newPath}</div>
                  </button>
                ))}
              </div>
            )}
          </Card>
          <Card className="p-5">
            <div className="text-sm font-semibold text-zinc-200 mb-2">Safety Notes</div>
            <ul className="text-xs text-zinc-500 space-y-2 list-disc pl-4">
              <li>The bridge invokes the existing TwinCheck CLI with argument arrays, never shell command strings.</li>
              <li>Imported project source files are not modified by the dashboard.</li>
              <li>Directory browsing is restricted to approved roots configured in Settings.</li>
              <li>The dashboard renders actual report data; unavailable measurements remain unavailable.</li>
            </ul>
          </Card>
        </div>
      </div>

      <DirectoryBrowser open={!!browseTarget} initialPath={browseInit || settings?.workspaceRoot} onClose={() => setBrowseTarget(null)} onSelect={onBrowseSelect} />
    </div>
  );
}
