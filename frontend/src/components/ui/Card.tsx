import type { ReactNode } from 'react'

// Sekcja strony: tytuł nad białym panelem, bez cienia.
export function Card({ title, actions, children }: { title?: ReactNode; actions?: ReactNode; children: ReactNode }) {
  return (
    <section className="grid gap-2">
      {(title || actions) && (
        <div className="flex flex-wrap items-center justify-between gap-2 px-1">
          {title && <h2 className="text-lg font-semibold">{title}</h2>}
          {actions}
        </div>
      )}
      <div className="rounded-lg border border-line bg-panel p-4 sm:p-5">{children}</div>
    </section>
  )
}
