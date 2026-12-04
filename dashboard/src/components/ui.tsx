import React from 'react';
import { cn, verdictTone } from '../utils';

export function Card({ className, children }: { className?: string; children: React.ReactNode }) {
  return <div className={cn('card', className)}>{children}</div>;
}

export function StatCard({ label, value, sub, tone }: { label: string; value: React.ReactNode; sub?: React.ReactNode; tone?: 'ok' | 'bad' | 'warn' | 'neutral' }) {
  const toneClass = tone === 'ok' ? 'text-ok' : tone === 'bad' ? 'text-bad' : tone === 'warn' ? 'text-warn' : 'text-zinc-100';
  return (
    <Card className="p-5">
      <div className="text-xs uppercase tracking-wider text-zinc-400">{label}</div>
      <div className={cn('mt-2 text-2xl font-semibold font-display', toneClass)}>{value}</div>
      {sub && <div className="mt-1 text-xs text-zinc-500">{sub}</div>}
    </Card>
  );
}

export function Badge({ children, tone }: { children: React.ReactNode; tone?: string }) {
  const t = tone || verdictTone(typeof children === 'string' ? children : undefined);
  const cls = t === 'ok' ? 'bg-ok/10 text-ok border-ok/20'
    : t === 'bad' ? 'bg-bad/10 text-bad border-bad/20'
    : t === 'warn' ? 'bg-warn/10 text-warn border-warn/20'
    : 'bg-zinc-500/10 text-zinc-300 border-zinc-500/20';
  return <span className={cn('inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-medium', cls)}>{children}</span>;
}

export function PageHeader({ title, subtitle, actions }: { title: string; subtitle?: string; actions?: React.ReactNode }) {
  return (
    <div className="flex flex-col gap-4 md:flex-row md:items-end md:justify-between mb-6">
      <div>
        <h1 className="text-3xl font-bold font-display tracking-tight text-white">{title}</h1>
        {subtitle && <p className="mt-1 text-sm text-zinc-400 max-w-3xl">{subtitle}</p>}
      </div>
      {actions && <div className="flex items-center gap-2">{actions}</div>}
    </div>
  );
}

export function EmptyState({ title, description, action }: { title: string; description?: string; action?: React.ReactNode }) {
  return (
    <Card className="p-10 text-center">
      <div className="text-lg font-semibold text-zinc-200">{title}</div>
      {description && <p className="mt-2 text-sm text-zinc-500 max-w-xl mx-auto">{description}</p>}
      {action && <div className="mt-5 flex justify-center">{action}</div>}
    </Card>
  );
}

export function Section({ title, children, right }: { title: string; children: React.ReactNode; right?: React.ReactNode }) {
  return (
    <section className="mb-8">
      <div className="flex items-center justify-between mb-3">
        <h2 className="text-sm font-semibold uppercase tracking-wider text-zinc-300">{title}</h2>
        {right}
      </div>
      {children}
    </section>
  );
}

export function CodeBlock({ value, maxH = 'max-h-80' }: { value: string; maxH?: string }) {
  return <pre className={cn('bg-bg-soft border border-edge rounded-lg p-3 text-xs text-zinc-300 overflow-auto whitespace-pre-wrap break-words', maxH)}>{value || '—'}</pre>;
}
