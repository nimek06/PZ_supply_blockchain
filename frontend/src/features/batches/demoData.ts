import { ApiError } from '../../lib/api/client'
import type { BatchResponse, CommandStatus, HistoryEntry, HistoryPage } from '../../lib/api/types'
import { batchIdOf } from '../../lib/blockchain/typedData'
import type { GenealogyDirection } from '../../lib/api/genealogyApi'
import type { CommandAccepted, GenealogyPage, ImpactReport, RecallStatus } from '../../lib/api/types'
import { DEMO_TIME_BASE, demoEntry } from './demoReports'
import {
  SUPPLY_BATCHES,
  demoDec18Fields,
  demoGenealogyPage,
  demoImpactOf,
  demoLinkComponents,
  demoRecall,
  demoRecallStatusOf,
} from './demoSupplyChain'

// DANE DEMONSTRACYJNE. Kształt zgodny z OpenAPI, ale nic tu nie pochodzi z blockchaina.
// UI zawsze oznacza je etykietą "dane demo". B-2026-0007 to partia z shared/fixtures/report-valid-*.

const freshProjection = { lastIndexedBlock: 42, requiredConfirmations: 1, stale: false }

function batch(batchNumber: string, nextStage: number | null, stale = false): BatchResponse {
  return {
    batchId: batchIdOf(batchNumber),
    batchNumber,
    completed: nextStage === null,
    nextStage,
    projection: stale ? { lastIndexedBlock: 17, requiredConfirmations: 1, stale: true } : freshProjection,
    ...demoDec18Fields(batchNumber),
  }
}

const BATCHES: Record<string, BatchResponse> = {
  'B-2026-0007': batch('B-2026-0007', 2),
  'B-2026-0008': batch('B-2026-0008', null),
  'B-2026-0009': batch('B-2026-0009', 1, true),
  'B-2026-0010': batch('B-2026-0010', 0),
  'B-2026-0011': batch('B-2026-0011', 2),
  'B-2026-0015': batch('B-2026-0015', 2),
  ...Object.fromEntries(Object.entries(SUPPLY_BATCHES).map(([batchNumber, { nextStage }]) => [batchNumber, batch(batchNumber, nextStage)])),
}

export const DEMO_BATCH_NUMBERS = {
  inProgress: 'B-2026-0007',
  completed: 'B-2026-0008',
  stale: 'B-2026-0009',
  fresh: 'B-2026-0010',
  integrityProblems: 'B-2026-0011',
  notJsonReport: 'B-2026-0015',
  notFound: 'B-2026-0404',
  networkError: 'B-2026-0503',
} as const

const REPORT_HASH = '0x388322c4e5f9429a457ab80640548381b4cb000d14e933561f40db7f2b017ffe'
const CID = 'bafkreib4pqtikzdjlj4zigobmd63lig7u6oqxvbvqbk6qdudkjeubguuu4'
const TX = '0x11d36da66eed8208dae918794ca8226c072832865d667e13a3f4fead2f6dc0fb'

function stageCommand(commandId: string, fields: Partial<CommandStatus>): CommandStatus {
  return {
    commandId,
    type: 'STAGE',
    status: 'ACCEPTED',
    outcome: null,
    batchId: batchIdOf('B-2026-0007'),
    batchNumber: 'B-2026-0007',
    stageId: 2,
    reportHash: REPORT_HASH,
    cid: null,
    txHash: null,
    failureCode: null,
    ...fields,
  }
}

