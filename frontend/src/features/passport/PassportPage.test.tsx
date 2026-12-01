import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { describe, expect, it } from 'vitest'
import { renderWithProviders } from '../../../tests/render'
import { DEMO_BATCH_NUMBERS } from '../batches/demoData'
import { PassportPage } from './PassportPage'

function renderPassport(path: string) {
  return renderWithProviders(
    <Routes>
      <Route path="/passport/:batchNumber" element={<PassportPage />} />
    </Routes>,
    { route: path },
  )
}

describe('publiczny paszport bez portfela', () => {
  it('pokazuje partię i historię etapów, kolejne strony na żądanie', async () => {
    renderPassport(`/passport/${DEMO_BATCH_NUMBERS.inProgress}?demo=1`)
    expect(await screen.findByText(`Partia ${DEMO_BATCH_NUMBERS.inProgress}`)).toBeInTheDocument()
    const timeline = await screen.findByRole('list', { name: 'Historia etapów' })
    expect(timeline.children).toHaveLength(2)
    expect(screen.getByText('odrzucony')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Wczytaj kolejne etapy' }))
    await waitFor(() => expect(timeline.children).toHaveLength(3))
  })

  it('nowa partia ma pustą historię', async () => {
    renderPassport(`/passport/${DEMO_BATCH_NUMBERS.fresh}?demo=1`)
    expect(await screen.findByText(/Brak potwierdzonych etapów/)).toBeInTheDocument()
  })

  it('brak partii nie pokazuje pustej historii', async () => {
    renderPassport(`/passport/${DEMO_BATCH_NUMBERS.notFound}?demo=1`)
    expect(await screen.findByText(/Nie znaleziono/)).toBeInTheDocument()
    expect(screen.queryByText('Historia etapów')).not.toBeInTheDocument()
  })

  it('zły numer w adresie', () => {
    renderPassport('/passport/abc')
    expect(screen.getByText('Nieprawidłowy numer partii')).toBeInTheDocument()
  })
})
