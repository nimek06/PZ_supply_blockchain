// Rozpoznanie odmowy w portfelu (EIP-1193, kod 4001). Viem i wagmi owijają błąd, więc idziemy po `cause`.
export function isUserRejection(error: unknown): boolean {
  let current: unknown = error
  for (let depth = 0; current && depth < 10; depth++) {
    if (typeof current !== 'object') return false
    const { code, name, cause } = current as { code?: unknown; name?: unknown; cause?: unknown }
    if (code === 4001 || name === 'UserRejectedRequestError') return true
    current = cause
  }
  return false
}

function hasName(error: unknown, wanted: string): boolean {
  let current: unknown = error
  for (let depth = 0; current && typeof current === 'object' && depth < 10; depth++) {
    const { name, cause } = current as { name?: unknown; cause?: unknown }
    if (name === wanted) return true
    current = cause
  }
  return false
}

// Komunikat dla człowieka zamiast surowego błędu biblioteki portfela.
export function walletErrorMessage(error: unknown): string {
  if (isUserRejection(error)) return 'Odrzucono połączenie w portfelu.'
  if (hasName(error, 'ProviderNotFoundError')) return 'Nie znaleziono portfela w przeglądarce. Zainstaluj np. MetaMask.'
  return 'Nie udało się połączyć z portfelem. Odblokuj go i spróbuj ponownie.'
}
