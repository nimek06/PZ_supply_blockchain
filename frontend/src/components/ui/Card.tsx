import type { ReactNode } from 'react'

// Biały panel na szarym pasie: duży tytuł, treść pod nim. Bez zaokrągleń i cieni.
export function Card({ title, actions, children }: { title?: ReactNode; actions?: ReactNode; children: ReactNode }) {
  return (
    <section className="bg-panel p-5 sm:p-7">
      {(title || actions) && (
        <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
          {title && <h2 className="text-2xl">{title}</h2>}
          {actions}
        </div>
      )}
      {children}
    </section>
  )
}
