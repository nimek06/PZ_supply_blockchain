import { NavLink, Outlet } from 'react-router'
import { WalletPanel } from './WalletPanel'

const linkClass = ({ isActive }: { isActive: boolean }) =>
  `relative py-1 text-[15px] font-medium after:absolute after:inset-x-0 after:-bottom-px after:h-[3px] after:rounded-full ${
    isActive ? 'text-ink after:bg-signal' : 'text-muted hover:text-ink after:bg-transparent'
  }`

export function Layout() {
  return (
    <div className="min-h-dvh">
      <header className="border-b border-line bg-panel">
        <div className="mx-auto flex max-w-4xl flex-col gap-3 px-4 py-3 sm:flex-row sm:items-center sm:justify-between">
          <nav className="flex flex-wrap items-center gap-x-6 gap-y-2" aria-label="Główna nawigacja">
            <NavLink to="/" end className="flex items-center gap-2.5 font-display text-lg font-semibold max-sm:w-full">
              <img src="/favicon.svg" alt="" className="size-7" />
              Łańcuch dostaw e-bike
            </NavLink>
            <NavLink to="/operator" className={linkClass}>
              Operator
            </NavLink>
            <NavLink to="/qa" className={linkClass}>
              Kontrola QA
            </NavLink>
          </nav>
          <WalletPanel />
        </div>
      </header>
      <main className="mx-auto max-w-4xl px-4 py-8 sm:py-10">
        <Outlet />
      </main>
    </div>
  )
}
