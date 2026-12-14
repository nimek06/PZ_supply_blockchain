import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it } from 'vitest'
import { renderWithProviders } from '../../../tests/render'
import { demoRecallStatusOf, resetDemoSupplyChain, SUPPLY_BATCH_NUMBERS } from '../batches/demoSupplyChain'
import { BatchServicePanel } from './BatchServicePanel'

const SLOW = { timeout: 3_000 }

afterEach(() => resetDemoSupplyChain())

async function choose(batchNumber: string) {
  renderWithProviders(<BatchServicePanel source="demo" />)
  await userEvent.type(screen.getByRole('textbox', { name: 'Partia do zmiany' }), batchNumber)
  await userEvent.click(screen.getByRole('button', { name: 'Wybierz partię' }))
}

describe('części i akcja serwisowa w panelu operatora', () => {
  it('recall pokazuje zasięg w drzewie i wymaga powodu', async () => {
    await choose(SUPPLY_BATCH_NUMBERS.screws)
    await userEvent.click(await screen.findByRole('button', { name: 'Wycofaj partię (recall)' }, SLOW))
    const dialog = screen.getByRole('dialog', { name: `Wycofać partię ${SUPPLY_BATCH_NUMBERS.screws}?` })
    expect(await within(dialog).findByText(`E-bike ${SUPPLY_BATCH_NUMBERS.ebike}`, {}, SLOW)).toBeInTheDocument()
    expect(within(dialog).getByText(`Bateria ${SUPPLY_BATCH_NUMBERS.battery}`)).toBeInTheDocument()

    const confirm = within(dialog).getByRole('button', { name: 'Wycofaj partię' })
    expect(confirm).toBeDisabled()
    await userEvent.type(within(dialog).getByRole('textbox', { name: /Powód/ }), 'Pęknięty gwint')
    await userEvent.click(confirm)
    expect(await within(dialog).findByText('Zgłoszono wycofanie partii', {}, SLOW)).toBeInTheDocument()
    expect(demoRecallStatusOf(SUPPLY_BATCH_NUMBERS.ebike).anyComponentRecalled).toBe(true)
  })

  it('dopięcie części odrzuca cykl i przyjmuje poprawną część', async () => {
    await choose(SUPPLY_BATCH_NUMBERS.dppTampered)
    const input = await screen.findByRole('textbox', { name: 'Dopnij części do otwartej partii' }, SLOW)
    await userEvent.type(input, 'zly-numer')
    await userEvent.click(screen.getByRole('button', { name: 'Dopnij części' }))
    expect(screen.getByText(/Niepoprawny numer partii/)).toBeInTheDocument()

    await userEvent.clear(input)
    await userEvent.type(input, SUPPLY_BATCH_NUMBERS.screws)
    await userEvent.click(screen.getByRole('button', { name: 'Dopnij części' }))
    expect(await screen.findByText('Zgłoszono dopięcie części', {}, SLOW)).toBeInTheDocument()
  })

  it('zamkniętej partii nie da się rozbudować', async () => {
    await choose(SUPPLY_BATCH_NUMBERS.ebike)
    expect(await screen.findByText(/Partia jest zamknięta/, {}, SLOW)).toBeInTheDocument()
  })
})
