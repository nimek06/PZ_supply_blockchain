import { BATCH_NUMBER_PATTERN } from '../batches/stages'
import { PRODUCT_TYPE_PATTERN } from '../batches/productTypes'

// Ścieżka po drzewie części w adresie paszportu: ?trail=B-2026-0006~EBIKE,B-2026-0005~BATTERY.
// Dzięki temu link do śrubek z okruszkami E-bike › Bateria › Śrubki można skopiować i odświeżyć.
// Wartości z adresu są tylko etykietami nawigacji; dane każdej partii i tak pochodzą z API.

export interface TrailStep {
  batchNumber: string
  productType: string | null
}

const MAX_DEPTH = 12

export function parseTrail(value: string | null): TrailStep[] {
  if (!value) return []
  const steps: TrailStep[] = []
  for (const part of value.split(',').slice(0, MAX_DEPTH)) {
    const [batchNumber = '', productType = ''] = part.split('~')
    if (!BATCH_NUMBER_PATTERN.test(batchNumber)) return []
    steps.push({ batchNumber, productType: PRODUCT_TYPE_PATTERN.test(productType) ? productType : null })
  }
  return steps
}

export function formatTrail(steps: readonly TrailStep[]): string {
  return steps.map((step) => (step.productType ? `${step.batchNumber}~${step.productType}` : step.batchNumber)).join(',')
}

/** Adres paszportu z zachowaniem trybu demo i ścieżki po drzewie. */
export function passportHref(batchNumber: string, { trail = [], demo = false }: { trail?: readonly TrailStep[]; demo?: boolean } = {}): string {
  const params = new URLSearchParams()
  if (demo) params.set('demo', '1')
  if (trail.length > 0) params.set('trail', formatTrail(trail))
  const query = params.toString()
  return `/passport/${batchNumber}${query ? `?${query}` : ''}`
}
