import { describe, expect, it } from 'vitest'
import { batchIdOf } from '../../lib/blockchain/typedData'
import { MAX_COMPONENTS_PER_TX, parseBatchNumbers, validateBatchForm } from './batchForm'

const empty = { productType: '', components: '', dppMetadata: '' }

describe('formularz nowej partii', () => {
  it('puste pola dają puste żądanie jak dotąd', () => {
    expect(validateBatchForm(empty)).toEqual({ request: {}, errors: {} })
  })

  it('składa typ, części i paszport', () => {
    const { request } = validateBatchForm({ productType: 'battery', components: 'B-2026-0001, b-2026-0002\nB-2026-0001', dppMetadata: '{"a":1}' })
    expect(request).toEqual({
      productType: 'BATTERY',
      componentBatchIds: [batchIdOf('B-2026-0001'), batchIdOf('B-2026-0002')],
      dppMetadata: { a: 1 },
    })
  })

  it('odrzuca zły typ, zły numer i zły JSON', () => {
    const { request, errors } = validateBatchForm({ productType: 'e bike', components: 'B-26-1', dppMetadata: '[1]' })
    expect(request).toBeNull()
    expect(errors.productType).toBeDefined()
    expect(errors.components).toContain('B-26-1')
    expect(errors.dppMetadata).toBe('Paszport musi być obiektem JSON.')
    expect(validateBatchForm({ ...empty, dppMetadata: '{' }).errors.dppMetadata).toBe('To nie jest poprawny JSON.')
  })

  it(`pilnuje limitu ${MAX_COMPONENTS_PER_TX} części w transakcji`, () => {
    const many = Array.from({ length: MAX_COMPONENTS_PER_TX + 1 }, (_, i) => `B-2026-${String(i + 1).padStart(4, '0')}`).join(' ')
    expect(parseBatchNumbers(many).error).toContain(String(MAX_COMPONENTS_PER_TX))
  })
})
