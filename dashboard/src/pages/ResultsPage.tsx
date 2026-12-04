import { useEffect, useMemo, useState } from 'react';
import { useParams, Link } from 'react-router-dom';
import { AlertTriangle, CheckCircle2, FileJson, FileText, ChevronDown, ChevronRight, Info } from 'lucide-react';
import { api } from '../api';
import type { RunReport, ReportListItem } from '../types';
import { Badge, Card, CodeBlock, EmptyState, PageHeader, Section, StatCard } from '../components/ui';
import { fmtDate, fmtDuration } from '../utils';

function plainStatus(v?: string | boolean | null) {
  if (v === true) return 'Problem found';
  if (v === false) return 'No problem found';
  const s = String(v || '').toUpperCase();
  if (['PASS', 'SAFE', 'OK', 'COMPARED', 'MATCH'].includes(s)) return 'Looks good';
  if (['FAIL', 'UNSAFE', 'REGRESSION_DETECTED', 'MISMATCH'].includes(s)) return 'Problem found';
  if (['INCONCLUSIVE'].includes(s)) return 'Not sure';
  if (['UNAVAILABLE'].includes(s)) return 'Data not available';
  if (['NOT_RUN', 'UNKNOWN', ''].includes(s)) return 'Not checked';
  if (['WARN', 'WARNING'].includes(s)) return 'Needs attention';
  return String(v);
}

function DiffTable({ diffs, anchorPrefix = 'diff' }: { diffs: any[]; anchorPrefix?: string }) {
  if (!diffs?.length) return <div className="text-sm text-zinc-500">No differences reported.</div>;
  return (
    <div className="overflow-auto border border-edge rounded-lg">
      <table className="w-full text-sm">
        <thead className="bg-bg-soft text-zinc-400 text-xs uppercase"><tr>
          <th className="text-left p-3">Where it happened</th><th className="text-left p-3">Type</th><th className="text-left p-3">Field/path</th><th className="text-left p-3">What changed</th><th className="text-left p-3">Old version</th><th className="text-left p-3">New version</th>
        </tr></thead>
        <tbody>
          {diffs.map((d, i) => {
            const anchor = d.id ? `diff-${d.id}` : `${anchorPrefix}-${i + 1}`;
            return (
            <tr key={d.id || i} id={anchor} className="border-t border-edge align-top scroll-mt-24">
              <td className="p-3 text-zinc-300 whitespace-nowrap">
                <div>{d.scenario || '—'}</div>
                <div className="text-xs text-zinc-500">{d.step || d.table ? `${d.step || ''}${d.table ? `table: ${d.table}` : ''}${d.primaryKey ? ` PK ${d.primaryKey}` : ''}${d.column ? ` col ${d.column}` : ''}` : ''}</div>
                <a href={`#${anchor}`} className="text-[11px] text-zinc-600 hover:text-zinc-300">#{d.id || anchor}</a>
              </td>
              <td className="p-3"><Badge tone="bad">{d.category || d.severity || 'DIFF'}</Badge></td>
              <td className="p-3 font-mono text-xs text-zinc-400 break-all">{d.path || d.column || '—'}</td>
              <td className="p-3 text-zinc-300 text-xs">{d.detail || '—'}</td>
              <td className="p-3"><pre className="text-xs text-red-300 whitespace-pre-wrap break-words max-w-xs">{String(d.oldValue ?? '—')}</pre></td>
              <td className="p-3"><pre className="text-xs text-emerald-300 whitespace-pre-wrap break-words max-w-xs">{String(d.newValue ?? '—')}</pre></td>
            </tr>
          );})}
        </tbody>
      </table>
    </div>
  );
}

function JsonDisclosure({ title, value }: { title: string; value: unknown }) {
  const [open, setOpen] = useState(false);
  if (value === null || value === undefined) return null;
  return (
    <div className="border border-edge rounded-lg overflow-hidden">
      <button className="w-full flex items-center gap-2 px-3 py-2 text-sm text-zinc-300 hover:bg-bg-raised" onClick={() => setOpen(v => !v)}>
        {open ? <ChevronDown className="w-4 h-4" /> : <ChevronRight className="w-4 h-4" />}{title}
      </button>
      {open && <div className="p-3 border-t border-edge"><CodeBlock value={JSON.stringify(value, null, 2)} maxH="max-h-[28rem]" /></div>}
    </div>
  );
}

