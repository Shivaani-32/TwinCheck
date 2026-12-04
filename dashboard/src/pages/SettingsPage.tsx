import { useEffect, useState } from 'react';
import { Save, RefreshCw } from 'lucide-react';
import { api } from '../api';
import type { Settings } from '../types';
import { Card, PageHeader, Section } from '../components/ui';

export default function SettingsPage() {
  const [settings, setSettings] = useState<Settings | null>(null);
  const [saving, setSaving] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);

  const load = async () => {
    setErr(null);
    try { setSettings(await api.getSettings()); } catch (e: any) { setErr(e.message); }
  };
  useEffect(() => { load(); }, []);

  const save = async () => {
    if (!settings) return;
    setSaving(true); setMsg(null); setErr(null);
    try { setSettings(await api.saveSettings(settings)); setMsg('Settings saved.'); }
    catch (e: any) { setErr(e.message); }
    finally { setSaving(false); }
  };

  const update = (k: keyof Settings, v: any) => setSettings(s => s ? { ...s, [k]: v } : s);

  return (
    <div>
      <PageHeader title="Settings" subtitle="Configure dashboard connection, workspace paths, and engine location. These settings do not change TwinCheck engine defaults or verification behavior." actions={<button className="btn-secondary" onClick={load}><RefreshCw className="w-4 h-4" />Reload</button>} />
      {msg && <Card className="p-4 mb-6 border-ok/30 text-ok text-sm">{msg}</Card>}
      {err && <Card className="p-4 mb-6 border-bad/30 text-bad text-sm">{err}</Card>}
      {!settings ? <Card className="p-8 text-center text-zinc-400">Loading settings…</Card> : (
        <div className="space-y-6 max-w-4xl">
          <Card className="p-5">
            <Section title="Engine & Workspace">
              <div className="grid gap-4">
                <div><label className="label">Workspace Root</label><input className="input font-mono text-xs" value={settings.workspaceRoot} onChange={e => update('workspaceRoot', e.target.value)} /></div>
                <div><label className="label">Reports Directory</label><input className="input font-mono text-xs" value={settings.reportsDir} onChange={e => update('reportsDir', e.target.value)} /></div>
                <div><label className="label">TwinCheck Engine Jar</label><input className="input font-mono text-xs" value={settings.engineJar} onChange={e => update('engineJar', e.target.value)} /></div>
              </div>
            </Section>
            <Section title="Default Java Executables">
              <div className="grid md:grid-cols-2 gap-4">
                <div><label className="label">Default Old Java</label><input className="input font-mono text-xs" value={settings.defaultOldJava} onChange={e => update('defaultOldJava', e.target.value)} /></div>
                <div><label className="label">Default New Java</label><input className="input font-mono text-xs" value={settings.defaultNewJava} onChange={e => update('defaultNewJava', e.target.value)} /></div>
              </div>
            </Section>
            <Section title="Approved Browse Roots">
              <div className="text-xs text-zinc-500 mb-3">Directory browsing is restricted to these roots. Add one absolute path per line.</div>
              <textarea className="input font-mono text-xs min-h-[140px]" value={settings.approvedRoots.join('\n')} onChange={e => update('approvedRoots', e.target.value.split('\n').map(s => s.trim()).filter(Boolean))} />
            </Section>
            <div className="flex gap-3">
              <button className="btn-primary" onClick={save} disabled={saving}><Save className="w-4 h-4" />{saving ? 'Saving…' : 'Save Settings'}</button>
            </div>
          </Card>
          <Card className="p-5 text-xs text-zinc-500 space-y-2">
            <div className="text-sm font-semibold text-zinc-200">Notes</div>
            <p>The dashboard is a UI and local bridge over the existing TwinCheck CLI. It does not duplicate verification logic.</p>
            <p>The CLI remains independently usable: <code className="text-zinc-300">java -jar twincheck/target/twincheck.jar run ...</code></p>
            <p>Local bridge binds to 127.0.0.1 by default.</p>
          </Card>
        </div>
      )}
    </div>
  );
}
