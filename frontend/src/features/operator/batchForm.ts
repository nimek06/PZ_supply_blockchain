import type { CreateBatchRequest } from '../../lib/api/types'
import { batchIdOf } from '../../lib/blockchain/typedData'
import { PRODUCT_TYPE_PATTERN } from '../batches/productTypes'
import { BATCH_NUMBER_PATTERN } from '../batches/stages'

// Walidacja formularza nowej partii (DEC-18) przed wysłaniem. Te same limity co kontrakt i backend.

export const MAX_COMPONENTS_PER_TX = 50

export interface BatchFormInput {
  productType: string
  components: string
  dppMetadata: string
}

export interface BatchFormErrors {
  productType?: string
  components?: string
  dppMetadata?: string
}

/** Numery partii z pola tekstowego: po przecinku, spacji albo w osobnych wierszach. */
export function parseBatchNumbers(text: string): { numbers: string[]; error?: string } {
  const numbers = [...new Set(text.split(/[\s,;]+/).map((value) => value.trim().toUpperCase()).filter(Boolean))]
  const invalid = numbers.filter((value) => !BATCH_NUMBER_PATTERN.test(value))
  if (invalid.length > 0) return { numbers, error: `Niepoprawny numer partii: ${invalid.join(', ')}. Format B-RRRR-NNNN.` }
  if (numbers.length > MAX_COMPONENTS_PER_TX) return { numbers, error: `Najwyżej ${MAX_COMPONENTS_PER_TX} części w jednej transakcji.` }
  return { numbers }
}

export function validateBatchForm(input: BatchFormInput): { request: CreateBatchRequest | null; errors: BatchFormErrors } {
  const errors: BatchFormErrors = {}
  const request: CreateBatchRequest = {}

  const productType = input.productType.trim().toUpperCase()
  if (productType) {
    if (PRODUCT_TYPE_PATTERN.test(productType)) request.productType = productType
    else errors.productType = 'Typ to 2-32 znaki: wielkie litery, cyfry, _ albo -.'
  }

  const components = parseBatchNumbers(input.components)
  if (components.error) errors.components = components.error
  else if (components.numbers.length > 0) request.componentBatchIds = components.numbers.map(batchIdOf)

  if (input.dppMetadata.trim()) {
    try {
      const parsed: unknown = JSON.parse(input.dppMetadata)
      if (typeof parsed === 'object' && parsed !== null && !Array.isArray(parsed)) request.dppMetadata = parsed as Record<string, unknown>
      else errors.dppMetadata = 'Paszport musi być obiektem JSON.'
    } catch {
      errors.dppMetadata = 'To nie jest poprawny JSON.'
    }
  }

  return { request: Object.keys(errors).length === 0 ? request : null, errors }
}
