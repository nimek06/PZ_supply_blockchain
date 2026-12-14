import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { ApiError } from '../../lib/api/client'
import { QueryError } from './QueryError'

// Każda awaria ma własny, widoczny komunikat. Żadna nie wygląda jak pusty wynik ani sukces.
describe('błędy zapytań', () => {
  it('503 DEPENDENCY_UNAVAILABLE: niedostępna zależność, nic nie zapisano, ID zgłoszenia i szczegóły', () => {
    render(
      <QueryError error={new ApiError('on-chain role registry is unavailable', 503, 'DEPENDENCY_UNAVAILABLE', 'corr-1')} what="partia" />,
    )
    expect(screen.getByRole('alert')).toHaveTextContent('Serwer chwilowo niedostępny')
    expect(screen.getByRole('alert')).toHaveTextContent(/Nic nie zostało zapisane/)
    expect(screen.getByText(/corr-1/)).toBeInTheDocument()
    expect(screen.getByText(/on-chain role registry/)).toBeInTheDocument()
  })

  it('503 bez kodu to też niedostępność', () => {
    render(<QueryError error={new ApiError('Service Unavailable', 503, null, 'corr-2')} what="partia" />)
    expect(screen.getByRole('alert')).toHaveTextContent('Serwer chwilowo niedostępny')
  })

  it('brak sieci to błąd połączenia', () => {
    render(<QueryError error={new ApiError('Network Error', null, null, null)} what="partia" />)
    expect(screen.getByRole('alert')).toHaveTextContent('Brak połączenia z serwerem')
  })

  it('401 prosi o zalogowanie, 403 mówi o braku roli', () => {
    const { unmount } = render(<QueryError error={new ApiError('Unauthorized', 401, 'UNAUTHORIZED', null)} what="kolejka" />)
    expect(screen.getByText('Wymagane logowanie')).toBeInTheDocument()
    unmount()
    render(<QueryError error={new ApiError('Forbidden', 403, 'FORBIDDEN', null)} what="kolejka" />)
    expect(screen.getByText('Brak uprawnień')).toBeInTheDocument()
  })

  it('410 CANDIDATE_EXPIRED: termin minął, potrzebny nowy raport', () => {
    render(<QueryError error={new ApiError('expired', 410, 'CANDIDATE_EXPIRED', null)} what="kandydat" />)
    expect(screen.getByRole('alert')).toHaveTextContent('Termin zatwierdzenia minął')
    expect(screen.getByRole('alert')).toHaveTextContent(/nowy raport/)
  })
})
