export function cn(...parts: Array<string | false | null | undefined>) {
  return parts.filter(Boolean).join(' ');
}

export function fmtDate(value?: string | null) {
  if (!value) return '—';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return value;
  return d.toLocaleString();
}

export function fmtShortDate(value?: string | null) {
  if (!value) return '—';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return value;
  return d.toLocaleDateString(undefined, { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' });
}

export function fmtDuration(start?: string | null, end?: string | null) {
  if (!start || !end) return '—';
  const ms = new Date(end).getTime() - new Date(start).getTime();
  if (!Number.isFinite(ms) || ms < 0) return '—';
  if (ms < 1000) return `${ms}ms`;
  const s = Math.round(ms / 1000);
  if (s < 60) return `${s}s`;
  const m = Math.floor(s / 60);
  const rs = s % 60;
  return `${m}m ${rs}s`;
}

export function compactPath(p?: string | null, max = 56) {
  if (!p) return '—';
  if (p.length <= max) return p;
  return '…' + p.slice(p.length - max + 1);
}

export function verdictTone(verdict?: string | boolean | null) {
  if (verdict === true) return 'bad';
  if (verdict === false) return 'ok';
  const v = String(verdict || '').toUpperCase();
  if (['PASS', 'SAFE', 'OK', 'COMPARED', 'MATCH'].includes(v)) return 'ok';
  if (['FAIL', 'UNSAFE', 'REGRESSION_DETECTED', 'MISMATCH'].includes(v)) return 'bad';
  if (['WARN', 'WARNING', 'INCONCLUSIVE', 'UNAVAILABLE', 'NOT_RUN', 'UNKNOWN'].includes(v)) return 'warn';
  return 'neutral';
}
