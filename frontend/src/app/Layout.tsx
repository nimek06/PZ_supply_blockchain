import { NavLink, Outlet, useLocation } from 'react-router'
import { WalletPanel } from './WalletPanel'

const linkClass = ({ isActive }: { isActive: boolean }) =>
  `py-1 text-[15px] ${isActive ? 'font-bold text-ink' : 'font-medium text-muted hover:text-ink'}`

export function Layout() {
  const { pathname } = useLocation()
  return (
    <div className="flex min-h-dvh flex-col">
      <a
        href="#tresc"
        className="sr-only bg-signal px-4 py-2 font-bold text-ink focus:not-sr-only focus:absolute focus:top-2 focus:left-2 focus:z-50"
      >
        Przejdź do treści
      </a>
      <header className="border-b-4 border-ink bg-panel">
        <div className="mx-auto flex max-w-5xl flex-col gap-3 px-4 py-4 sm:flex-row sm:items-center sm:justify-between">
          <nav className="flex flex-wrap items-center gap-x-7 gap-y-2" aria-label="Główna nawigacja">
            <NavLink to="/" end className="flex items-center gap-2.5 text-lg font-extrabold tracking-tight max-sm:w-full">
              <img src="/favicon.svg" alt="" className="size-8" />
              Łańcuch dostaw e-bike
            </NavLink>
            <NavLink to="/" end className={({ isActive }) => linkClass({ isActive: isActive || pathname.startsWith('/passport') })}>
              Paszport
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
      <main id="tresc" tabIndex={-1} className="grow focus:outline-none">
        <Outlet />
      </main>
    </div>
  )
}
