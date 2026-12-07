import { ApiError } from '../../lib/api/client'
import type { QaCandidate, QaCandidatePage } from '../../lib/api/types'
import { config } from '../../lib/config'
import { nowSeconds } from '../../lib/time'
import { DEMO_STATION, demoReport } from '../batches/demoReports'

// DANE DEMONSTRACYJNE kolejki QA. Terminy liczone od bieżącej chwili, żeby demo nie wygasało.
// Kandydat 0102 ma raport zmieniony względem hasha, 0103 jest po terminie, 0104 zatwierdził inny operator.

function candidate(commandId: string, batchNumber: string, options: { deadlineIn: number; tampered?: boolean; approvalState?: QaCandidate['approvalState'] }): QaCandidate {
  const { report, reportHash, cid } = demoReport(batchNumber, 2)
  const deadline = nowSeconds() + options.deadlineIn
  return {
    commandId,
    batchId: report.batchId as string,
    batchNumber,
    stageId: 2,
    station: DEMO_STATION,
    reportHash,
    cid,
    report: (options.tampered ? { ...report, measurements: { ...(report.measurements as object), defectsFound: 3 } } : report) as QaCandidate['report'],
    deadline,
    approvalDeadlineSuggested: deadline,
    domain: { name: 'SupplyChain', version: '1', chainId: config.chainId, verifyingContract: config.contractAddress },
    approvalState: options.approvalState ?? 'NONE',
  }
}

export const DEMO_CANDIDATE_IDS = {
  ready: '00000000-0000-4000-8000-000000000101',
  tampered: '00000000-0000-4000-8000-000000000102',
  expired: '00000000-0000-4000-8000-000000000103',
  approvedByOther: '00000000-0000-4000-8000-000000000104',
} as const

function candidates(): QaCandidate[] {
  return [
    candidate(DEMO_CANDIDATE_IDS.ready, 'B-2026-0007', { deadlineIn: 600 }),
    candidate(DEMO_CANDIDATE_IDS.tampered, 'B-2026-0011', { deadlineIn: 900, tampered: true }),
    candidate(DEMO_CANDIDATE_IDS.expired, 'B-2026-0012', { deadlineIn: -60 }),
    candidate(DEMO_CANDIDATE_IDS.approvedByOther, 'B-2026-0013', { deadlineIn: 300, approvalState: 'APPROVED_BY_OTHER' }),
  ]
}

function later<T>(produce: () => T, signal?: AbortSignal): Promise<T> {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      try {
        resolve(produce())
      } catch (error) {
        reject(error)
      }
    }, 300)
    signal?.addEventListener('abort', () => {
      clearTimeout(timer)
      reject(signal.reason)
    })
  })
}

export function demoQaCandidates(signal?: AbortSignal): Promise<QaCandidatePage> {
  return later(() => ({ items: candidates(), nextCursor: null }), signal)
}

export function demoQaCandidate(commandId: string, signal?: AbortSignal): Promise<QaCandidate> {
  return later(() => {
    const found = candidates().find((item) => item.commandId === commandId)
    if (!found) throw new ApiError('Nie ma takiego kandydata', 404, 'NOT_FOUND', 'demo')
    return found
  }, signal)
}
