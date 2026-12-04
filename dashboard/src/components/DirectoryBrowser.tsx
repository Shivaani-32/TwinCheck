import { useEffect, useState } from 'react';
import { Folder, FolderUp, X, Check } from 'lucide-react';
import { api } from '../api';
import type { BrowseResponse } from '../types';

export default function DirectoryBrowser({ open, initialPath, onClose, onSelect }: { open: boolean; initialPath?: string; onClose: () => void; onSelect: (path: string) => void }) {
  const [data, setData] = useState<BrowseResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [manual, setManual] = useState(initialPath || '');

  const load = async (p?: string) => {
    setLoading(true); setError(null);
    try {
      const r = await api.browse(p);
      setData(r);
      setManual(r.path);
    } catch (e: any) { setError(e.message); }
    finally { setLoading(false); }
  };

  useEffect(() => { if (open) load(initialPath); }, [open, initialPath]);

  if (!open) return null;
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/60 backdrop-blur-sm">
      <div className="card w-full max-w-3xl max-h-[80vh] flex flex-col">
        <div className="flex items-center justify-between p-4 border-b border-edge">
          <div>
            <div className="font-semibold text-zinc-100">Select Directory</div>
            <div className="text-xs text-zinc-500">Browse within approved roots or enter an absolute path.</div>
          </div>
          <button className="btn-ghost p-2" onClick={onClose}><X className="w-4 h-4" /></button>
        </div>
        <div className="p-4 border-b border-edge space-y-2">
          <div className="flex gap-2">
            <input className="input font-mono text-xs" value={manual} onChange={e => setManual(e.target.value)} placeholder="/absolute/path" />
            <button className="btn-secondary" onClick={() => load(manual)}>Go</button>
            <button className="btn-primary" onClick={() => onSelect(manual)} disabled={!manual.trim()}><Check className="w-4 h-4" />Select</button>
          </div>
          {error && <div className="text-xs text-bad">{error}</div>}
          {data && <div className="text-xs text-zinc-500 font-mono break-all">{data.path}</div>}
        </div>
        <div className="flex-1 overflow-auto p-2">
          {loading && <div className="p-4 text-sm text-zinc-500">Loading…</div>}
          {data?.parent && (
            <button className="w-full flex items-center gap-2 px-3 py-2 rounded-lg hover:bg-bg-raised text-sm text-zinc-300" onClick={() => load(data.parent!)}>
              <FolderUp className="w-4 h-4 text-zinc-500" /> ..
            </button>
          )}
          {data?.entries.map(e => (
            <div key={e.path} className="flex items-center gap-2 px-3 py-2 rounded-lg hover:bg-bg-raised group">
              <button className="flex-1 flex items-center gap-2 text-left text-sm text-zinc-200 min-w-0" onClick={() => load(e.path)}>
                <Folder className="w-4 h-4 text-accent-soft shrink-0" />
                <span className="truncate">{e.name}</span>
              </button>
              <button className="btn-ghost px-2 py-1 text-xs opacity-0 group-hover:opacity-100" onClick={() => onSelect(e.path)}>Select</button>
            </div>
          ))}
          {data && data.entries.length === 0 && !loading && <div className="p-4 text-sm text-zinc-500">No subdirectories.</div>}
        </div>
      </div>
    </div>
  );
}
