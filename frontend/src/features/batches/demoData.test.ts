import { describe, expect, it } from 'vitest'
import { batchIdOf } from '../../lib/blockchain/typedData'
import { DEMO_BATCH_NUMBERS, DEMO_HISTORY_PAGE, demoHistory } from './demoData'

describe('historia demo', () => {
  it('strony idą po kursorze bez pominięć i duplikatów', async () => {
    const id = batchIdOf('B-2026-0008')
    const first = await demoHistory(id, null, 50)
    expect(first.items).toHaveLength(DEMO_HISTORY_PAGE)
    const second = await demoHistory(id, first.nextCursor, 50)
    expect(second.nextCursor).toBeNull()
    expect([...first.items, ...second.items].map((entry) => entry.stageId)).toEqual([0, 1, 2, 3])
  })

  it('zły kursor to CURSOR_STALE', async () => {
    await expect(demoHistory(batchIdOf(DEMO_BATCH_NUMBERS.inProgress), '99', 50)).rejects.toMatchObject({ status: 400, code: 'CURSOR_STALE' })
  })
})
