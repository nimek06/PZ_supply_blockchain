import type { ReactNode } from 'react'

const TONES = {
  white: 'bg-panel',
  gray: 'bg-floor',
  dark: 'bg-night text-panel',
} as const

// Pas na całą szerokość strony z treścią w środkowej kolumnie.
export function Band({ tone = 'gray', className = '', children }: { tone?: keyof typeof TONES; className?: string; children: ReactNode }) {
  return (
    <div className={TONES[tone]}>
      <div className={`mx-auto max-w-5xl px-4 py-8 sm:py-10 ${className}`}>{children}</div>
    </div>
  )
}