export const DEMO_COMMANDS: Record<string, CommandStatus> = {
  '00000000-0000-4000-8000-000000000001': stageCommand('00000000-0000-4000-8000-000000000001', { status: 'ACCEPTED' }),
  '00000000-0000-4000-8000-000000000002': stageCommand('00000000-0000-4000-8000-000000000002', { status: 'WAITING_FOR_QA', cid: CID }),
  '00000000-0000-4000-8000-000000000003': stageCommand('00000000-0000-4000-8000-000000000003', { status: 'SUBMITTED', cid: CID, txHash: TX }),
  '00000000-0000-4000-8000-000000000004': stageCommand('00000000-0000-4000-8000-000000000004', {
    status: 'CONFIRMED', outcome: 'ACCEPTED', cid: CID, txHash: TX,
  }),
  '00000000-0000-4000-8000-000000000005': stageCommand('00000000-0000-4000-8000-000000000005', {
    status: 'CONFIRMED', outcome: 'REJECTED', cid: CID, txHash: TX,
  }),
  '00000000-0000-4000-8000-000000000006': stageCommand('00000000-0000-4000-8000-000000000006', {
    status: 'FAILED', cid: CID, failureCode: 'STATION_NOT_ACTIVE',
  }),
  // Termin podpisu stacji minął bez approval QA; nowy raport etapu dozwolony po retryAllowedAfter.
  '00000000-0000-4000-8000-000000000007': stageCommand('00000000-0000-4000-8000-000000000007', {
    status: 'FAILED', cid: CID, failureCode: 'DEADLINE_EXPIRED', deadline: DEMO_TIME_BASE, retryAllowedAfter: DEMO_TIME_BASE + 1,
  }),
}

const DEMO_DELAY_MS = 400

function later<T>(produce: () => T, signal?: AbortSignal): Promise<T> {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      try {
        resolve(produce())
      } catch (error) {
        reject(error)
      }
    }, DEMO_DELAY_MS)
    signal?.addEventListener('abort', () => {
      clearTimeout(timer)
      reject(signal.reason)
    })
  })
}

export function demoBatchByNumber(batchNumber: string, signal?: AbortSignal): Promise<BatchResponse> {
  return later(() => {
    if (batchNumber === DEMO_BATCH_NUMBERS.networkError) {
      throw new ApiError('Brak połączenia z backendem', null, null, null)
    }
    const found = BATCHES[batchNumber]
    if (!found) throw new ApiError(`Nie ma partii ${batchNumber}`, 404, 'NOT_FOUND', 'demo')
    // Pola DEC-18 liczone przy każdym odczycie: akcja serwisowa albo dopięcie części w demo zmienia je od razu.
    return { ...found, ...demoDec18Fields(batchNumber) }
  }, signal)
}

export function demoCommand(commandId: string, signal?: AbortSignal): Promise<CommandStatus> {
  return later(() => {
    const found = DEMO_COMMANDS[commandId]
    if (!found) throw new ApiError('Nie ma takiego polecenia', 404, 'NOT_FOUND', 'demo')
    return found
  }, signal)
}

// Historia demo. Etapy zgadzają się z nextStage partii powyżej; B-2026-0007 ma też odrzucenie etapu 1.
// Raporty mają prawdziwy hash, a B-2026-0011 pokazuje raport zmieniony po podpisie i raport niedostępny w IPFS.
const entry = demoEntry

const HISTORY: Record<string, HistoryEntry[]> = {
  'B-2026-0007': [
    entry('B-2026-0007', 0, 'COMPLETED', 10),
    entry('B-2026-0007', 1, 'REJECTED', 12),
    entry('B-2026-0007', 1, 'COMPLETED', 15),
  ],
  'B-2026-0008': [0, 1, 2, 3].map((stageId) => entry('B-2026-0008', stageId, 'COMPLETED', 20 + stageId)),
  'B-2026-0009': [entry('B-2026-0009', 0, 'COMPLETED', 17, { confirmed: false })],
  'B-2026-0010': [],
  'B-2026-0011': [
    entry('B-2026-0011', 0, 'COMPLETED', 30, { gatewayCase: 'tampered' }),
    entry('B-2026-0011', 1, 'COMPLETED', 31, { gatewayCase: 'missing' }),
  ],
  'B-2026-0015': [entry('B-2026-0015', 0, 'COMPLETED', 33), entry('B-2026-0015', 1, 'COMPLETED', 34, { gatewayCase: 'not-json' })],
  ...Object.fromEntries(Object.entries(SUPPLY_BATCHES).map(([batchNumber, { history }]) => [batchNumber, history])),
}

