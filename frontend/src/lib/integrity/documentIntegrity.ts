import { reportHash } from '../blockchain/reportHash'
import { fetchReportText, GatewayError } from '../ipfs/gateway'
import type { ReportFetcher, Verdict } from './reportIntegrity'

// Sprawdzenie dokumentu z IPFS (np. `dppMetadata`) względem hasha zapisanego w łańcuchu: keccak256(JCS(dokument)).
// Te same trzy wyniki co dla raportów. Brak dokumentu w bramce to `unverifiable`, nie sukces.

export interface DocumentIntegrity {
  verdict: Verdict
  expected: string
  /** Hash policzony z pliku, gdy dało się go policzyć. */
  actual: string | null
  doc: Record<string, unknown> | null
  text: string | null
  detail: string | null
}

export function verifyDocumentText(text: string, expectedHash: string): DocumentIntegrity {
  const base = { expected: expectedHash.toLowerCase(), text }
  let parsed: unknown
  try {
    parsed = JSON.parse(text)
  } catch {
    return { ...base, verdict: 'unverifiable', actual: null, doc: null, detail: 'Treść pod tym CID nie jest JSON-em' }
  }
  if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
    return { ...base, verdict: 'unverifiable', actual: null, doc: null, detail: 'Dokument nie jest obiektem JSON' }
  }
  const actual = reportHash(parsed).toLowerCase()
  const doc = parsed as Record<string, unknown>
  return actual === base.expected
    ? { ...base, verdict: 'match', actual, doc, detail: null }
    : { ...base, verdict: 'mismatch', actual, doc, detail: 'Dokument w IPFS ma inny hash niż zapisany w łańcuchu' }
}

export async function verifyDocument(
  cid: string,
  expectedHash: string,
  { fetcher = fetchReportText, signal }: { fetcher?: ReportFetcher; signal?: AbortSignal } = {},
): Promise<DocumentIntegrity> {
  try {
    return verifyDocumentText(await fetcher(cid, { signal }), expectedHash)
  } catch (error) {
    if (signal?.aborted) throw error
    const detail = error instanceof GatewayError ? error.message : 'Nie udało się pobrać dokumentu'
    return { verdict: 'unverifiable', expected: expectedHash.toLowerCase(), actual: null, doc: null, text: null, detail }
  }
}
