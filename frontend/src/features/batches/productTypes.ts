// Typy części (DEC-18). Kod jest dowolny (`^[A-Z0-9_-]{2,32}$`), te są tylko podpowiedziami z nazwą do wyświetlenia.

export const PRODUCT_TYPE_PATTERN = /^[A-Z0-9_-]{2,32}$/

export const KNOWN_PRODUCT_TYPES: readonly { code: string; name: string }[] = [
  { code: 'EBIKE', name: 'E-bike' },
  { code: 'BATTERY', name: 'Bateria' },
  { code: 'FRAME', name: 'Rama' },
  { code: 'MOTOR', name: 'Silnik' },
  { code: 'CELLS', name: 'Ogniwa' },
  { code: 'SCREWS', name: 'Śrubki' },
]

export function productTypeName(code: string | null | undefined): string {
  if (!code) return 'Partia'
  return KNOWN_PRODUCT_TYPES.find((type) => type.code === code)?.name ?? code
}
