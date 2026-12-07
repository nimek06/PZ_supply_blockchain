import type { ReactNode } from 'react'
import type { Tone } from './tone'

const STYLES: Record<Tone, string> = {
  neutral: 'bg-ink/10 text-ink',
  pending: 'bg-wait text-panel',
  success: 'bg-ok text-panel',
  warning: 'bg-warn text-panel',
  danger: 'bg-bad text-panel',
}

// Status zawsze jest tekstem, kolor tylko go wzmacnia.
export function Badge({ tone = 'neutral', children }: { tone?: Tone; children: ReactNode }) {
  return (
    <span className={`inline-flex items-center px-1.5 py-0.5 text-[11px] leading-none font-bold tracking-wide whitespace-nowrap uppercase ${STYLES[tone]}`}>
      {children}
    </span>
  )
}
