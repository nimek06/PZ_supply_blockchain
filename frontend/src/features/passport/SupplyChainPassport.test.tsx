import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'
import { renderWithProviders } from '../../../tests/render'
import { demoRecall, resetDemoSupplyChain, SUPPLY_BATCH_NUMBERS } from '../batches/demoSupplyChain'
import { PassportPage } from './PassportPage'

// Łańcuch od śrubki do sklepu (DEC-18) na danych demo z prawdziwymi hashami.
const SLOW = { timeout: 4_000 }

function renderPassport(path: string) {
  return renderWithProviders(
    <Routes>
      <Route path="/passport/:batchNumber" element={<PassportPage />} />
    </Routes>,
    { route: path },
  )
}

afterEach(() => resetDemoSupplyChain())

describe('paszport łańcucha dostaw (DEC-18)', () => {
  it('e-bike: zgodny paszport UE, części z linkami, trasa i etap dostawy w drodze', async () => {
    renderPassport(`/passport/${SUPPLY_BATCH_NUMBERS.ebike}?demo=1`)
    expect(await screen.findByText('paszport zgodny', {}, SLOW)).toBeInTheDocument()
    expect(screen.getByText('CityPro E1 Electric Bicycle')).toBeInTheDocument()
    expect(screen.getByRole('table', { name: 'Skład materiałowy' })).toBeInTheDocument()

    const parts = (await screen.findByRole('heading', { name: 'Z czego zrobiono (4)' })).closest('section') as HTMLElement
    const battery = await within(parts).findByRole('link', { name: /Bateria/ }, SLOW)
    expect(battery).toHaveAttribute('href', `/passport/${SUPPLY_BATCH_NUMBERS.battery}?demo=1&trail=${SUPPLY_BATCH_NUMBERS.ebike}%7EEBIKE`)

    const route = (await screen.findByRole('heading', { name: 'Trasa dostawy' }, SLOW)).closest('section') as HTMLElement
    await waitFor(() => expect(within(route).getByRole('img', { name: /Port of Rotterdam/ })).toBeInTheDocument(), SLOW)
    expect(within(route).getByText(/Dostawa do sklepu: Sklep rowerowy, Warszawa/)).toBeInTheDocument()
    expect(within(route).getByText('dostarczona')).toBeInTheDocument()
    expect(screen.getAllByText('w drodze').length).toBeGreaterThanOrEqual(3)
  })

  it('bateria z ścieżką: okruszki, karta LMT i lista "gdzie użyto"', async () => {
    renderPassport(`/passport/${SUPPLY_BATCH_NUMBERS.battery}?demo=1&trail=${SUPPLY_BATCH_NUMBERS.ebike}~EBIKE`)
    const crumbs = screen.getByRole('navigation', { name: 'Ścieżka' })
    expect(within(crumbs).getByRole('link', { name: `E-bike ${SUPPLY_BATCH_NUMBERS.ebike}` })).toHaveAttribute(
      'href',
      `/passport/${SUPPLY_BATCH_NUMBERS.ebike}?demo=1`,
    )
    expect(await screen.findByText('Paszport baterii LMT (2023/1542)', {}, SLOW)).toBeInTheDocument()
    expect(screen.getByText('NMC-811')).toBeInTheDocument()
    expect(await screen.findByRole('heading', { name: 'Gdzie użyto (1)' }, SLOW)).toBeInTheDocument()
  })

  it('podmieniony paszport UE: HASH MISMATCH i żadnych danych z pliku', async () => {
    renderPassport(`/passport/${SUPPLY_BATCH_NUMBERS.dppTampered}?demo=1`)
    expect(await screen.findByText('paszport niezgodny', {}, SLOW)).toBeInTheDocument()
    expect(screen.getAllByText('HASH MISMATCH').length).toBeGreaterThanOrEqual(1)
    expect(screen.queryByText('Silnik 250 W (partia testowa)')).not.toBeInTheDocument()
  })

  it('recall śrubek widać na rowerze przez drzewo części', async () => {
    demoRecall(SUPPLY_BATCH_NUMBERS.screws, 'Pęknięcia gwintu w próbce kontrolnej')
    renderPassport(`/passport/${SUPPLY_BATCH_NUMBERS.ebike}?demo=1`)
    const banner = await screen.findByText('Wycofano część użytą w tej partii', {}, SLOW)
    expect(banner.closest('[role="alert"]')).toHaveTextContent(`Śrubki ${SUPPLY_BATCH_NUMBERS.screws}`)
  })

  it('wycofana partia pokazuje powód z IPFS', async () => {
    demoRecall(SUPPLY_BATCH_NUMBERS.screws, 'Pęknięcia gwintu w próbce kontrolnej')
    renderPassport(`/passport/${SUPPLY_BATCH_NUMBERS.screws}?demo=1`)
    expect(await screen.findByText('Partia wycofana (akcja serwisowa)', {}, SLOW)).toBeInTheDocument()
    expect(await screen.findByText('Powód: Pęknięcia gwintu w próbce kontrolnej', {}, SLOW)).toBeInTheDocument()
    expect(screen.getByText('wycofana')).toBeInTheDocument()
  })

  it('filtr typu zawęża listę części', async () => {
    renderPassport(`/passport/${SUPPLY_BATCH_NUMBERS.ebike}?demo=1`)
    const parts = (await screen.findByRole('heading', { name: 'Z czego zrobiono (4)' }, SLOW)).closest('section') as HTMLElement
    await within(parts).findByRole('link', { name: /Silnik/ }, SLOW)
    await userEvent.selectOptions(within(parts).getByRole('combobox', { name: 'Typ' }), 'MOTOR')
    await waitFor(() => expect(within(parts).getAllByRole('link')).toHaveLength(1), SLOW)
  })
})
