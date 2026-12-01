import type { ReactNode } from 'react'
import type { Tone } from './tone'

const STYLES: Record<Tone, string> = {
  neutral: 'bg-ink/8 text-ink',
  pending: 'bg-wait/12 text-wait',
  success: 'bg-ok/12 text-ok',
  warning: 'bg-signal/35 text-ink',
  danger: 'bg-bad/12 text-bad',
}

// Status zawsze jest tekstem, kolor tylko go wzmacnia.
export function Badge({ tone = 'neutral', children }: { tone?: Tone; children: ReactNode }) {
  return <span className={`inline-flex items-center rounded px-2 py-0.5 text-[13px] font-medium ${STYLES[tone]}`}>{children}</span>
}
