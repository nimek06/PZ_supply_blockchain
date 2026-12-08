import type { ReactNode } from 'react'
import type { Tone } from './tone'

const EDGE: Record<Tone, string> = {
  neutral: 'border-ink',
  pending: 'border-wait',
  success: 'border-ok',
  warning: 'border-warn',
  danger: 'border-bad',
}

export function Alert({ tone = 'neutral', title, children }: { tone?: Tone; title: string; children?: ReactNode }) {
  return (
    <div role={tone === 'danger' ? 'alert' : 'status'} className={`border-l-4 bg-panel px-4 py-3 text-sm ${EDGE[tone]}`}>
      <p className="font-bold">{title}</p>
      {children && <div className="mt-0.5 text-ink/80">{children}</div>}
    </div>
  )
}
