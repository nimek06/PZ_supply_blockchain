import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { Band } from './Band'

interface Crumb {
  label: string
  to?: string
}

// Biały pas na górze podstrony: okruszki, duży tytuł, jedno zdanie i akcje po prawej.
export function PageHeader({ title, intro, crumbs, actions }: { title: ReactNode; intro?: ReactNode; crumbs?: Crumb[]; actions?: ReactNode }) {
  return (
    <Band tone="white" className="!py-6 sm:!py-8">
      {crumbs && (
        <nav aria-label="Ścieżka" className="mb-2 text-sm text-muted">
          {crumbs.map((crumb, index) => (
            <span key={crumb.label}>
              {index > 0 && <span aria-hidden className="mx-2">›</span>}
              {crumb.to ? (
                <Link to={crumb.to} className="hover:text-ink hover:underline">
                  {crumb.label}
                </Link>
              ) : (
                <span className="font-semibold text-ink">{crumb.label}</span>
              )}
            </span>
          ))}
        </nav>
      )}
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div className="max-w-2xl">
          <h1 className="text-4xl font-extrabold sm:text-5xl">{title}</h1>
          {intro && <p className="mt-2 text-[17px] text-muted">{intro}</p>}
        </div>
        {actions}
      </div>
    </Band>
  )
}
