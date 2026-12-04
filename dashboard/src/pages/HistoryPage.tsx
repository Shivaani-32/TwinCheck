import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { Clock3, FolderOpen, GitCompareArrows } from 'lucide-react';
import { api } from '../api';
import type { ReportListItem } from '../types';
import { Badge, Card, EmptyState, PageHeader, Section, StatCard } from '../components/ui';
import { fmtShortDate, fmtDuration, compactPath } from '../utils';

export default function HistoryPage() {
  const [reports, setReports] = useState<ReportListItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [left, setLeft] = useState('');
  const [right, setRight] = useState('');

  useEffect(() => { api.listReports().then(r => setReports(r.reports || [])).catch(e => setError(e.message)).finally(() => setLoading(false)); }, []);

  const leftReport = useMemo(() => reports.find(r => r.runId === left), [reports, left]);
  const rightReport = useMemo(() => reports.find(r => r.runId === right), [reports, right]);

  return (
    <div>
      <PageHeader title="History" subtitle="Previous TwinCheck report files from the configured reports directory. Open any report or compare two stored report summaries." />
      {error && <Card className="p-4 mb-6 border-bad/30 text-bad text-sm">{error}</Card>}

      <Section title="Compare Stored Reports">
        <Card className="p-5">
          <div className="grid md:grid-cols-2 gap-4 mb-4">
            <div><label className="label">Report A</label><select className="input" value={left} onChange={e => setLeft(e.target.value)}><option value="">Select report…</option>{reports.map(r => <option key={r.runId} value={r.runId}>{r.runId}</option>)}</select></div>
            <div><label className="label">Report B</label><select className="input" value={right} onChange={e => setRight(e.target.value)}><option value="">Select report…</option>{reports.map(r => <option key={r.runId} value={r.runId}>{r.runId}</option>)}</select></div>
          </div>
          {leftReport && rightReport ? (
            <div className="overflow-auto border border-edge rounded-lg">
              <table className="w-full text-sm">
                <thead className="bg-bg-soft text-xs uppercase text-zinc-400"><tr><th className="p-3 text-left">Metric</th><th className="p-3 text-left">{leftReport.runId}</th><th className="p-3 text-left">{rightReport.runId}</th></tr></thead>
                <tbody className="text-zinc-300">
                  {[
                    ['Started', fmtShortDate(leftReport.startedAt || leftReport.mtime), fmtShortDate(rightReport.startedAt || rightReport.mtime)],
                    ['Duration', fmtDuration(leftReport.startedAt, leftReport.finishedAt), fmtDuration(rightReport.startedAt, rightReport.finishedAt)],
                    ['Scenarios', String(leftReport.summary?.scenariosExecuted ?? '—'), String(rightReport.summary?.scenariosExecuted ?? '—')],
                    ['Steps', String(leftReport.summary?.stepsExecuted ?? '—'), String(rightReport.summary?.stepsExecuted ?? '—')],
                    ['Differences', String(leftReport.summary?.differenceCount ?? '—'), String(rightReport.summary?.differenceCount ?? '—')],
                    ['Regression', leftReport.summary?.regressionDetected ? 'Yes' : leftReport.summary ? 'No' : '—', rightReport.summary?.regressionDetected ? 'Yes' : rightReport.summary ? 'No' : '—'],
                    ['Old source', compactPath(leftReport.oldSource, 45), compactPath(rightReport.oldSource, 45)],
                    ['New source', compactPath(leftReport.newSource, 45), compactPath(rightReport.newSource, 45)],
                  ].map(([k, a, b]) => <tr key={k as string} className="border-t border-edge"><td className="p-3 text-zinc-400">{k}</td><td className="p-3">{a}</td><td className="p-3">{b}</td></tr>)}
                </tbody>
              </table>
            </div>
          ) : <div className="text-sm text-zinc-500 flex items-center gap-2"><GitCompareArrows className="w-4 h-4" />Select two reports to compare their stored summaries.</div>}
        </Card>
      </Section>

      <Section title="All Reports">
        {loading ? <Card className="p-8 text-center text-zinc-400">Loading reports…</Card> : reports.length === 0 ? <EmptyState title="No reports found" description="No report.json files were found in the configured reports directory." /> : (
          <div className="grid gap-3">
            {reports.map(r => (
              <Card key={r.runId} className="p-4 flex flex-col md:flex-row md:items-center gap-4 card-hover">
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2 flex-wrap"><span className="font-medium text-zinc-100">{r.runId}</span>{r.summary && <Badge tone={r.summary.regressionDetected ? 'bad' : 'ok'}>{r.summary.regressionDetected ? 'Regression' : 'Clean'}</Badge>}</div>
                  <div className="text-xs text-zinc-500 mt-1 flex flex-wrap gap-x-4 gap-y-1">
                    <span className="flex items-center gap-1"><Clock3 className="w-3 h-3" />{fmtShortDate(r.startedAt || r.mtime)}</span>
                    <span className="flex items-center gap-1"><FolderOpen className="w-3 h-3" />{compactPath(r.oldSource, 30)} → {compactPath(r.newSource, 30)}</span>
                  </div>
                </div>
                <div className="flex items-center gap-4 text-sm">
                  <div className="text-right"><div className="text-xs text-zinc-500">Diffs</div><div className={r.summary?.differenceCount ? 'text-warn font-semibold' : 'text-zinc-200'}>{r.summary?.differenceCount ?? '—'}</div></div>
                  <div className="text-right"><div className="text-xs text-zinc-500">Duration</div><div className="text-zinc-200">{fmtDuration(r.startedAt, r.finishedAt)}</div></div>
                  <Link to={`/results/${encodeURIComponent(r.runId)}`} className="btn-secondary">Open</Link>
                </div>
              </Card>
            ))}
          </div>
        )}
      </Section>
    </div>
  );
}
