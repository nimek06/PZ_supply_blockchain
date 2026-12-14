// Przystanek trasy z raportu `profileDeliveryV1` (DEC-18). Czytamy tylko pola o oczekiwanym typie,
// a współrzędne tylko w poprawnym zakresie. Raport to dane, nigdy HTML.

export const CHECKPOINT_NAMES: Record<string, string> = {
  FACTORY_DISPATCH: 'Wysyłka z fabryki',
  INTER_FACTORY_TRANSFER: 'Transfer między fabrykami',
  PORT_ARRIVAL: 'Przybycie do portu',
  CUSTOMS_CLEARED: 'Odprawa celna',
  WAREHOUSE_ARRIVAL: 'Przyjęcie w magazynie',
  SHOP_DELIVERY: 'Dostawa do sklepu',
}

export interface DeliveryStop {
  checkpointType: string | null
  location: string | null
  countryCode: string | null
  lat: number | null
  lng: number | null
  carrier: string | null
  delivered: boolean
}

const text = (value: unknown) => (typeof value === 'string' && value.length > 0 ? value : null)
const coordinate = (value: unknown, limit: number) => (typeof value === 'number' && Number.isFinite(value) && Math.abs(value) <= limit ? value : null)

export function readStop(report: Record<string, unknown> | null): DeliveryStop | null {
  const measurements = report?.measurements
  if (typeof measurements !== 'object' || measurements === null) return null
  const m = measurements as Record<string, unknown>
  const stop: DeliveryStop = {
    checkpointType: text(m.checkpointType),
    location: text(m.location),
    countryCode: text(m.countryCode),
    lat: coordinate(m.lat, 90),
    lng: coordinate(m.lng, 180),
    carrier: text(m.carrier),
    delivered: m.delivered === true,
  }
  return stop.checkpointType || stop.location ? stop : null
}

export function checkpointName(code: string | null): string {
  if (!code) return 'Przystanek'
  return CHECKPOINT_NAMES[code] ?? code
}
