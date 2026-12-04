import type { BrowseResponse, ProjectValidation, ReportListItem, RunRecord, RunReport, Settings } from './types';

async function request<T>(url: string, init?: RequestInit): Promise<T> {
  const res = await fetch(url, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(init?.headers || {}),
    },
  });
  if (!res.ok) {
    let msg = `${res.status} ${res.statusText}`;
    try {
      const body = await res.json();
      if (body?.error) msg = body.error;
    } catch {}
    throw new Error(msg);
  }
  const ct = res.headers.get('content-type') || '';
  if (ct.includes('application/json')) return res.json() as Promise<T>;
  return (await res.text()) as unknown as T;
}

export const api = {
  getSettings: () => request<Settings>('/api/settings'),
  saveSettings: (settings: Settings) => request<Settings>('/api/settings', { method: 'PUT', body: JSON.stringify(settings) }),
  browse: (path?: string) => request<BrowseResponse>('/api/browse', { method: 'POST', body: JSON.stringify({ path }) }),
  validateProject: (path: string) => request<ProjectValidation>('/api/validate-project', { method: 'POST', body: JSON.stringify({ path }) }),
  listReports: () => request<{ reports: ReportListItem[]; reportsDir: string }>('/api/reports'),
  getReport: (runId: string) => request<RunReport>(`/api/reports/${encodeURIComponent(runId)}`),
  reportFileUrl: (runId: string, name: string) => `/api/reports/${encodeURIComponent(runId)}/file/${encodeURIComponent(name)}`,
  listReportLogs: (runId: string) => request<{ logs: { name: string; size: number; mtime: string }[] }>(`/api/reports/${encodeURIComponent(runId)}/logs`),
  getReportLog: (runId: string, name: string) => request<string>(`/api/reports/${encodeURIComponent(runId)}/logs/${encodeURIComponent(name)}`),
  startRun: (body: Record<string, unknown>) => request<{ runId: string; status: string }>('/api/runs', { method: 'POST', body: JSON.stringify(body) }),
  getRun: (id: string) => request<RunRecord>(`/api/runs/${encodeURIComponent(id)}`),
  getRunLogs: (id: string, after = 0) => request<{ logs: string[]; next: number; total: number; status: string }>(`/api/runs/${encodeURIComponent(id)}/logs?after=${after}`),
  cancelRun: (id: string) => request<{ ok: boolean; status: string }>(`/api/runs/${encodeURIComponent(id)}/cancel`, { method: 'POST' }),
};