const HISTORY_BY_ID = new Map<string, { batchNumber: string; items: HistoryEntry[] }>(
  Object.entries(HISTORY).map(([batchNumber, items]) => [batchIdOf(batchNumber), { batchNumber, items }]),
)

// Małe strony, żeby w demo było widać przycisk kolejnej strony.
export const DEMO_HISTORY_PAGE = 2

export function demoHistory(batchId: string, cursor: string | null, limit: number, signal?: AbortSignal): Promise<HistoryPage> {
  return later(() => {
    const found = HISTORY_BY_ID.get(batchId.toLowerCase())
    if (!found) throw new ApiError('Nie ma takiej partii', 404, 'NOT_FOUND', 'demo')
    const offset = cursor === null ? 0 : Number(cursor)
    if (!Number.isSafeInteger(offset) || offset < 0 || offset > found.items.length) {
      throw new ApiError('Kursor jest nieaktualny', 400, 'CURSOR_STALE', 'demo')
    }
    // Stare partie demo mają małe strony, żeby było widać stronicowanie; łańcuch DEC-18 pokazuje całą trasę od razu.
    const pageSize = found.batchNumber in SUPPLY_BATCHES ? 20 : DEMO_HISTORY_PAGE
    const end = offset + Math.min(limit, pageSize)
    const stale = BATCHES[found.batchNumber]?.projection.stale === true
    return {
      items: found.items.slice(offset, end),
      nextCursor: end < found.items.length ? String(end) : null,
      projection: stale ? { lastIndexedBlock: 17, requiredConfirmations: 1, stale: true } : freshProjection,
    }
  }, signal)
}

// DEC-18 w demo: genealogia, akcje serwisowe i dopinanie części (dane w demoSupplyChain.ts).

const BATCH_NUMBER_BY_ID = new Map(Object.keys(BATCHES).map((batchNumber) => [batchIdOf(batchNumber).toLowerCase(), batchNumber]))

function demoBatchNumberOf(batchId: string): string {
  const found = BATCH_NUMBER_BY_ID.get(batchId.toLowerCase())
  if (!found) throw new ApiError('Nie ma takiej partii', 404, 'NOT_FOUND', 'demo')
  return found
}

const completedOf = (batchNumber: string) => BATCHES[batchNumber]?.completed === true
const historyOf = (batchNumber: string) => HISTORY[batchNumber] ?? []

export function demoGenealogy(
  batchId: string,
  direction: GenealogyDirection,
  { cursor, limit, productType, signal }: { cursor: string | null; limit: number; productType?: string | null; signal?: AbortSignal },
): Promise<GenealogyPage> {
  return later(() => demoGenealogyPage(demoBatchNumberOf(batchId), direction, { cursor, limit, productType, completedOf }), signal)
}

export function demoRecallStatus(batchId: string, signal?: AbortSignal): Promise<RecallStatus> {
  return later(() => demoRecallStatusOf(demoBatchNumberOf(batchId)), signal)
}

export function demoImpact(batchId: string, signal?: AbortSignal): Promise<ImpactReport> {
  return later(() => demoImpactOf(demoBatchNumberOf(batchId), completedOf, historyOf), signal)
}

export function demoRecallBatch(batchId: string, reason: string): Promise<CommandAccepted> {
  return later(() => demoRecall(demoBatchNumberOf(batchId), reason))
}

export function demoLinkBatchComponents(batchId: string, componentBatchIds: string[]): Promise<CommandAccepted> {
  return later(() => {
    const batchNumber = demoBatchNumberOf(batchId)
    return demoLinkComponents(batchNumber, componentBatchIds.map(demoBatchNumberOf), !completedOf(batchNumber))
  })
}
