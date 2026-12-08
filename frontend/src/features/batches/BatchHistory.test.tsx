import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { renderWithProviders } from '../../../tests/render'
import { ApiError } from '../../lib/api/client'
import type { HistoryEntry, HistoryPage } from '../../lib/api/types'
import { BatchHistory } from './BatchHistory'
import { HISTORY_PAGE_SIZE } from './batchQueries'

const getBatchHistory = vi.fn()

vi.mock('../../lib/api/batchesApi', () => ({
  getBatchHistory: (batchId: string, request: { cursor: string | null; limit: number }) => getBatchHistory(batchId, request),
}))

const BATCH_ID = `0x${'b'.repeat(64)}`
const fresh = { lastIndexedBlock: 9, requiredConfirmations: 1, stale: false }

function entry(stageId: number, fields: Partial<HistoryEntry> = {}): HistoryEntry {
  return {
    stageId,
    stageCode: (['PREPARATION', 'ASSEMBLY', 'QUALITY_CONTROL', 'PACKAGING'] as const)[stageId]!,
    outcome: 'COMPLETED',
    reportHash: `0x${String(stageId).repeat(64)}`,
    cid: `bafkreicid${stageId}`,
    station: '0x70997970c51812dc3a010c7d01b50e0d17dc79c8',
    qaOperator: null,
    txHash: `0x${'e'.repeat(63)}${stageId}`,
    blockNumber: 7 + stageId,
    blockTimestamp: 1_800_000_000 + (7 + stageId) * 12,
    txIndex: 0,
    logIndex: 1,
    confirmations: 1,
    confirmed: true,
    ...fields,
  }
}

function page(items: HistoryEntry[], nextCursor: string | null = null, projection = fresh): HistoryPage {
  return { items, nextCursor, projection }
}

beforeEach(() => {
  getBatchHistory.mockReset()
})

describe('historia etapów', () => {
  it('pusta historia to brak etapów, nie błąd', async () => {
    getBatchHistory.mockResolvedValue(page([]))
    renderWithProviders(<BatchHistory source="api" batchId={BATCH_ID} />)
    expect(screen.getByRole('status')).toHaveTextContent(/Wczytuję historię/)
    expect(await screen.findByText(/Brak potwierdzonych etapów/)).toBeInTheDocument()
    expect(getBatchHistory).toHaveBeenCalledWith(BATCH_ID, expect.objectContaining({ cursor: null, limit: HISTORY_PAGE_SIZE }))
  })

  it('wpisy w kolejności z API, z CID, hashem, tx i blokiem', async () => {
    getBatchHistory.mockResolvedValue(page([entry(0), entry(1)]))
    renderWithProviders(<BatchHistory source="api" batchId={BATCH_ID} />)
    const items = await screen.findAllByRole('listitem')
    expect(items).toHaveLength(2)
    expect(items[0]).toHaveTextContent('Etap 0: Przygotowanie')
    expect(items[1]).toHaveTextContent('Etap 1: Montaż')
    expect(items[1]).toHaveTextContent('bafkreicid1')
    expect(items[1]).toHaveTextContent(`0x${'1'.repeat(64)}`)
    expect(items[1]).toHaveTextContent(`0x${'e'.repeat(63)}1`)
    expect(items[1]).toHaveTextContent('8')
    expect(screen.getAllByText('ukończony')).toHaveLength(2)
    expect(screen.getByText(/nie porównuje go z plikiem raportu/)).toBeInTheDocument()
  })

  it('odrzucony etap i niepotwierdzony wpis są wyraźnie oznaczone', async () => {
    getBatchHistory.mockResolvedValue(page([entry(0, { outcome: 'REJECTED' }), entry(0, { confirmed: false, confirmations: 0 })]))
    renderWithProviders(<BatchHistory source="api" batchId={BATCH_ID} />)
    expect(await screen.findByText('odrzucony')).toBeInTheDocument()
    expect(screen.getByText(/wynik negatywny/)).toBeInTheDocument()
    expect(screen.getByText('czeka na potwierdzenie')).toBeInTheDocument()
    expect(screen.getByText('0 z 1')).toBeInTheDocument()
  })

  it('nieaktualna projekcja ma ostrzeżenie', async () => {
    getBatchHistory.mockResolvedValue(page([entry(0)], null, { ...fresh, stale: true }))
    renderWithProviders(<BatchHistory source="api" batchId={BATCH_ID} />)
    expect(await screen.findByText('Historia może być nieaktualna')).toBeInTheDocument()
  })

  it('kolejna strona idzie z kursorem z backendu i dokleja wpisy', async () => {
    getBatchHistory.mockResolvedValueOnce(page([entry(0)], 'c-1')).mockResolvedValueOnce(page([entry(1)]))
    renderWithProviders(<BatchHistory source="api" batchId={BATCH_ID} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Wczytaj kolejne etapy' }))
    await waitFor(() => expect(screen.getAllByRole('listitem')).toHaveLength(2))
    expect(getBatchHistory).toHaveBeenLastCalledWith(BATCH_ID, expect.objectContaining({ cursor: 'c-1', limit: HISTORY_PAGE_SIZE }))
    expect(screen.queryByRole('button', { name: 'Wczytaj kolejne etapy' })).not.toBeInTheDocument()
  })

  it('nieaktualny kursor: wpisy zostają, można wczytać od początku', async () => {
    getBatchHistory
      .mockResolvedValueOnce(page([entry(0)], 'c-1'))
      .mockRejectedValueOnce(new ApiError('Kursor nieaktualny', 400, 'CURSOR_STALE', 'c-7'))
      .mockResolvedValueOnce(page([entry(0), entry(1)]))
    renderWithProviders(<BatchHistory source="api" batchId={BATCH_ID} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Wczytaj kolejne etapy' }))
    expect(await screen.findByText(/Historia zmieniła się/)).toBeInTheDocument()
    expect(screen.getAllByRole('listitem')).toHaveLength(1)
    await userEvent.click(screen.getByRole('button', { name: 'Wczytaj historię od początku' }))
    await waitFor(() => expect(screen.getAllByRole('listitem')).toHaveLength(2))
    expect(getBatchHistory).toHaveBeenLastCalledWith(BATCH_ID, expect.objectContaining({ cursor: null, limit: HISTORY_PAGE_SIZE }))
  })

  it('błąd odczytu jest błędem, nie pustą historią', async () => {
    getBatchHistory.mockRejectedValue(new ApiError('Nie ma partii', 404, 'NOT_FOUND', 'c-1'))
    renderWithProviders(<BatchHistory source="api" batchId={BATCH_ID} />)
    expect(await screen.findByText('Nie znaleziono: historia partii')).toBeInTheDocument()
    expect(screen.queryByText(/Brak potwierdzonych etapów/)).not.toBeInTheDocument()
  })
})
