import { ApiError } from '../../lib/api/client'
import { keccak256, stringToBytes } from 'viem'
import type { BatchResponse, CommandStatus, HistoryEntry, HistoryPage } from '../../lib/api/types'
import { batchIdOf } from '../../lib/blockchain/typedData'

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
  }
}

const BATCHES: Record<string, BatchResponse> = {
  'B-2026-0007': batch('B-2026-0007', 2),
  'B-2026-0008': batch('B-2026-0008', null),
  'B-2026-0009': batch('B-2026-0009', 1, true),
  'B-2026-0010': batch('B-2026-0010', 0),
}

export const DEMO_BATCH_NUMBERS = {
  inProgress: 'B-2026-0007',
  completed: 'B-2026-0008',
  stale: 'B-2026-0009',
  fresh: 'B-2026-0010',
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
    return found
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
const STATION = '0x70997970c51812dc3a010c7d01b50e0d17dc79c8'
const QA_OPERATOR = '0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc'
const STAGE_CODES = ['PREPARATION', 'ASSEMBLY', 'QUALITY_CONTROL', 'PACKAGING'] as const

function demoHash(text: string): string {
  return keccak256(stringToBytes(text))
}

function entry(batchNumber: string, stageId: number, outcome: HistoryEntry['outcome'], blockNumber: number, confirmed = true): HistoryEntry {
  return {
    stageId,
    stageCode: STAGE_CODES[stageId]!,
    outcome,
    reportHash: demoHash(`${batchNumber}:${stageId}:${blockNumber}:report`),
    cid: CID,
    station: STATION,
    qaOperator: stageId === 2 && outcome === 'COMPLETED' ? QA_OPERATOR : null,
    txHash: demoHash(`${batchNumber}:${stageId}:${blockNumber}:tx`),
    blockNumber,
    blockTimestamp: 1_800_000_000 + blockNumber * 12,
    txIndex: 0,
    logIndex: 1,
    confirmations: confirmed ? 1 : 0,
    confirmed,
  }
}

const HISTORY: Record<string, HistoryEntry[]> = {
  'B-2026-0007': [entry('B-2026-0007', 0, 'COMPLETED', 10), entry('B-2026-0007', 1, 'REJECTED', 12), entry('B-2026-0007', 1, 'COMPLETED', 15)],
  'B-2026-0008': [0, 1, 2, 3].map((stageId) => entry('B-2026-0008', stageId, 'COMPLETED', 20 + stageId)),
  'B-2026-0009': [entry('B-2026-0009', 0, 'COMPLETED', 17, false)],
  'B-2026-0010': [],
}

const HISTORY_BY_ID = new Map<string, { batchNumber: string; items: HistoryEntry[] }>(Object.entries(HISTORY).map(([batchNumber, items]) => [batchIdOf(batchNumber), { batchNumber, items }]))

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
    const end = offset + Math.min(limit, DEMO_HISTORY_PAGE)
    const stale = BATCHES[found.batchNumber]?.projection.stale === true
    return {
      items: found.items.slice(offset, end),
      nextCursor: end < found.items.length ? String(end) : null,
      projection: stale ? { lastIndexedBlock: 17, requiredConfirmations: 1, stale: true } : freshProjection,
    }
  }, signal)
}
