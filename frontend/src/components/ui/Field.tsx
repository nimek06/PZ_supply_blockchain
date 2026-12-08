import type { ReactNode } from 'react'
import { LABEL } from './label'

// Dane jak na etykiecie: drobny podpis wersalikami nad wartością, dwie kolumny na szerszym ekranie.
export function Fields({ children }: { children: ReactNode }) {
  return <dl className="grid content-start gap-x-8 gap-y-3 text-[15px] sm:grid-cols-2">{children}</dl>
}

/** wide: pole na całą szerokość, np. hash albo CID. */
export function Field({ label, wide = false, children }: { label: string; wide?: boolean; children: ReactNode }) {
  return (
    <div className={`min-w-0 ${wide ? 'sm:col-span-2' : ''}`}>
      <dt className={LABEL}>{label}</dt>
      <dd className="mt-0.5">{children}</dd>
    </div>
  )
}
