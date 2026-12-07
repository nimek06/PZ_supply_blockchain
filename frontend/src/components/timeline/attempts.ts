import type { HistoryEntry } from '../../lib/api/types'

export function entryKey(entry: Pick<HistoryEntry, 'txHash' | 'logIndex'>): string {
  return `${entry.txHash}:${entry.logIndex}`
}

export interface Attempt {
  attempt: number
  total: number
}

/** Numer próby etapu w kolejności z łańcucha, np. odrzucenie i późniejsze ukończenie etapu 1 to próby 1 i 2. */
export function stageAttempts(entries: readonly HistoryEntry[]): Map<string, Attempt> {
  const totals = new Map<number, number>()
  for (const entry of entries) totals.set(entry.stageId, (totals.get(entry.stageId) ?? 0) + 1)
  const seen = new Map<number, number>()
  const result = new Map<string, Attempt>()
  for (const entry of entries) {
    const attempt = (seen.get(entry.stageId) ?? 0) + 1
    seen.set(entry.stageId, attempt)
    result.set(entryKey(entry), { attempt, total: totals.get(entry.stageId)! })
  }
  return result
}
