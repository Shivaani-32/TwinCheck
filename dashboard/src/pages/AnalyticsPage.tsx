import { useEffect, useMemo, useState } from 'react';
import { useParams } from 'react-router-dom';
import { api } from '../api';
import type { ReportListItem, RunReport } from '../types';
import { Card, EmptyState, PageHeader, Section, Badge } from '../components/ui';
import { ResponsiveContainer, BarChart, Bar, XAxis, YAxis, Tooltip, CartesianGrid, PieChart, Pie, Cell, RadarChart, Radar, PolarGrid, PolarAngleAxis, PolarRadiusAxis, LineChart, Line, Legend, AreaChart, Area } from 'recharts';

const COLORS = ['#8b5cf6', '#a78bfa', '#c4b5fd', '#f87171', '#fbbf24', '#34d399', '#60a5fa', '#f472b6'];

export default function AnalyticsPage() {
  const { runId } = useParams();
  const [reports, setReports] = useState<ReportListItem[]>([]);
  const [selected, setSelected] = useState<string | undefined>(runId);
  const [report, setReport] = useState<RunReport | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => { api.listReports().then(r => setReports(r.reports || [])).catch(() => {}); }, []);
  useEffect(() => { if (runId) setSelected(runId); }, [runId]);
  useEffect(() => { if (!selected && reports.length) setSelected(reports[0].runId); }, [selected, reports]);
  useEffect(() => { if (!selected) { setReport(null); return; } setLoading(true); api.getReport(selected).then(setReport).catch(() => setReport(null)).finally(() => setLoading(false)); }, [selected]);

  const dbDiffs = useMemo(() => (report?.databaseResults || []).flatMap(r => r.differences || []), [report]);
  const allDiffs = useMemo(() => [...(report?.differences || []), ...dbDiffs], [report, dbDiffs]);

  const categoryData = useMemo(() => {
    const m = new Map<string, number>();
    for (const d of allDiffs) { const k = d.category || 'UNKNOWN'; m.set(k, (m.get(k) || 0) + 1); }
    return [...m.entries()].map(([name, value]) => ({ name, value }));
  }, [allDiffs]);

  const scenarioData = useMemo(() => (report?.scenarios || []).map(s => ({
    name: (s.name || 'scenario').slice(0, 18),
    differences: (s.steps || []).reduce((a, st) => a + (st.differences?.length || 0), 0),
    steps: s.steps?.length || 0,
  })), [report]);

  const phaseRadar = useMemo(() => {
    if (!report) return [];
    const http = (report.differences?.length || 0) > 0 ? 40 : 100;
    const db = dbDiffs.length > 0 ? 40 : 100;
    const adv = (report.scenarios || []).some(s => /adversarial|concurrent|retry|boundary/i.test(s.name || '')) ? ((report.scenarios || []).some(s => (s.steps||[]).some(st => (st.differences||[]).length)) ? 40 : 100) : 20;
    const mig = !report.migrationAware ? 20 : report.finalAssessment?.overallUpgradeVerdict === 'SAFE' ? 100 : report.finalAssessment?.overallUpgradeVerdict === 'UNSAFE' ? 30 : 60;
    const imp = !report.impactEvidencePack ? 20 : (report.impactEvidencePack.correlations?.length || 0) > 0 ? 65 : 100;
    const redis = !report.stateCompatibility?.enabled ? 20 : (report.stateCompatibility.entries || []).some((e: any) => e.verdict === 'FAIL') ? 35 : (report.stateCompatibility.entries || []).some((e: any) => e.verdict === 'INCONCLUSIVE') ? 60 : 100;
    const op = !report.operationalResilience?.enabled ? 20 : report.operationalResilience.verdict === 'PASS' ? 100 : report.operationalResilience.verdict === 'FAIL' ? 35 : 55;
    return [
      { phase: 'HTTP', score: http, full: 100 },
      { phase: 'DB', score: db, full: 100 },
      { phase: 'Adversarial', score: adv, full: 100 },
      { phase: 'Migration', score: mig, full: 100 },
      { phase: 'Impact', score: imp, full: 100 },
      { phase: 'Redis', score: redis, full: 100 },
      { phase: 'Operational', score: op, full: 100 },
    ];
  }, [report, dbDiffs.length]);

  const historyTrend = useMemo(() => [...reports].reverse().slice(-15).map(r => ({
    name: r.runId.replace(/^run-/, '').slice(9, 15),
    differences: r.summary?.differenceCount ?? 0,
    steps: r.summary?.stepsExecuted ?? 0,
  })), [reports]);

  const verdictPie = useMemo(() => {
    const clean = reports.filter(r => r.summary && !r.summary.regressionDetected).length;
    const reg = reports.filter(r => r.summary?.regressionDetected).length;
    const unknown = reports.length - clean - reg;
    return [{ name: 'Clean', value: clean }, { name: 'Regression', value: reg }, { name: 'Unknown', value: unknown }].filter(x => x.value > 0);
  }, [reports]);

  const opMetrics = useMemo(() => {
    const op = report?.operationalResilience;
    if (!op?.enabled) return [];
    return (op.comparisons || []).filter((c: any) => c.status === 'COMPARED').slice(0, 10).map((c: any) => ({
      name: String(c.metric || '').slice(0, 20),
      old: Number(c.oldValue || 0),
      new: Number(c.newValue || 0),
    }));
  }, [report]);

  const tooltipStyle = { background: '#16161a', border: '1px solid #27272f', borderRadius: 8, color: '#e4e4e7' };

  return (
    <div>
      <PageHeader title="Analytics" subtitle="Visual analysis from actual TwinCheck report measurements. Charts reflect report data only; unavailable measurements are not fabricated." />
      <Card className="p-4 mb-6 flex flex-col md:flex-row gap-3 md:items-center">
        <label className="text-sm text-zinc-400">Report</label>
        <select className="input md:max-w-xl" value={selected || ''} onChange={e => setSelected(e.target.value)}>
          <option value="">Select a report…</option>
          {reports.map(r => <option key={r.runId} value={r.runId}>{r.runId}</option>)}
        </select>
        {report?.summary && <div className="text-xs text-zinc-500 flex gap-2 items-center"><Badge tone={report.summary.regressionDetected ? 'bad' : 'ok'}>{report.summary.regressionDetected ? 'Regression' : 'Clean'}</Badge>{report.summary.differenceCount} diff(s)</div>}
      </Card>

      {loading && <Card className="p-8 text-center text-zinc-400">Loading analytics…</Card>}
      {!loading && !report && <EmptyState title="No report selected" description="Select a report to visualize its actual measurements." />}

      {report && (
        <>
          <div className="grid xl:grid-cols-2 gap-4 mb-6">
            <Card className="p-5">
              <div className="text-sm font-semibold text-zinc-200 mb-1">Phase Health Radar</div>
              <div className="text-xs text-zinc-500 mb-4">Score is a visualization aid: 100=pass, lower=issues/inconclusive, 20=not run. Read phase details in Results.</div>
              <div className="h-80">
                <ResponsiveContainer width="100%" height="100%">
                  <RadarChart data={phaseRadar}>
                    <PolarGrid stroke="#27272f" />
                    <PolarAngleAxis dataKey="phase" tick={{ fill: '#a1a1aa', fontSize: 11 }} />
                    <PolarRadiusAxis tick={{ fill: '#71717a', fontSize: 10 }} domain={[0, 100]} />
                    <Radar name="Health" dataKey="score" stroke="#8b5cf6" fill="#8b5cf6" fillOpacity={0.35} strokeWidth={2} />
                    <Tooltip contentStyle={tooltipStyle} />
                  </RadarChart>
                </ResponsiveContainer>
              </div>
            </Card>

            <Card className="p-5">
              <div className="text-sm font-semibold text-zinc-200 mb-1">Difference Categories</div>
              <div className="text-xs text-zinc-500 mb-4">Where differences occurred, grouped by actual report category.</div>
              <div className="h-80">
                {categoryData.length ? (
                  <ResponsiveContainer width="100%" height="100%">
                    <PieChart>
                      <Pie data={categoryData} dataKey="value" nameKey="name" innerRadius={70} outerRadius={110} paddingAngle={3} label={({ name, value }) => `${name}: ${value}`}>
                        {categoryData.map((_, i) => <Cell key={i} fill={COLORS[i % COLORS.length]} />)}
                      </Pie>
                      <Tooltip contentStyle={tooltipStyle} />
                    </PieChart>
                  </ResponsiveContainer>
                ) : <div className="h-full flex items-center justify-center text-zinc-500 text-sm">No differences in this report.</div>}
              </div>
            </Card>
          </div>

          <div className="grid xl:grid-cols-2 gap-4 mb-6">
            <Card className="p-5">
              <div className="text-sm font-semibold text-zinc-200 mb-1">Scenario Differences</div>
              <div className="text-xs text-zinc-500 mb-4">Differences and step count per scenario in the selected report.</div>
              <div className="h-80">
                {scenarioData.length ? (
                  <ResponsiveContainer width="100%" height="100%">
                    <BarChart data={scenarioData} margin={{ left: -20, right: 10, top: 10, bottom: 0 }}>
                      <CartesianGrid strokeDasharray="3 3" stroke="#27272f" />
                      <XAxis dataKey="name" tick={{ fill: '#71717a', fontSize: 10 }} />
                      <YAxis tick={{ fill: '#71717a', fontSize: 11 }} allowDecimals={false} />
                      <Tooltip contentStyle={tooltipStyle} />
                      <Legend />
                      <Bar dataKey="differences" fill="#f87171" radius={[4,4,0,0]} name="Differences" />
                      <Bar dataKey="steps" fill="#8b5cf6" radius={[4,4,0,0]} name="Steps" />
                    </BarChart>
                  </ResponsiveContainer>
                ) : <div className="h-full flex items-center justify-center text-zinc-500 text-sm">No scenario data.</div>}
              </div>
            </Card>

            <Card className="p-5">
              <div className="text-sm font-semibold text-zinc-200 mb-1">Workspace Run Trend</div>
              <div className="text-xs text-zinc-500 mb-4">Recent report summaries across the workspace (actual stored reports).</div>
              <div className="h-80">
                {historyTrend.length ? (
                  <ResponsiveContainer width="100%" height="100%">
                    <AreaChart data={historyTrend} margin={{ left: -20, right: 10, top: 10, bottom: 0 }}>
                      <defs><linearGradient id="g1" x1="0" y1="0" x2="0" y2="1"><stop offset="5%" stopColor="#8b5cf6" stopOpacity={0.35}/><stop offset="95%" stopColor="#8b5cf6" stopOpacity={0}/></linearGradient></defs>
                      <CartesianGrid strokeDasharray="3 3" stroke="#27272f" />
                      <XAxis dataKey="name" tick={{ fill: '#71717a', fontSize: 10 }} />
                      <YAxis tick={{ fill: '#71717a', fontSize: 11 }} allowDecimals={false} />
                      <Tooltip contentStyle={tooltipStyle} />
                      <Legend />
                      <Area type="monotone" dataKey="differences" stroke="#f87171" fill="rgba(248,113,113,0.12)" name="Differences" />
                      <Area type="monotone" dataKey="steps" stroke="#8b5cf6" fill="url(#g1)" name="Steps" />
                    </AreaChart>
                  </ResponsiveContainer>
                ) : <div className="h-full flex items-center justify-center text-zinc-500 text-sm">No history.</div>}
              </div>
            </Card>
          </div>

          <div className="grid xl:grid-cols-3 gap-4 mb-6">
            <Card className="p-5">
              <div className="text-sm font-semibold text-zinc-200 mb-1">Run Outcomes</div>
              <div className="text-xs text-zinc-500 mb-4">Clean vs regression across stored reports.</div>
              <div className="h-64">
                {verdictPie.length ? (
                  <ResponsiveContainer width="100%" height="100%">
                    <PieChart><Pie data={verdictPie} dataKey="value" nameKey="name" outerRadius={90} label>{verdictPie.map((_, i) => <Cell key={i} fill={[ '#34d399', '#f87171', '#71717a'][i % 3]} />)}</Pie><Tooltip contentStyle={tooltipStyle} /><Legend /></PieChart>
                  </ResponsiveContainer>
                ) : <div className="h-full flex items-center justify-center text-zinc-500 text-sm">No report summaries.</div>}
              </div>
            </Card>

            <Card className="p-5 xl:col-span-2">
              <div className="text-sm font-semibold text-zinc-200 mb-1">Operational Metrics (Old vs New)</div>
              <div className="text-xs text-zinc-500 mb-4">Only compared metrics from Phase 7 report are shown. Unavailable metrics are omitted.</div>
              <div className="h-64">
                {opMetrics.length ? (
                  <ResponsiveContainer width="100%" height="100%">
                    <BarChart data={opMetrics} margin={{ left: -20, right: 10, top: 10, bottom: 30 }}>
                      <CartesianGrid strokeDasharray="3 3" stroke="#27272f" />
                      <XAxis dataKey="name" tick={{ fill: '#71717a', fontSize: 10 }} angle={-20} textAnchor="end" interval={0} height={50} />
                      <YAxis tick={{ fill: '#71717a', fontSize: 11 }} />
                      <Tooltip contentStyle={tooltipStyle} />
                      <Legend />
                      <Bar dataKey="old" fill="#60a5fa" name="Old" radius={[4,4,0,0]} />
                      <Bar dataKey="new" fill="#8b5cf6" name="New" radius={[4,4,0,0]} />
                    </BarChart>
                  </ResponsiveContainer>
                ) : <div className="h-full flex items-center justify-center text-zinc-500 text-sm">No compared operational metrics in this report.</div>}
              </div>
            </Card>
          </div>
        </>
      )}
    </div>
  );
}
