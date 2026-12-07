import type { Hex } from 'viem'
import { reportHash } from '../../lib/blockchain/reportHash'
import { batchIdOf } from '../../lib/blockchain/typedData'
import { GatewayError } from '../../lib/ipfs/gateway'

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

export function demoReport(
  batchNumber: string,
  stageId: number,
  { qaPassed = true, timestamp = DEMO_TIME_BASE, gatewayCase = 'ok' }: { qaPassed?: boolean; timestamp?: number; gatewayCase?: DemoGatewayCase } = {},
): DemoReport {
  const report = {
    schemaVersion: 1,
    batchId: batchIdOf(batchNumber),
    stageId,
    stationAddress: DEMO_STATION,
    timestamp,
    measurements: MEASUREMENTS[stageId]?.(qaPassed) ?? {},
    qaPassed,
  }
  const hash = reportHash(report)
  const cid = demoCid(hash)
  const served = gatewayCase === 'tampered' ? { ...report, qaPassed: !qaPassed } : report
  GATEWAY.set(cid, { gatewayCase, text: gatewayCase === 'not-json' ? '<html>nie raport</html>' : JSON.stringify(served, null, 2) })
  return { report, reportHash: hash, cid }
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
