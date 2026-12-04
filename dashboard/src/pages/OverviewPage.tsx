import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { Activity, AlertTriangle, CheckCircle2, Clock3, FolderOpen, Play, ArrowRight } from 'lucide-react';
import { api } from '../api';
import type { ReportListItem } from '../types';
import { Badge, Card, EmptyState, PageHeader, StatCard } from '../components/ui';
import { fmtShortDate, fmtDuration, compactPath } from '../utils';
import { ResponsiveContainer, AreaChart, Area, XAxis, YAxis, Tooltip, CartesianGrid, BarChart, Bar } from 'recharts';

export default function OverviewPage() {
  const [reports, setReports] = useState<ReportListItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api.listReports().then(r => setReports(r.reports || [])).catch(e => setError(e.message)).finally(() => setLoading(false));
  }, []);

  const stats = useMemo(() => {
    const total = reports.length;
    const regressions = reports.filter(r => r.summary?.regressionDetected).length;
    const clean = reports.filter(r => r.summary && !r.summary.regressionDetected).length;
    const diffs = reports.reduce((a, r) => a + (r.summary?.differenceCount || 0), 0);
    return { total, regressions, clean, diffs };
  }, [reports]);

  const trend = useMemo(() => {
    return [...reports].reverse().slice(-12).map((r, i) => ({
      name: r.runId.replace(/^run-/, '').slice(0, 13),
      differences: r.summary?.differenceCount ?? 0,
      steps: r.summary?.stepsExecuted ?? 0,
      scenarios: r.summary?.scenariosExecuted ?? 0,
      idx: i + 1,
    }));
  }, [reports]);

  const recent = reports.slice(0, 8);

  return (
    <div>
      <PageHeader
        title="Overview"
        subtitle="Live view of TwinCheck comparison runs, regression signals, and recent report evidence from your workspace."
        actions={<Link to="/compare" className="btn-primary"><Play className="w-4 h-4" />New Comparison</Link>}
      />

      {error && <Card className="p-4 mb-6 border-bad/30 text-bad text-sm">{error}</Card>}

      <div className="grid grid-cols-2 xl:grid-cols-4 gap-4 mb-6">
        <StatCard label="Total Runs" value={stats.total} sub="Reports found in workspace" />
        <StatCard label="Clean Runs" value={stats.clean} sub="No regression detected" tone="ok" />
        <StatCard label="Regressions" value={stats.regressions} sub="Runs with detected differences" tone={stats.regressions ? 'bad' : 'ok'} />
        <StatCard label="Total Differences" value={stats.diffs} sub="Across listed reports" tone={stats.diffs ? 'warn' : 'ok'} />
      </div>

      <div className="grid xl:grid-cols-5 gap-4 mb-6">
        <Card className="xl:col-span-3 p-5">
          <div className="flex items-center justify-between mb-4">
            <div>
              <div className="text-sm font-semibold text-zinc-200">Difference Trend</div>
              <div className="text-xs text-zinc-500">Recent runs from actual report summaries</div>
            </div>
            <Activity className="w-4 h-4 text-accent" />
          </div>
          {trend.length > 0 ? (
            <div className="h-72">
              <ResponsiveContainer width="100%" height="100%">
                <AreaChart data={trend} margin={{ left: -20, right: 10, top: 10, bottom: 0 }}>
                  <defs>
                    <linearGradient id="diffGrad" x1="0" y1="0" x2="0" y2="1">
                      <stop offset="5%" stopColor="#8b5cf6" stopOpacity={0.45} />
                      <stop offset="95%" stopColor="#8b5cf6" stopOpacity={0} />
                    </linearGradient>
                  </defs>
                  <CartesianGrid strokeDasharray="3 3" stroke="#27272f" />
                  <XAxis dataKey="name" tick={{ fill: '#71717a', fontSize: 11 }} />
                  <YAxis tick={{ fill: '#71717a', fontSize: 11 }} allowDecimals={false} />
                  <Tooltip contentStyle={{ background: '#16161a', border: '1px solid #27272f', borderRadius: 8, color: '#e4e4e7' }} />
                  <Area type="monotone" dataKey="differences" stroke="#8b5cf6" fill="url(#diffGrad)" strokeWidth={2} name="Differences" />
                </AreaChart>
              </ResponsiveContainer>
            </div>
          ) : <div className="h-72 flex items-center justify-center text-sm text-zinc-500">{loading ? 'Loading reports…' : 'No report data available yet.'}</div>}
        </Card>

        <Card className="xl:col-span-2 p-5">
          <div className="flex items-center justify-between mb-4">
            <div>
              <div className="text-sm font-semibold text-zinc-200">Run Volume</div>
              <div className="text-xs text-zinc-500">Scenarios and steps executed</div>
            </div>
          </div>
          {trend.length > 0 ? (
            <div className="h-72">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={trend} margin={{ left: -20, right: 10, top: 10, bottom: 0 }}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#27272f" />
                  <XAxis dataKey="name" tick={{ fill: '#71717a', fontSize: 11 }} />
                  <YAxis tick={{ fill: '#71717a', fontSize: 11 }} allowDecimals={false} />
                  <Tooltip contentStyle={{ background: '#16161a', border: '1px solid #27272f', borderRadius: 8, color: '#e4e4e7' }} />
                  <Bar dataKey="scenarios" fill="#6d28d9" radius={[4,4,0,0]} name="Scenarios" />
                  <Bar dataKey="steps" fill="#a78bfa" radius={[4,4,0,0]} name="Steps" />
                </BarChart>
              </ResponsiveContainer>
            </div>
          ) : <div className="h-72 flex items-center justify-center text-sm text-zinc-500">{loading ? 'Loading…' : 'No data.'}</div>}
        </Card>
      </div>

      <div className="flex items-center justify-between mb-3">
        <h2 className="text-sm font-semibold uppercase tracking-wider text-zinc-300">Recent Runs</h2>
        <Link to="/history" className="text-xs text-accent hover:text-accent-soft flex items-center gap-1">View all <ArrowRight className="w-3 h-3" /></Link>
      </div>

      {recent.length === 0 && !loading ? (
        <EmptyState title="No reports found" description="Run a comparison or point Settings to a reports directory containing TwinCheck report.json files." action={<Link to="/compare" className="btn-primary"><Play className="w-4 h-4" />Start Comparison</Link>} />
      ) : (
        <div className="grid gap-3">
          {recent.map(r => (
            <Link key={r.runId} to={`/results/${encodeURIComponent(r.runId)}`} className="card card-hover p-4 flex flex-col md:flex-row md:items-center gap-4">
              <div className={`w-10 h-10 rounded-lg flex items-center justify-center ${r.summary?.regressionDetected ? 'bg-bad/10 text-bad' : 'bg-ok/10 text-ok'}`}>
                {r.summary?.regressionDetected ? <AlertTriangle className="w-5 h-5" /> : <CheckCircle2 className="w-5 h-5" />}
              </div>
              <div className="flex-1 min-w-0">
                <div className="flex items-center gap-2 flex-wrap">
                  <span className="font-medium text-zinc-100">{r.runId}</span>
                  {r.summary && <Badge tone={r.summary.regressionDetected ? 'bad' : 'ok'}>{r.summary.regressionDetected ? 'Regression' : 'Clean'}</Badge>}
                </div>
                <div className="text-xs text-zinc-500 mt-1 flex flex-wrap gap-x-4 gap-y-1">
                  <span className="flex items-center gap-1"><Clock3 className="w-3 h-3" />{fmtShortDate(r.startedAt || r.mtime)}</span>
                  <span className="flex items-center gap-1"><FolderOpen className="w-3 h-3" />{compactPath(r.oldSource, 34)} → {compactPath(r.newSource, 34)}</span>
                </div>
              </div>
              <div className="flex items-center gap-6 text-sm">
                <div className="text-right"><div className="text-zinc-400 text-xs">Differences</div><div className={r.summary?.differenceCount ? 'text-warn font-semibold' : 'text-zinc-200'}>{r.summary?.differenceCount ?? '—'}</div></div>
                <div className="text-right"><div className="text-zinc-400 text-xs">Steps</div><div className="text-zinc-200">{r.summary?.stepsExecuted ?? '—'}</div></div>
                <div className="text-right hidden sm:block"><div className="text-zinc-400 text-xs">Duration</div><div className="text-zinc-200">{fmtDuration(r.startedAt, r.finishedAt)}</div></div>
              </div>
            </Link>
          ))}
        </div>
      )}
    </div>
  );
}
