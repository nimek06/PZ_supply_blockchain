import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { describe, expect, it } from 'vitest'
import { renderWithProviders } from '../../../tests/render'
import { DEMO_BATCH_NUMBERS, demoHistory } from '../batches/demoData'
import { batchIdOf } from '../../lib/blockchain/typedData'
import { PassportPage } from './PassportPage'

// Dane demo mają opóźnienia jak sieć: partia, historia i bramka IPFS po kolei.
const SLOW = { timeout: 3_000 }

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

  it('każdy raport ma jawny wynik weryfikacji, kolejne próby etapu są numerowane', async () => {
    renderPassport(`/passport/${DEMO_BATCH_NUMBERS.inProgress}?demo=1`)
    await waitFor(() => expect(screen.getAllByText('raport zgodny')).toHaveLength(2), SLOW)
    expect(screen.getAllByText(/czas bloku/)).toHaveLength(2)

    await userEvent.click(screen.getByRole('button', { name: 'Wczytaj kolejne etapy' }))
    await waitFor(() => expect(screen.getAllByText('raport zgodny')).toHaveLength(3), SLOW)
    expect(screen.getByText('próba 1 z 2')).toBeInTheDocument()
    expect(screen.getByText('próba 2 z 2')).toBeInTheDocument()
  })

  it('raport zmieniony po zapisie jest niezgodny, a niedostępny w IPFS nie jest sukcesem', async () => {
    renderPassport(`/passport/${DEMO_BATCH_NUMBERS.integrityProblems}?demo=1`)
    expect(await screen.findByText('raport niezgodny', {}, SLOW)).toBeInTheDocument()
    expect(await screen.findByText('brak możliwości weryfikacji', {}, SLOW)).toBeInTheDocument()
    expect(screen.queryByText('raport zgodny')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Sprawdź ponownie' })).toBeInTheDocument()
  })

  it('pełna partia 0..3: każdy etap zgodny, podsumowanie bez alarmu', async () => {
    renderPassport(`/passport/${DEMO_BATCH_NUMBERS.completed}?demo=1`)
    expect(await screen.findByText('ukończona')).toBeInTheDocument()
    await userEvent.click(await screen.findByRole('button', { name: 'Wczytaj kolejne etapy' }))
    await waitFor(() => expect(screen.getAllByText('raport zgodny')).toHaveLength(4), SLOW)
    expect(await screen.findByText('Wszystkie raporty zgodne z łańcuchem (4)', {}, SLOW)).toBeInTheDocument()
    expect(screen.queryByText('HASH MISMATCH')).not.toBeInTheDocument()
  })

  it('Live Tamper: podmieniony raport daje HASH MISMATCH z hashem z łańcucha i hashem z pliku', async () => {
    const page = await demoHistory(batchIdOf(DEMO_BATCH_NUMBERS.integrityProblems), null, 20)
    const tampered = page.items[0]!
    renderPassport(`/passport/${DEMO_BATCH_NUMBERS.integrityProblems}?demo=1`)
    expect(await screen.findByText('HASH MISMATCH', {}, SLOW)).toBeInTheDocument()
    const panel = screen.getByText('HASH MISMATCH').closest('[role="alert"]') as HTMLElement
    expect(panel).toHaveTextContent('Hash w łańcuchu (podpisany)')
    expect(panel).toHaveTextContent(tampered.reportHash)
    expect(panel).toHaveTextContent('Hash policzony z pliku z IPFS')
    expect(screen.getByText('Wykryto podmieniony raport: 1 z 2')).toBeInTheDocument()
  })

  it('raport, który nie jest JSON-em, nie jest ani zgodny, ani fałszerstwem', async () => {
    renderPassport(`/passport/${DEMO_BATCH_NUMBERS.notJsonReport}?demo=1`)
    expect(await screen.findByText('brak możliwości weryfikacji', {}, SLOW)).toBeInTheDocument()
    expect(screen.getAllByText('raport zgodny')).toHaveLength(1)
    expect(screen.getByText('Treść pod tym CID nie jest JSON-em')).toBeInTheDocument()
    expect(screen.getByText('Nie udało się sprawdzić 1 z 2 raportów')).toBeInTheDocument()
    expect(screen.queryByText('HASH MISMATCH')).not.toBeInTheDocument()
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
