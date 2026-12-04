import { NavLink } from 'react-router-dom';
import { LayoutDashboard, GitCompareArrows, FileSearch, BarChart3, History, Settings, ShieldCheck, Menu, X, TimerReset } from 'lucide-react';
import { useState } from 'react';
import { cn } from '../utils';

const nav = [
  { to: '/', label: 'Overview', icon: LayoutDashboard },
  { to: '/compare', label: 'Compare', icon: GitCompareArrows },
  { to: '/results', label: 'Results', icon: FileSearch },
  { to: '/timings', label: 'Timings', icon: TimerReset },
  { to: '/analytics', label: 'Analytics', icon: BarChart3 },
  { to: '/history', label: 'History', icon: History },
  { to: '/settings', label: 'Settings', icon: Settings },
];

export default function Layout({ children }: { children: React.ReactNode }) {
  const [open, setOpen] = useState(false);
  return (
    <div className="min-h-screen bg-bg text-zinc-100">
      <div className="md:hidden flex items-center justify-between border-b border-edge px-4 py-3 bg-bg-soft/80 backdrop-blur sticky top-0 z-30">
        <div className="flex items-center gap-2 font-display font-bold text-lg"><ShieldCheck className="w-5 h-5 text-accent" />TwinCheck</div>
        <button className="btn-ghost p-2" onClick={() => setOpen(v => !v)} aria-label="Menu">{open ? <X className="w-5 h-5" /> : <Menu className="w-5 h-5" />}</button>
      </div>
      <div className="flex">
        <aside className={cn('fixed md:sticky top-0 left-0 z-40 h-screen w-64 border-r border-edge bg-bg-soft/95 backdrop-blur px-4 py-5 flex flex-col transition-transform md:translate-x-0', open ? 'translate-x-0' : '-translate-x-full')}>
          <div className="flex items-center gap-2 px-2 mb-8">
            <div className="w-8 h-8 rounded-lg bg-accent/15 border border-accent/30 flex items-center justify-center">
              <ShieldCheck className="w-4 h-4 text-accent" />
            </div>
            <div>
              <div className="font-display font-bold text-white leading-tight">TwinCheck</div>
              <div className="text-[11px] text-zinc-500">Differential Verifier</div>
            </div>
          </div>
          <nav className="space-y-1 flex-1">
            {nav.map(item => {
              const Icon = item.icon;
              return (
                <NavLink
                  key={item.to}
                  to={item.to}
                  end={item.to === '/'}
                  onClick={() => setOpen(false)}
                  className={({ isActive }) => cn(
                    'flex items-center gap-3 px-3 py-2.5 rounded-lg text-sm transition-all duration-150',
                    isActive ? 'bg-accent/15 text-white border border-accent/20' : 'text-zinc-400 hover:text-zinc-100 hover:bg-bg-raised'
                  )}
                >
                  <Icon className="w-4 h-4" />
                  {item.label}
                </NavLink>
              );
            })}
          </nav>
          <div className="px-3 py-3 rounded-lg bg-bg-card border border-edge text-xs text-zinc-500">
            <div className="text-zinc-400 font-medium mb-1">Local bridge</div>
            UI connects to existing TwinCheck CLI through localhost API.
          </div>
        </aside>
        {open && <div className="fixed inset-0 bg-black/40 z-30 md:hidden" onClick={() => setOpen(false)} />}
        <main className="flex-1 min-w-0 p-4 md:p-8 md:ml-0">
          <div className="max-w-[1500px] mx-auto">{children}</div>
        </main>
      </div>
    </div>
  );
}
