import { useEffect, useMemo, useState } from 'react';
import { useParams } from 'react-router-dom';
import { Clock3, Zap, Database, ArrowRightLeft, TimerReset } from 'lucide-react';
import { api } from '../api';
import type { ReportListItem, RunReport } from '../types';
import { Badge, Card, EmptyState, PageHeader, Section, StatCard } from '../components/ui';
import { ResponsiveContainer, BarChart, Bar, XAxis, YAxis, Tooltip, CartesianGrid, Legend, LineChart, Line, AreaChart, Area } from 'recharts';

type StepTiming = {
  scenario: string;
  step: string;
  label: string;
  oldMs: number | null;
  newMs: number | null;
  deltaMs: number | null;
};

export default function TimingsPage() {
  const { runId } = useParams();
  const [reports, setReports] = useState<ReportListItem[]>([]);
  const [selected, setSelected] = useState<string | undefined>(runId);
  const [report, setReport] = useState<RunReport | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => { api.listReports().then(r => setReports(r.reports || [])).catch(() => {}); }, []);
  useEffect(() => { if (runId) setSelected(runId); }, [runId]);
  useEffect(() => { if (!selected && reports.length) setSelected(reports[0].runId); }, [selected, reports]);
  useEffect(() => {
    if (!selected) { setReport(null); return; }
    setLoading(true);
    api.getReport(selected).then(setReport).catch(() => setReport(null)).finally(() => setLoading(false));
  }, [selected]);

  const stepTimings = useMemo<StepTiming[]>(() => {
    const rows: StepTiming[] = [];
    for (const s of report?.scenarios || []) {
      for (const st of s.steps || []) {
        const oldMs = typeof st.oldExchange?.durationMs === 'number' ? st.oldExchange.durationMs : null;
        const newMs = typeof st.newExchange?.durationMs === 'number' ? st.newExchange.durationMs : null;
        rows.push({
          scenario: s.name || 'scenario',
          step: st.name || 'step',
          label: `${(s.name || 'scenario').slice(0, 12)} / ${(st.name || 'step').slice(0, 14)}`,
          oldMs, newMs,
          deltaMs: oldMs != null && newMs != null ? newMs - oldMs : null,
        });
      }
    }
    return rows;
  }, [report]);

  const stats = useMemo(() => {
    const valid = stepTimings.filter(r => r.oldMs != null && r.newMs != null);
    const avg = (arr: number[]) => arr.length ? arr.reduce((a, b) => a + b, 0) / arr.length : null;
    const oldVals = valid.map(r => r.oldMs as number);
    const newVals = valid.map(r => r.newMs as number);
    const deltas = valid.map(r => r.deltaMs as number);
    const slowest = [...valid].sort((a, b) => Math.max(b.newMs!, b.oldMs!) - Math.max(a.newMs!, a.oldMs!))[0];
    const biggestReg = [...valid].sort((a, b) => (b.deltaMs || 0) - (a.deltaMs || 0))[0];
    return {
      count: valid.length,
      oldAvg: avg(oldVals),
      newAvg: avg(newVals),
      oldTotal: oldVals.reduce((a, b) => a + b, 0),
      newTotal: newVals.reduce((a, b) => a + b, 0),
      maxDelta: deltas.length ? Math.max(...deltas) : null,
      slowest,
      biggestReg,
    };
  }, [stepTimings]);

  const sqlEvidence = report?.sqlEvidence || [];
  const tooltipStyle = { background: '#16161a', border: '1px solid #27272f', borderRadius: 8, color: '#e4e4e7' };

  return (
    <div>
      <PageHeader
        title="Timings"
        subtitle="Flow view of how long things took. Compare old vs new request timings, and inspect SQL/query timing evidence when available."
        actions={report?.runId ? <Badge tone={report.summary?.regressionDetected ? 'bad' : 'ok'}>{report.summary?.regressionDetected ? 'Regression run' : 'Clean run'}</Badge> : undefined}
      />

      <Card className="p-4 mb-6 flex flex-col md:flex-row gap-3 md:items-center">
        <label className="text-sm text-zinc-400">Report</label>
        <select className="input md:max-w-xl" value={selected || ''} onChange={e => setSelected(e.target.value)}>
          <option value="">Select a report…</option>
          {reports.map(r => <option key={r.runId} value={r.runId}>{r.runId}</option>)}
        </select>
      </Card>

      {loading && <Card className="p-8 text-center text-zinc-400">Loading timings…</Card>}
      {!loading && !report && <EmptyState title="No report selected" description="Pick a report to see step and query timings." />}

      {report && (
        <>
          <div className="grid grid-cols-2 xl:grid-cols-4 gap-4 mb-6">
            <StatCard label="Timed steps" value={stats.count} sub="Steps with old/new durationMs" />
            <StatCard label="Old avg" value={stats.oldAvg != null ? `${stats.oldAvg.toFixed(1)} ms` : '—'} sub={`Total ${stats.oldTotal.toFixed(0)} ms`} />
            <StatCard label="New avg" value={stats.newAvg != null ? `${stats.newAvg.toFixed(1)} ms` : '—'} sub={`Total ${stats.newTotal.toFixed(0)} ms`} tone={stats.newAvg != null && stats.oldAvg != null ? (stats.newAvg > stats.oldAvg * 1.2 ? 'warn' : 'ok') : 'neutral'} />
            <StatCard label="Biggest slowdown" value={stats.maxDelta != null ? `${stats.maxDelta > 0 ? '+' : ''}${stats.maxDelta.toFixed(0)} ms` : '—'} sub={stats.biggestReg ? stats.biggestReg.label : 'No comparable steps'} tone={stats.maxDelta != null && stats.maxDelta > 0 ? 'warn' : 'ok'} />
          </div>

          <div className="grid xl:grid-cols-5 gap-4 mb-6">
            <Card className="xl:col-span-3 p-5 overflow-hidden relative">
              <div className="absolute inset-0 bg-gradient-to-br from-accent/10 via-transparent to-transparent pointer-events-none" />
              <div className="relative">
                <div className="flex items-center gap-2 mb-1"><Zap className="w-4 h-4 text-accent" /><div className="text-sm font-semibold text-zinc-200">Old vs New Step Timings</div></div>
                <div className="text-xs text-zinc-500 mb-4">Each bar shows how long that step took in the old version vs the new version (milliseconds, from report exchange durationMs).</div>
                <div className="h-96">
                  {stepTimings.length ? (
                    <ResponsiveContainer width="100%" height="100%">
                      <BarChart data={stepTimings} margin={{ left: -10, right: 10, top: 10, bottom: 60 }}>
                        <defs>
                          <linearGradient id="oldG" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stopColor="#60a5fa" stopOpacity={0.95}/><stop offset="100%" stopColor="#60a5fa" stopOpacity={0.45}/></linearGradient>
                          <linearGradient id="newG" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stopColor="#8b5cf6" stopOpacity={0.95}/><stop offset="100%" stopColor="#8b5cf6" stopOpacity={0.45}/></linearGradient>
                        </defs>
                        <CartesianGrid strokeDasharray="3 3" stroke="#27272f" />
                        <XAxis dataKey="label" tick={{ fill: '#71717a', fontSize: 10 }} angle={-25} textAnchor="end" interval={0} height={70} />
                        <YAxis tick={{ fill: '#71717a', fontSize: 11 }} />
                        <Tooltip contentStyle={tooltipStyle} formatter={(v: any) => `${v} ms`} />
                        <Legend />
                        <Bar dataKey="oldMs" name="Old (ms)" fill="url(#oldG)" radius={[6,6,0,0]} />
                        <Bar dataKey="newMs" name="New (ms)" fill="url(#newG)" radius={[6,6,0,0]} />
                      </BarChart>
                    </ResponsiveContainer>
                  ) : <div className="h-full flex items-center justify-center text-zinc-500 text-sm">No step timing data in this report.</div>}
                </div>
              </div>
            </Card>

            <Card className="xl:col-span-2 p-5">
              <div className="flex items-center gap-2 mb-1"><ArrowRightLeft className="w-4 h-4 text-accent" /><div className="text-sm font-semibold text-zinc-200">Timing Delta Flow</div></div>
              <div className="text-xs text-zinc-500 mb-4">Positive = new version slower. Negative = new version faster.</div>
              <div className="h-96">
                {stepTimings.length ? (
                  <ResponsiveContainer width="100%" height="100%">
                    <AreaChart data={stepTimings} margin={{ left: -10, right: 10, top: 10, bottom: 60 }}>
                      <defs><linearGradient id="deltaG" x1="0" y1="0" x2="0" y2="1"><stop offset="5%" stopColor="#f59e0b" stopOpacity={0.35}/><stop offset="95%" stopColor="#f59e0b" stopOpacity={0}/></linearGradient></defs>
                      <CartesianGrid strokeDasharray="3 3" stroke="#27272f" />
                      <XAxis dataKey="label" tick={{ fill: '#71717a', fontSize: 10 }} angle={-25} textAnchor="end" interval={0} height={70} />
                      <YAxis tick={{ fill: '#71717a', fontSize: 11 }} />
                      <Tooltip contentStyle={tooltipStyle} formatter={(v: any) => `${v} ms`} />
                      <Area type="monotone" dataKey="deltaMs" name="Delta (new-old ms)" stroke="#f59e0b" fill="url(#deltaG)" strokeWidth={2} />
                    </AreaChart>
                  </ResponsiveContainer>
                ) : <div className="h-full flex items-center justify-center text-zinc-500 text-sm">No delta data.</div>}
              </div>
            </Card>
          </div>

          <Section title="Step Timing Details">
            <Card className="p-5 overflow-auto">
              <div className="text-xs text-zinc-500 mb-3">End-to-end request/step timing from the report. This includes app + DB + processing time for that call, not just SQL query time.</div>
              <table className="w-full text-sm">
                <thead className="bg-bg-soft text-xs uppercase text-zinc-400"><tr>
                  <th className="p-3 text-left">Scenario</th><th className="p-3 text-left">Step</th><th className="p-3 text-right">Old (ms)</th><th className="p-3 text-right">New (ms)</th><th className="p-3 text-right">Delta</th><th className="p-3 text-left">Simple read</th>
                </tr></thead>
                <tbody>
                  {stepTimings.map((r, i) => {
                    const delta = r.deltaMs;
                    const note = delta == null ? 'Not comparable' : delta > 50 ? 'New slower' : delta < -50 ? 'New faster' : 'About same';
                    const tone = delta == null ? 'text-zinc-500' : delta > 50 ? 'text-warn' : delta < -50 ? 'text-ok' : 'text-zinc-300';
                    return (
                      <tr key={i} className="border-t border-edge">
                        <td className="p-3 text-zinc-300">{r.scenario}</td>
                        <td className="p-3 text-zinc-300">{r.step}</td>
                        <td className="p-3 text-right font-mono text-blue-300">{r.oldMs ?? '—'}</td>
                        <td className="p-3 text-right font-mono text-violet-300">{r.newMs ?? '—'}</td>
                        <td className={`p-3 text-right font-mono ${tone}`}>{delta == null ? '—' : `${delta > 0 ? '+' : ''}${delta.toFixed(0)} ms`}</td>
                        <td className={`p-3 ${tone}`}>{note}</td>
                      </tr>
                    );
                  })}
                  {!stepTimings.length && <tr><td className="p-3 text-zinc-500" colSpan={6}>No step timing data available.</td></tr>}
                </tbody>
              </table>
            </Card>
          </Section>

          <Section title="SQL / Query Timing Evidence">
            <Card className="p-5">
              <div className="flex items-center gap-2 mb-2"><Database className="w-4 h-4 text-accent" /><div className="text-sm font-semibold text-zinc-200">Database query evidence</div></div>
              <div className="text-xs text-zinc-500 mb-4">This is database/query-level evidence when present in the report. It is different from step timing: step timing is whole request time; query timing is DB time. It may be unavailable or partial depending on instrumentation.</div>

              {!sqlEvidence.length && <div className="text-sm text-zinc-500">No SQL evidence in this report.</div>}

              {sqlEvidence.map((ev: any, i: number) => (
                <div key={i} className="mb-4 border border-edge rounded-lg overflow-hidden">
                  <div className="px-4 py-3 bg-bg-soft/60 flex flex-wrap items-center gap-3">
                    <span className="font-medium text-zinc-200">{ev.scenario || 'Scenario'}</span>
                    <Badge>{ev.version || 'version'}</Badge>
                    <Badge tone={ev.available ? 'ok' : 'warn'}>{ev.available ? 'Available' : 'Unavailable'}</Badge>
                    <span className="text-xs text-zinc-500">Source: {ev.source || '—'}</span>
                  </div>
                  <div className="p-4 grid md:grid-cols-4 gap-3 text-sm">
                    <div className="bg-bg-soft rounded-lg p-3"><div className="text-xs text-zinc-500">Query count delta</div><div className="text-zinc-200 font-mono">{ev.queryInstrumentationAvailable ? ev.queryCountDelta : 'unavailable'}</div></div>
                    <div className="bg-bg-soft rounded-lg p-3"><div className="text-xs text-zinc-500">Commits</div><div className="text-zinc-200 font-mono">{ev.commitDelta ?? '—'}</div></div>
                    <div className="bg-bg-soft rounded-lg p-3"><div className="text-xs text-zinc-500">Rollbacks</div><div className="text-zinc-200 font-mono">{ev.rollbackDelta ?? '—'}</div></div>
                    <div className="bg-bg-soft rounded-lg p-3"><div className="text-xs text-zinc-500">Statements captured</div><div className="text-zinc-200 font-mono">{ev.statements?.length ?? 0}</div></div>
                  </div>
                  {ev.statements?.length > 0 && (
                    <div className="px-4 pb-4 overflow-auto">
                      <table className="w-full text-sm">
                        <thead className="bg-bg-soft text-xs uppercase text-zinc-400"><tr><th className="p-2 text-left">Query</th><th className="p-2 text-right">Calls</th><th className="p-2 text-right">Total time (ms)</th><th className="p-2 text-right">Rows</th></tr></thead>
                        <tbody>
                          {ev.statements.map((s: any, j: number) => (
                            <tr key={j} className="border-t border-edge align-top">
                              <td className="p-2 font-mono text-xs text-zinc-300 break-all max-w-xl">{s.query || '—'}</td>
                              <td className="p-2 text-right font-mono text-zinc-300">{s.calls ?? '—'}</td>
                              <td className="p-2 text-right font-mono text-violet-300">{s.totalTimeMs ?? '—'}</td>
                              <td className="p-2 text-right font-mono text-zinc-300">{s.rows ?? '—'}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}
                  {ev.limitations && <div className="px-4 pb-4 text-xs text-zinc-500">Note: {ev.limitations}</div>}
                </div>
              ))}
            </Card>
          </Section>
        </>
      )}
    </div>
  );
}
