import type { ReactNode } from 'react'
import type { Tone } from './tone'

const STYLES: Record<Tone, string> = {
  neutral: 'border-line bg-panel',
  pending: 'border-wait/30 bg-wait/5',
  success: 'border-ok/30 bg-ok/5',
  warning: 'border-warn/35 bg-signal/10',
  danger: 'border-bad/35 bg-bad/5',
}

const TITLES: Record<Tone, string> = {
  neutral: 'text-ink',
  pending: 'text-wait',
  success: 'text-ok',
  warning: 'text-warn',
  danger: 'text-bad',
}

export function Alert({ tone = 'neutral', title, children }: { tone?: Tone; title: string; children?: ReactNode }) {
  return (
    <div role={tone === 'danger' ? 'alert' : 'status'} className={`rounded-md border px-4 py-3 text-sm ${STYLES[tone]}`}>
      <p className={`font-semibold ${TITLES[tone]}`}>{title}</p>
      {children && <div className="mt-1 text-ink/80">{children}</div>}
    </div>
  )
}
