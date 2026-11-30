import { render, screen } from '@testing-library/react'
import { expect, it } from 'vitest'
import { ApiError } from '../../lib/api/client'
import { QueryError } from './QueryError'

it('503 to chwilowa niedostępność z ID zgłoszenia', () => {
  render(<QueryError error={new ApiError('Service Unavailable', 503, 'DEPENDENCY_UNAVAILABLE', 'corr-1')} what="partia" />)
  expect(screen.getByRole('alert')).toHaveTextContent('Serwer chwilowo niedostępny')
  expect(screen.getByText(/corr-1/)).toBeInTheDocument()
})
