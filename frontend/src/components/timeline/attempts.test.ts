import { expect, it } from 'vitest'
import type { HistoryEntry } from '../../lib/api/types'
import { entryKey, stageAttempts } from './attempts'

function at(stageId: number, logIndex: number): HistoryEntry {
  return {
    stageId,
    stageCode: 'ASSEMBLY',
    outcome: 'COMPLETED',
    reportHash: '0x',
    cid: 'c',
    station: '0x',
    txHash: '0xaa',
    blockNumber: logIndex,
    blockTimestamp: 1_800_000_000 + logIndex * 12,
    logIndex,
    confirmations: 1,
    confirmed: true,
  }
}

it('numeruje próby etapu w kolejności z łańcucha', () => {
  const entries = [at(0, 1), at(1, 2), at(1, 3), at(1, 4), at(2, 5)]
  const attempts = stageAttempts(entries)
  expect(entries.map((entry) => attempts.get(entryKey(entry)))).toEqual([
    { attempt: 1, total: 1 },
    { attempt: 1, total: 3 },
    { attempt: 2, total: 3 },
    { attempt: 3, total: 3 },
    { attempt: 1, total: 1 },
  ])
})