export default function ResultsPage() {
  const { runId } = useParams();
  const [reports, setReports] = useState<ReportListItem[]>([]);
  const [selected, setSelected] = useState<string | undefined>(runId);
  const [report, setReport] = useState<RunReport | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => { api.listReports().then(r => setReports(r.reports || [])).catch(() => {}); }, []);
  useEffect(() => { if (runId) setSelected(runId); }, [runId]);
  useEffect(() => {
    if (!selected && reports.length) setSelected(reports[0].runId);
  }, [selected, reports]);
  useEffect(() => {
    if (!selected) { setReport(null); return; }
    setLoading(true); setError(null);
    api.getReport(selected).then(setReport).catch(e => { setError(e.message); setReport(null); }).finally(() => setLoading(false));
  }, [selected]);

  useEffect(() => {
    if (!report) return;
    const h = window.location.hash?.slice(1);
    if (!h) return;
    const t = setTimeout(() => document.getElementById(h)?.scrollIntoView({ behavior: 'smooth', block: 'start' }), 150);
    return () => clearTimeout(t);
  }, [report]);

  const dbDiffs = useMemo(() => (report?.databaseResults || []).flatMap(r => (r.differences || []).map(d => ({ ...d, scenario: d.scenario || r.scenarioName }))), [report]);
  const httpDiffs = report?.differences || [];
  const hasAnyDiff = httpDiffs.length > 0 || dbDiffs.length > 0;

  const phaseCards = useMemo(() => {
    if (!report) return [];
    const cards: { name: string; status: string; detail: string }[] = [];
    const scenariosExecuted = report.summary?.scenariosExecuted ?? (report.scenarios?.length || 0);
    const httpRan = scenariosExecuted > 0;
    const dbRan = (report.databaseResults?.length || 0) > 0 || scenariosExecuted > 0;
    cards.push({
      name: 'Phase 1: HTTP',
      status: !httpRan ? 'NOT_RUN' : httpDiffs.length ? 'FAIL' : 'PASS',
      detail: !httpRan ? 'No HTTP scenarios executed' : `${httpDiffs.length} HTTP difference(s)`,
    });
    cards.push({
      name: 'Phase 2: Database',
      status: !dbRan ? 'NOT_RUN' : dbDiffs.length ? 'FAIL' : 'PASS',
      detail: !dbRan ? 'No database comparison executed' : `${dbDiffs.length} DB difference(s)`,
    });
    const adv = (report.scenarios || []).filter(s => /adversarial|concurrent|retry|boundary/i.test(s.name || ''));
    cards.push({ name: 'Phase 3: Adversarial', status: adv.length ? (adv.some(s => (s.steps||[]).some(st => (st.differences||[]).length)) ? 'FAIL' : 'PASS') : 'NOT_RUN', detail: adv.length ? `${adv.length} adversarial scenario(s)` : 'No adversarial scenarios in report' });
    if (report.migrationAware) {
      const fa = report.finalAssessment;
      const migStatus = fa?.migrationExecution === 'FAIL' || fa?.overallUpgradeVerdict === 'UNSAFE' ? 'FAIL' : (fa?.overallUpgradeVerdict || 'PASS');
      cards.push({ name: 'Phase 4: Migration', status: migStatus, detail: fa?.summary || report.migrationExecution?.error || 'Migration-aware report present' });
    } else cards.push({ name: 'Phase 4: Migration', status: 'NOT_RUN', detail: 'Not a migration-aware run' });
    if (report.impactEvidencePack) cards.push({ name: 'Phase 5: Impact', status: report.impactEvidencePack.correlations?.length ? 'WARN' : 'PASS', detail: `${report.impactEvidencePack.correlations?.length || 0} correlation(s), ${report.impactEvidencePack.changeInventory?.summary?.totalChanges ?? '—'} change(s)` });
    else cards.push({ name: 'Phase 5: Impact', status: 'NOT_RUN', detail: 'No impact evidence pack' });
    const sc = report.stateCompatibility;
    if (sc?.enabled) {
      const fails = (sc.entries || []).filter((e: any) => e.verdict === 'FAIL').length;
      const inconc = (sc.entries || []).filter((e: any) => e.verdict === 'INCONCLUSIVE').length;
      cards.push({ name: 'Phase 6A: Redis', status: fails ? 'FAIL' : inconc ? 'INCONCLUSIVE' : 'PASS', detail: `${sc.entries?.length || 0} entries, ${fails} fail, ${inconc} inconclusive` });
    } else cards.push({ name: 'Phase 6A: Redis', status: 'NOT_RUN', detail: 'State compatibility not enabled' });
    const op = report.operationalResilience;
    if (op?.enabled) cards.push({ name: 'Phase 7: Operational', status: String(op.verdict || 'UNAVAILABLE'), detail: op.verdictReason || 'Operational analysis present' });
    else cards.push({ name: 'Phase 7: Operational', status: 'NOT_RUN', detail: 'Operational resilience not enabled' });
    return cards;
  }, [report, httpDiffs.length, dbDiffs.length]);

  const overall = useMemo(() => {
    if (!report) return { label: '—', tone: 'neutral' as const, detail: '' };
    const migUnsafe = report.finalAssessment?.overallUpgradeVerdict === 'UNSAFE' || report.finalAssessment?.migrationExecution === 'FAIL';
    const opVerdict = String(report.operationalResilience?.verdict || '').toUpperCase();
    const opBad = report.operationalResilience?.enabled && ['FAIL', 'INCONCLUSIVE', 'UNAVAILABLE'].includes(opVerdict);
    const hasDiffs = (report.summary?.differenceCount ?? 0) > 0 || httpDiffs.length > 0 || dbDiffs.length > 0;
    if (migUnsafe) return { label: 'Problem found', tone: 'bad' as const, detail: report.finalAssessment?.summary || report.migrationExecution?.error || 'Migration/upgrade check failed.' };
    if (hasDiffs) return { label: 'Problem found', tone: 'bad' as const, detail: `Found ${report.summary?.differenceCount ?? (httpDiffs.length + dbDiffs.length)} difference(s).` };
    if (opBad) return { label: opVerdict === 'FAIL' ? 'Problem found' : 'Not sure', tone: opVerdict === 'FAIL' ? 'bad' as const : 'warn' as const, detail: report.operationalResilience?.verdictReason || 'Operational check was not conclusive.' };
    return { label: 'Looks good', tone: 'ok' as const, detail: 'No differences found in the checks that ran.' };
  }, [report, httpDiffs.length, dbDiffs.length]);

  return (
    <div>
      <PageHeader
        title="Results"
        subtitle="Simple view of what TwinCheck found. It compares the old version vs the new version and shows where they behaved differently."
        actions={selected ? (
          <>
            <a className="btn-secondary" href={api.reportFileUrl(selected, 'report.json')} target="_blank" rel="noreferrer"><FileJson className="w-4 h-4" />JSON</a>
            <a className="btn-secondary" href={api.reportFileUrl(selected, 'report.html')} target="_blank" rel="noreferrer"><FileText className="w-4 h-4" />HTML</a>
          </>
        ) : undefined}
      />

      <Card className="p-4 mb-6 flex flex-col md:flex-row gap-3 md:items-center">
        <label className="text-sm text-zinc-400">Report</label>
        <select className="input md:max-w-xl" value={selected || ''} onChange={e => setSelected(e.target.value)}>
          <option value="">Select a report…</option>
          {reports.map(r => <option key={r.runId} value={r.runId}>{r.runId}{r.summary?.regressionDetected ? ' — regression' : ''}</option>)}
        </select>
        {report?.runId && <div className="text-xs text-zinc-500">Started {fmtDate(report.startedAt)} · Duration {fmtDuration(report.startedAt, report.finishedAt)}</div>}
      </Card>

      {error && <Card className="p-4 mb-6 border-bad/30 text-bad text-sm">{error}</Card>}
      {loading && <Card className="p-8 text-center text-zinc-400">Loading report…</Card>}
      {!loading && !report && !error && <EmptyState title="No report selected" description="Run a comparison or open a report from History." action={<Link to="/history" className="btn-primary">Open History</Link>} />}

      {report && (
        <>
          <Card className={`p-5 mb-6 ${overall.tone === 'bad' ? 'border-bad/20 bg-bad/5' : overall.tone === 'warn' ? 'border-warn/20 bg-warn/5' : 'border-accent/20 bg-accent/5'}`}>
            <div className="flex items-start gap-3">
              <Info className={`w-5 h-5 mt-0.5 shrink-0 ${overall.tone === 'bad' ? 'text-bad' : overall.tone === 'warn' ? 'text-warn' : 'text-accent'}`} />
              <div>
                <div className="text-sm font-semibold text-zinc-100 mb-1">Simple summary — {overall.label}</div>
                <div className="text-sm text-zinc-300">{overall.detail}
                  {report.finalAssessment?.overallUpgradeVerdict ? ` Migration verdict: ${report.finalAssessment.overallUpgradeVerdict === 'SAFE' ? 'SAFE (upgrade looks safe based on these checks)' : report.finalAssessment.overallUpgradeVerdict === 'UNSAFE' ? 'UNSAFE (upgrade has problems based on these checks)' : report.finalAssessment.overallUpgradeVerdict}.` : ''}
                  {report.operationalResilience?.enabled ? ` Operational: ${plainStatus(report.operationalResilience.verdict)}.` : ''}
                </div>
              </div>
            </div>
          </Card>

          <div className="grid grid-cols-2 xl:grid-cols-4 gap-4 mb-6">
            <StatCard label="Scenarios tested" value={report.summary?.scenariosExecuted ?? '—'} sub="Test flows that were run" />
            <StatCard label="Steps checked" value={report.summary?.stepsExecuted ?? '—'} sub="Individual actions checked" />
            <StatCard label="Differences found" value={report.summary?.differenceCount ?? (httpDiffs.length + dbDiffs.length)} tone={(report.summary?.differenceCount ?? 0) > 0 ? 'bad' : 'ok'} sub="Places where old != new" />
            <StatCard label="Overall result" value={overall.label} tone={overall.tone} sub={report.finalAssessment?.overallUpgradeVerdict ? `Upgrade: ${plainStatus(report.finalAssessment.overallUpgradeVerdict)}` : report.operationalResilience?.enabled ? `Operational: ${plainStatus(report.operationalResilience.verdict)}` : undefined} />
          </div>

          <Section title="What Went Wrong (Easy View)">
            {(() => {
              const migFail = report.migrationExecution?.success === false || report.finalAssessment?.migrationExecution === 'FAIL';
              const migUnsafe = report.finalAssessment?.overallUpgradeVerdict === 'UNSAFE';
              const opFail = report.operationalResilience?.enabled && ['FAIL', 'INCONCLUSIVE'].includes(String(report.operationalResilience?.verdict || '').toUpperCase());
              const hasProblems = hasAnyDiff || migFail || migUnsafe || opFail;
              if (!hasProblems) {
                return <Card className="p-5 border-ok/20 bg-ok/5 text-ok flex items-center gap-3"><CheckCircle2 className="w-5 h-5" />No obvious problems found in the checks that ran. If any phase below says "Not sure" or "Data not available", that means TwinCheck could not fully check it.</Card>;
              }
              return (
                <div className="space-y-4">
                  {(httpDiffs.length > 0 || dbDiffs.length > 0) && <Card className="p-4 text-sm text-zinc-400">Each row below shows the exact place where the old and new versions gave different results. <span className="text-red-300">Old</span> = previous version, <span className="text-emerald-300">New</span> = upgraded version.</Card>}
                  {migFail && (
                    <Card className="p-5 border-bad/30">
                      <div className="flex items-center gap-2 text-bad font-semibold mb-2"><AlertTriangle className="w-4 h-4" />Migration failed</div>
                      <div className="text-sm text-zinc-300 mb-2">The database migration step did not complete successfully, so upgrade verification could not finish properly.</div>
                      <pre className="bg-bg-soft border border-edge rounded-lg p-3 text-xs text-red-300 whitespace-pre-wrap break-words">{report.migrationExecution?.error || report.finalAssessment?.summary || 'Migration failed. Check migration scripts/config.'}</pre>
                      {!report.migrationExecution?.error?.includes('migration scripts') ? null : <div className="mt-2 text-xs text-warn">Tip: set migration scripts in config (`migration-scripts:` / `migration-scripts-directory:`) or provide them in the run setup.</div>}
                    </Card>
                  )}
                  {migUnsafe && !migFail && (
                    <Card className="p-5 border-bad/30">
                      <div className="flex items-center gap-2 text-bad font-semibold mb-2"><AlertTriangle className="w-4 h-4" />Upgrade marked UNSAFE</div>
                      <div className="text-sm text-zinc-300">{report.finalAssessment?.summary || 'Migration-aware checks found issues that make this upgrade unsafe.'}</div>
                    </Card>
                  )}
                  {opFail && (
                    <Card className="p-5 border-warn/30">
                      <div className="flex items-center gap-2 text-warn font-semibold mb-2"><AlertTriangle className="w-4 h-4" />Operational resilience check: {plainStatus(report.operationalResilience?.verdict)}</div>
                      <div className="text-sm text-zinc-300 mb-2">{report.operationalResilience?.verdictReason || 'Operational check did not complete cleanly.'}</div>
                      <div className="text-xs text-zinc-500">Check report logs under the run’s <code className="text-zinc-300">logs/</code> folder (for example <code className="text-zinc-300">logs/operational/rep-*/old.stdout.log</code>) for startup/load errors.</div>
                    </Card>
                  )}
                  {httpDiffs.length > 0 && <Card className="p-5"><div className="flex items-center gap-2 text-bad font-semibold mb-3"><AlertTriangle className="w-4 h-4" />API/Response Differences ({httpDiffs.length}) — the app returned different responses</div><DiffTable diffs={httpDiffs} /></Card>}
                  {dbDiffs.length > 0 && <Card className="p-5"><div className="flex items-center gap-2 text-bad font-semibold mb-3"><AlertTriangle className="w-4 h-4" />Database Differences ({dbDiffs.length}) — stored data ended up different</div><DiffTable diffs={dbDiffs} anchorPrefix="db-diff" /></Card>}
                </div>
              );
            })()}
          </Section>

          <Section title="Check-by-Check Results (Simple)">
            <div className="grid md:grid-cols-2 xl:grid-cols-4 gap-4">
              {phaseCards.map(p => (
                <Card key={p.name} className="p-4">
                  <div className="text-xs text-zinc-500 mb-2">{p.name}</div>
                  <div className="mb-1"><Badge>{p.status}</Badge></div>
                  <div className="text-sm text-zinc-200 mb-1">{plainStatus(p.status)}</div>
                  <div className="text-xs text-zinc-400">{p.detail}</div>
                </Card>
              ))}
            </div>
          </Section>

          <Section title="Coverage Map (What Was / Wasn't Tested)">
            {!report.coverage ? (
              <Card className="p-4 text-sm text-zinc-500">Coverage map not available in this report (older report format). Phase cards above show basic status.</Card>
            ) : (
              <div className="space-y-4">
                <Card className="p-4 text-sm text-zinc-400">
                  Observed coverage from this run. This shows what TwinCheck exercised — not proof that every app path was tested.
                </Card>

                <div className="grid md:grid-cols-2 xl:grid-cols-4 gap-4">
                  <StatCard label="Scenarios executed" value={report.coverage.scenarios?.totalExecuted ?? '—'} sub="Observed scenario runs" />
                  <StatCard label="HTTP endpoints observed" value={report.coverage.endpoints?.length ?? '—'} sub="Unique method+path seen" />
                  <StatCard label="DB tables observed" value={report.coverage.database?.tablesObserved ?? '—'} sub={report.coverage.database?.snapshotAllTables ? 'Snapshot all tables' : 'Snapshot scope per config'} />
                  <StatCard label="Invariants evaluated" value={report.coverage.invariants?.total ?? 0} sub={`${report.coverage.invariants?.passed ?? 0} pass, ${report.coverage.invariants?.failed ?? 0} fail`} tone={(report.coverage.invariants?.failed ?? 0) > 0 ? 'bad' : 'ok'} />
                </div>

                <Card className="p-4 overflow-auto">
                  <div className="text-sm font-semibold text-zinc-200 mb-3">Phase coverage</div>
                  <table className="w-full text-sm">
                    <thead className="text-xs uppercase text-zinc-400 bg-bg-soft"><tr><th className="p-2 text-left">Phase</th><th className="p-2 text-left">Status</th><th className="p-2 text-left">Detail</th></tr></thead>
                    <tbody>
                      {(report.coverage.phases || []).map((p, i) => (
                        <tr key={i} className="border-t border-edge align-top">
                          <td className="p-2 text-zinc-200">{p.phase || '—'}</td>
                          <td className="p-2"><Badge>{p.status || 'UNKNOWN'}</Badge><div className="text-xs text-zinc-500 mt-1">{plainStatus(p.status)}</div></td>
                          <td className="p-2 text-xs text-zinc-400">{p.detail || '—'}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </Card>

                <div className="grid xl:grid-cols-2 gap-4">
                  <Card className="p-4 overflow-auto">
                    <div className="text-sm font-semibold text-zinc-200 mb-3">Observed HTTP endpoints</div>
                    {(report.coverage.endpoints || []).length ? (
                      <table className="w-full text-sm">
                        <thead className="text-xs uppercase text-zinc-400 bg-bg-soft"><tr><th className="p-2 text-left">Method</th><th className="p-2 text-left">Path</th><th className="p-2 text-left">Hits</th><th className="p-2 text-left">Scenarios</th></tr></thead>
                        <tbody>
                          {report.coverage.endpoints!.map((e, i) => (
                            <tr key={i} className="border-t border-edge align-top">
                              <td className="p-2 font-mono text-xs text-zinc-300">{e.method}</td>
                              <td className="p-2 font-mono text-xs text-zinc-300 break-all">{e.path}</td>
                              <td className="p-2 text-zinc-300">{e.hitCount ?? '—'}</td>
                              <td className="p-2 text-xs text-zinc-500">{(e.scenarios || []).join(', ') || '—'}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    ) : <div className="text-sm text-zinc-500">No HTTP endpoints observed.</div>}
                  </Card>

                  <Card className="p-4 overflow-auto">
                    <div className="text-sm font-semibold text-zinc-200 mb-3">Observed database tables</div>
                    {(report.coverage.database?.tables || []).length ? (
                      <table className="w-full text-sm">
                        <thead className="text-xs uppercase text-zinc-400 bg-bg-soft"><tr><th className="p-2 text-left">Table</th><th className="p-2 text-left">Columns observed</th><th className="p-2 text-left">Max rows old/new</th></tr></thead>
                        <tbody>
                          {report.coverage.database!.tables!.map((t, i) => (
                            <tr key={i} className="border-t border-edge align-top">
                              <td className="p-2 font-mono text-xs text-zinc-300">{t.table}</td>
                              <td className="p-2 text-xs text-zinc-500 break-all">{(t.columnsObserved || []).join(', ') || '—'}</td>
                              <td className="p-2 text-xs text-zinc-300">{t.maxRowsObservedOld ?? '—'} / {t.maxRowsObservedNew ?? '—'}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    ) : <div className="text-sm text-zinc-500">No database tables observed.</div>}
                  </Card>
                </div>

                {(report.coverage.notes || []).length > 0 && (
                  <Card className="p-4">
                    <div className="text-sm font-semibold text-zinc-200 mb-2">Coverage notes</div>
                    <ul className="text-xs text-zinc-400 space-y-2 list-disc pl-4">
                      {report.coverage.notes!.map((n, i) => <li key={i}>{n}</li>)}
                    </ul>
                  </Card>
                )}
              </div>
            )}
          </Section>

          <Section title="Capabilities / Adapters">
            {report.capabilities?.capabilities?.length ? (
              <Card className="p-4 overflow-auto">
                <table className="w-full text-sm">
                  <thead className="text-xs uppercase text-zinc-400 bg-bg-soft"><tr><th className="p-2 text-left">Capability</th><th className="p-2 text-left">Status</th><th className="p-2 text-left">Detail</th></tr></thead>
                  <tbody>
                    {report.capabilities.capabilities.map((c, i) => (
                      <tr key={i} className="border-t border-edge align-top">
                        <td className="p-2 text-zinc-200">{c.name || '—'}</td>
                        <td className="p-2"><Badge tone={c.status === 'SUPPORTED' ? 'ok' : c.status === 'EXPERIMENTAL' ? 'warn' : 'neutral'}>{c.status || 'UNKNOWN'}</Badge></td>
                        <td className="p-2 text-xs text-zinc-400">{c.detail || '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </Card>
            ) : <Card className="p-4 text-sm text-zinc-500">Capability information not available in this report.</Card>}
          </Section>

          <Section title="Scenario Test Details (API tests)">
            <div className="space-y-3">
              {(report.scenarios || []).map((s, i) => {
                const sDiffs = (s.steps || []).reduce((a, st) => a + (st.differences?.length || 0), 0);
                return (
                  <Card key={i} className="p-4">
                    <div className="flex items-center justify-between gap-3 flex-wrap">
                      <div>
                        <div className="font-medium text-zinc-100">{s.name || `Scenario ${i + 1}`}</div>
                        <div className="text-xs text-zinc-500 mt-1">{s.description || 'No description'}</div>
                      </div>
                      <div className="flex items-center gap-2"><Badge tone={sDiffs ? 'bad' : 'ok'}>{sDiffs ? `${sDiffs} diff(s)` : 'PASS'}</Badge><span className="text-xs text-zinc-500">{s.steps?.length || 0} step(s)</span></div>
                    </div>
                    {sDiffs > 0 && <div className="mt-3"><DiffTable diffs={(s.steps || []).flatMap(st => (st.differences || []).map(d => ({ ...d, scenario: s.name, step: st.name })))} /></div>}
                  </Card>
                );
              })}
              {!report.scenarios?.length && <div className="text-sm text-zinc-500">No scenario evidence in report.</div>}
            </div>
          </Section>

          <Section title="Database Data Check (after tests)">
            {(report.databaseResults || []).length ? (
              <div className="space-y-3">
                {report.databaseResults!.map((r, i) => (
                  <Card key={i} className="p-4">
                    <div className="flex items-center justify-between mb-2">
                      <div className="font-medium text-zinc-100">{r.scenarioName || `DB result ${i + 1}`}</div>
                      <Badge tone={(r.differences?.length || 0) > 0 ? 'bad' : 'ok'}>{(r.differences?.length || 0)} diff(s)</Badge>
                    </div>
                    {(r.differences?.length || 0) > 0 && <DiffTable diffs={(r.differences || []).map(d => ({ ...d, scenario: r.scenarioName }))} />}
                    {(r.ignored?.length || 0) > 0 && <div className="mt-3 text-xs text-zinc-500">Ignored/normalized DB differences preserved as evidence: {r.ignored!.length}</div>}
                  </Card>
                ))}
              </div>
            ) : <div className="text-sm text-zinc-500">No database results in report.</div>}
          </Section>

          {report.migrationAware && (
            <Section title="Database Migration Check (upgrade safety)">
              <div className="grid md:grid-cols-2 xl:grid-cols-3 gap-4 mb-4">
                {report.finalAssessment && Object.entries({
                  'Migration': report.finalAssessment.migrationExecution,
                  'Schema': report.finalAssessment.schemaCompatibility,
                  'Data': report.finalAssessment.dataPreservation,
                  'Behaviour': report.finalAssessment.applicationBehaviour,
                  'Correctness': report.finalAssessment.businessCorrectness,
                  'Overall': report.finalAssessment.overallUpgradeVerdict,
                }).map(([k, v]) => <Card key={k} className="p-4"><div className="text-xs text-zinc-500">{k}</div><div className="mt-2"><Badge>{String(v || 'NOT_RUN')}</Badge></div></Card>)}
              </div>
              {report.finalAssessment?.summary && <Card className="p-4 mb-4 text-sm text-zinc-300">{report.finalAssessment.summary}</Card>}
              <div className="space-y-3">
                <JsonDisclosure title="Migration execution" value={report.migrationExecution} />
                <JsonDisclosure title="Schema evolution" value={report.schemaEvolution} />
                <JsonDisclosure title="Data preservation" value={report.dataPreservation} />
                <JsonDisclosure title="Invariant results" value={report.invariantResults} />
                <JsonDisclosure title="SQL evidence" value={report.sqlEvidence} />
              </div>
            </Section>
          )}

          {report.impactEvidencePack && (
            <Section title="What Changed in Code/Config (impact analysis)">
              <div className="grid md:grid-cols-3 gap-4 mb-4">
                <StatCard label="Total Changes" value={report.impactEvidencePack.changeInventory?.summary?.totalChanges ?? '—'} />
                <StatCard label="Correlations" value={report.impactEvidencePack.correlations?.length ?? '—'} tone={(report.impactEvidencePack.correlations?.length || 0) > 0 ? 'warn' : 'ok'} />
                <StatCard label="Impact Limitations" value={report.impactEvidencePack.limitations?.length ?? '—'} />
              </div>
              {(report.impactEvidencePack.correlations || []).length > 0 && (
                <Card className="p-4 mb-4 overflow-auto">
                  <div className="text-sm font-semibold text-zinc-200 mb-3">Regression Correlations</div>
                  <table className="w-full text-sm"><thead className="text-xs uppercase text-zinc-400 bg-bg-soft"><tr><th className="p-2 text-left">ID</th><th className="p-2 text-left">Classification</th><th className="p-2 text-left">Regression</th><th className="p-2 text-left">Rationale</th></tr></thead>
                    <tbody>{report.impactEvidencePack.correlations.map((c: any, i: number) => <tr key={i} className="border-t border-edge align-top"><td className="p-2 font-mono text-xs">{c.id}</td><td className="p-2"><Badge>{c.classification}</Badge></td><td className="p-2 text-xs text-zinc-300">{c.regression?.detail || c.regression?.category || '—'}</td><td className="p-2 text-xs text-zinc-400">{c.rationale || '—'}</td></tr>)}</tbody>
                  </table>
                </Card>
              )}
              <JsonDisclosure title="Full impact evidence pack" value={report.impactEvidencePack} />
            </Section>
          )}

          {report.stateCompatibility?.enabled && (
            <Section title="Redis/Cache Compatibility Check">
              <div className="space-y-3">
                {(report.stateCompatibility.entries || []).map((e: any, i: number) => (
                  <Card key={i} className="p-4">
                    <div className="flex items-center justify-between gap-3 flex-wrap">
                      <div><div className="font-medium text-zinc-100">{e.scenario || `Entry ${i+1}`}</div><div className="text-xs text-zinc-500">{e.stateType} · {e.direction} · writer {e.writerVersion} / reader {e.readerVersion}</div></div>
                      <Badge>{e.verdict || 'UNKNOWN'}</Badge>
                    </div>
                    <div className="mt-2 text-xs text-zinc-400">{e.detail}</div>
                    {e.reasonCodes?.length > 0 && <div className="mt-2 flex flex-wrap gap-2">{e.reasonCodes.map((r: string) => <Badge key={r} tone="warn">{r}</Badge>)}</div>}
                    {e.differences?.length > 0 && <div className="mt-2 text-xs text-bad">Differences: {e.differences.join('; ')}</div>}
                  </Card>
                ))}
              </div>
            </Section>
          )}

          {report.operationalResilience?.enabled && (
            <Section title="Speed/Performance Under Load Check">
              <Card className="p-4 mb-4">
                <div className="flex items-center gap-3"><Badge>{String(report.operationalResilience.verdict || 'UNAVAILABLE')}</Badge><span className="text-sm text-zinc-300">{report.operationalResilience.verdictReason}</span></div>
              </Card>
              {(report.operationalResilience.regressions || []).length > 0 && (
                <Card className="p-4 mb-4 overflow-auto">
                  <div className="text-sm font-semibold text-bad mb-3">Regressions</div>
                  <table className="w-full text-sm"><thead className="text-xs uppercase text-zinc-400 bg-bg-soft"><tr><th className="p-2 text-left">Type</th><th className="p-2 text-left">Metric</th><th className="p-2 text-left">Old</th><th className="p-2 text-left">New</th><th className="p-2 text-left">Confidence</th></tr></thead>
                    <tbody>{report.operationalResilience.regressions.map((r: any, i: number) => <tr key={i} className="border-t border-edge"><td className="p-2"><Badge tone="bad">{r.type}</Badge></td><td className="p-2 text-xs">{r.metric}</td><td className="p-2 text-xs">{String(r.oldValue ?? '—')}</td><td className="p-2 text-xs">{String(r.newValue ?? '—')}</td><td className="p-2 text-xs">{r.confidence || '—'}</td></tr>)}</tbody>
                  </table>
                </Card>
              )}
              <JsonDisclosure title="Full operational resilience report" value={report.operationalResilience} />
            </Section>
          )}

          <Section title="Notes & Rules Used">
            <div className="grid md:grid-cols-2 gap-4">
              <Card className="p-4"><div className="text-sm font-semibold text-zinc-200 mb-2">What this report could not fully check</div><ul className="text-xs text-zinc-400 space-y-2 list-disc pl-4">{(report.limitations || []).map((l, i) => <li key={i}>{l}</li>)}{!report.limitations?.length && <li>No limitations reported.</li>}</ul></Card>
              <Card className="p-4"><div className="text-sm font-semibold text-zinc-200 mb-2">Rules TwinCheck used while comparing</div><ul className="text-xs text-zinc-400 space-y-2 list-disc pl-4">{(report.normalizationRules || []).map((r, i) => <li key={i}>{r}</li>)}{(report.databaseNormalizationRules || []).map((r, i) => <li key={`db-${i}`}>{r}</li>)}</ul></Card>
            </div>
          </Section>
        </>
      )}
    </div>
  );
}
