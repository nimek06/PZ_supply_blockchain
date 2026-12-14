import { keccak256, stringToBytes, type Hex } from 'viem'
import type { HistoryEntry } from '../../lib/api/types'
import { reportHash } from '../../lib/blockchain/reportHash'
import { batchIdOf } from '../../lib/blockchain/typedData'
import { GatewayError } from '../../lib/ipfs/gateway'
import { STAGES } from './stages'

// DANE DEMONSTRACYJNE: raporty stacji z prawdziwym hashem (JCS + Keccak), żeby paszport i panel QA
// pokazywały w demo te same wyniki weryfikacji co na prawdziwym stosie.

export const DEMO_STATION = '0x70997970c51812dc3a010c7d01b50e0d17dc79c8'
export const DEMO_QA_OPERATOR = '0x3c44cdddb6a900fa2b585dd299e03d12fa4293bc'
export const DEMO_TIME_BASE = 1_800_000_000

const MEASUREMENTS: Record<number, (passed: boolean) => Record<string, number>> = {
  0: (passed) => ({ checklistItemsTotal: 12, checklistItemsPassed: passed ? 12 : 10 }),
  1: (passed) => ({ operationsTotal: 8, operationsCompleted: passed ? 8 : 7, cycleTimeMs: 420_000 }),
  2: (passed) => ({ inspectedUnits: 10, defectsFound: passed ? 0 : 2, checklistItemsTotal: 12, checklistItemsPassed: passed ? 12 : 9 }),
  3: (passed) => ({ unitsPacked: 10, labelsApplied: passed ? 10 : 8 }),
}

/** Co bramka zwraca pod CID: poprawny raport, zmieniony po podpisie, nic albo coś, co nie jest JSON-em. */
export type DemoGatewayCase = 'ok' | 'tampered' | 'missing' | 'not-json'

export interface DemoReport {
  report: Record<string, unknown>
  reportHash: Hex
  cid: string
}

const BASE32 = 'abcdefghijklmnopqrstuvwxyz234567'

function demoCid(hash: Hex): string {
  const body = Array.from(hash.slice(2, 54), (char) => BASE32[parseInt(char, 16) * 2]).join('')
  return `bafkrei${body}`
}

const GATEWAY = new Map<string, { gatewayCase: DemoGatewayCase; text: string }>()

/**
 * Dowolny dokument JSON w bramce demo (raport, `dppMetadata`, powód akcji serwisowej).
 * Hash liczony jak w backendzie: keccak256(JCS). `tampered` podaje pod tym CID dokument zmieniony przez `tamper`.
 */
export function demoDocument(
  doc: Record<string, unknown>,
  { gatewayCase = 'ok', tamper }: { gatewayCase?: DemoGatewayCase; tamper?: (doc: Record<string, unknown>) => Record<string, unknown> } = {},
): { hash: Hex; cid: string } {
  const hash = reportHash(doc)
  const cid = demoCid(hash)
  const served = gatewayCase === 'tampered' ? (tamper ?? ((d) => ({ ...d, tampered: true })))(doc) : doc
  GATEWAY.set(cid, { gatewayCase, text: gatewayCase === 'not-json' ? '<html>nie raport</html>' : JSON.stringify(served, null, 2) })
  return { hash, cid }
}

export interface DemoReportOptions {
  qaPassed?: boolean
  timestamp?: number
  gatewayCase?: DemoGatewayCase
  /** Pomiary inne niż domyślne dla etapu, np. przystanek trasy z `lat`/`lng`. */
  measurements?: Record<string, unknown>
}

export function demoReport(
  batchNumber: string,
  stageId: number,
  { qaPassed = true, timestamp = DEMO_TIME_BASE, gatewayCase = 'ok', measurements }: DemoReportOptions = {},
): DemoReport {
  const report = {
    schemaVersion: 1,
    batchId: batchIdOf(batchNumber),
    stageId,
    stationAddress: DEMO_STATION,
    timestamp,
    measurements: measurements ?? MEASUREMENTS[stageId]?.(qaPassed) ?? {},
    qaPassed,
  }
  const { hash, cid } = demoDocument(report, { gatewayCase, tamper: (doc) => ({ ...doc, qaPassed: !qaPassed }) })
  return { report, reportHash: hash, cid }
}

export interface DemoEntryOptions extends Pick<DemoReportOptions, 'gatewayCase' | 'measurements'> {
  confirmed?: boolean
}

/** Wpis historii z prawdziwym hashem raportu. Czas bloku wynika z numeru bloku (12 s na blok). */
export function demoEntry(
  batchNumber: string,
  stageId: number,
  outcome: HistoryEntry['outcome'],
  blockNumber: number,
  { confirmed = true, gatewayCase = 'ok', measurements }: DemoEntryOptions = {},
): HistoryEntry {
  const blockTimestamp = DEMO_TIME_BASE + blockNumber * 12
  const { reportHash: hash, cid } = demoReport(batchNumber, stageId, {
    qaPassed: outcome !== 'REJECTED',
    timestamp: blockTimestamp - 30,
    gatewayCase,
    measurements,
  })
  return {
    stageId,
    stageCode: STAGES[stageId]?.code ?? 'PREPARATION',
    outcome,
    reportHash: hash,
    cid,
    station: DEMO_STATION,
    qaOperator: stageId === 2 && outcome === 'COMPLETED' ? DEMO_QA_OPERATOR : null,
    txHash: keccak256(stringToBytes(`${batchNumber}:${stageId}:${blockNumber}:tx`)),
    blockNumber,
    blockTimestamp,
    txIndex: 0,
    logIndex: 1,
    confirmations: confirmed ? 1 : 0,
    confirmed,
  }
}

/** Bramka IPFS dla danych demo, z tymi samymi błędami co prawdziwa. */
export function demoFetchReport(cid: string, { signal }: { signal?: AbortSignal } = {}): Promise<string> {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      const found = GATEWAY.get(cid)
      if (!found || found.gatewayCase === 'missing') reject(new GatewayError('NOT_FOUND', 'Bramka nie zna tego CID'))
      else resolve(found.text)
    }, 300)
    signal?.addEventListener('abort', () => {
      clearTimeout(timer)
      reject(signal.reason)
    })
  })
}
