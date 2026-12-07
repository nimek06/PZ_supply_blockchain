import { config } from '../config'

// Pobranie raportu z bramki IPFS (Kubo przez proxy `/ipfs` na tym samym originie).
// Treść to zawsze dane do sprawdzenia, nigdy HTML do wyświetlenia, więc nie dajemy linku do bramki.

export const REPORT_TIMEOUT_MS = 8_000
export const MAX_REPORT_BYTES = 64 * 1024

export type GatewayFailure = 'INVALID_CID' | 'TIMEOUT' | 'NOT_FOUND' | 'GATEWAY_ERROR' | 'NETWORK' | 'TOO_LARGE' | 'NOT_TEXT'

export class GatewayError extends Error {
  readonly kind: GatewayFailure

  constructor(kind: GatewayFailure, message: string) {
    super(message)
    this.name = 'GatewayError'
    this.kind = kind
  }
}

// CIDv0 (base58btc, "Qm…") i CIDv1 w base32 ("b…", domyślny format Kubo). Sam CID, bez ścieżki i URL.
const CID_V0 = /^Qm[1-9A-HJ-NP-Za-km-z]{44}$/
const CID_V1 = /^b[a-z2-7]{50,127}$/

export function isCid(value: string): boolean {
  return CID_V0.test(value) || CID_V1.test(value)
}

export interface FetchReportOptions {
  signal?: AbortSignal
  timeoutMs?: number
  maxBytes?: number
  baseUrl?: string
  fetchImpl?: typeof fetch
}

async function readLimited(response: Response, maxBytes: number): Promise<Uint8Array> {
  const declared = Number(response.headers.get('content-length'))
  if (Number.isFinite(declared) && declared > maxBytes) {
    throw new GatewayError('TOO_LARGE', `Raport ma ${declared} bajtów, limit to ${maxBytes}`)
  }
  if (!response.body) {
    const bytes = new Uint8Array(await response.arrayBuffer())
    if (bytes.length > maxBytes) throw new GatewayError('TOO_LARGE', `Raport przekracza ${maxBytes} bajtów`)
    return bytes
  }
  const reader = response.body.getReader()
  const chunks: Uint8Array[] = []
  let total = 0
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    total += value.length
    if (total > maxBytes) {
      await reader.cancel()
      throw new GatewayError('TOO_LARGE', `Raport przekracza ${maxBytes} bajtów`)
    }
    chunks.push(value)
  }
  const bytes = new Uint8Array(total)
  let offset = 0
  for (const chunk of chunks) {
    bytes.set(chunk, offset)
    offset += chunk.length
  }
  return bytes
}

/** Tekst raportu (UTF-8). Błędy bramki to GatewayError; anulowanie z zewnątrz przechodzi dalej bez zmian. */
export async function fetchReportText(cid: string, options: FetchReportOptions = {}): Promise<string> {
  const {
    signal,
    timeoutMs = REPORT_TIMEOUT_MS,
    maxBytes = MAX_REPORT_BYTES,
    baseUrl = config.ipfsGatewayUrl,
    fetchImpl = fetch,
  } = options
  if (!isCid(cid)) throw new GatewayError('INVALID_CID', 'Nieprawidłowy CID')

  const controller = new AbortController()
  let timedOut = false
  const timer = setTimeout(() => {
    timedOut = true
    controller.abort()
  }, timeoutMs)
  const forwardAbort = () => controller.abort()
  signal?.addEventListener('abort', forwardAbort)

  try {
    let response: Response
    try {
      response = await fetchImpl(`${baseUrl.replace(/\/$/, '')}/${cid}`, {
        signal: controller.signal,
        credentials: 'omit',
        headers: { Accept: 'application/json' },
      })
    } catch (error) {
      if (timedOut) throw new GatewayError('TIMEOUT', 'Bramka IPFS nie odpowiedziała na czas')
      if (signal?.aborted) throw error
      throw new GatewayError('NETWORK', 'Brak połączenia z bramką IPFS')
    }
    if (response.status === 404) throw new GatewayError('NOT_FOUND', 'Bramka nie zna tego CID')
    if (!response.ok) throw new GatewayError('GATEWAY_ERROR', `Bramka zwróciła ${response.status}`)

    let bytes: Uint8Array
    try {
      bytes = await readLimited(response, maxBytes)
    } catch (error) {
      if (error instanceof GatewayError) throw error
      if (timedOut) throw new GatewayError('TIMEOUT', 'Bramka IPFS nie odpowiedziała na czas')
      if (signal?.aborted) throw error
      throw new GatewayError('NETWORK', 'Przerwano pobieranie raportu')
    }
    try {
      return new TextDecoder('utf-8', { fatal: true }).decode(bytes)
    } catch {
      throw new GatewayError('NOT_TEXT', 'Raport nie jest tekstem UTF-8')
    }
  } finally {
    clearTimeout(timer)
    signal?.removeEventListener('abort', forwardAbort)
  }
}
