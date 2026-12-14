import type { Hex } from 'viem'
import { reportHash } from '../blockchain/reportHash'
import { batchIdOf } from '../blockchain/typedData'
import { fetchReportText, GatewayError, type FetchReportOptions } from '../ipfs/gateway'

// Sprawdzenie raportu z IPFS względem danych zdarzenia z łańcucha.
// Wynik to lista niezależnych sprawdzeń; kolejne (np. odczyt logu przez RPC) dopisuje się do CHECKS.
//
// Trzy wyniki i nic pomiędzy:
//  - match:        wszystkie sprawdzenia przeszły
//  - mismatch:     choć jedno sprawdzenie wykazało różnicę (zmieniony raport, inna partia)
//  - unverifiable: nie dało się porównać (bramka, timeout, nie-JSON). To nie jest ani sukces, ani dowód fałszerstwa.

export type Verdict = 'match' | 'mismatch' | 'unverifiable'

export interface CheckResult {
  id: string
  label: string
  verdict: Verdict
  detail?: string
  /** Wartość z łańcucha i wartość policzona z pliku, gdy sprawdzenie porównuje dwie wartości (np. hash). */
  expected?: string
  actual?: string
}

/** Dane z historii (zdarzenie potwierdzone w łańcuchu), z którymi porównujemy raport. */
export interface ExpectedReport {
  reportHash: Hex | string
  batchNumber: string
  batchId: Hex | string
  stageId: number
  station: string
}

export interface IntegrityResult {
  verdict: Verdict
  checks: CheckResult[]
  /** Surowy tekst raportu z bramki, do wyświetlenia jako tekst. */
  text: string | null
  report: Record<string, unknown> | null
}

type Check = (report: Record<string, unknown>, expected: ExpectedReport) => CheckResult

const same = (a: unknown, b: string) => typeof a === 'string' && a.toLowerCase() === b.toLowerCase()

const hashCheck: Check = (report, expected) => {
  let actual: string
  try {
    actual = reportHash(report)
  } catch {
    return { id: 'hash', label: 'Hash raportu', verdict: 'unverifiable', detail: 'Nie da się kanonizować raportu (JCS)' }
  }
  const values = { expected: expected.reportHash.toLowerCase(), actual: actual.toLowerCase() }
  return same(actual, expected.reportHash)
    ? { id: 'hash', label: 'Hash raportu', verdict: 'match', detail: 'Keccak-256 z JCS zgodny z hashem w łańcuchu', ...values }
    : { id: 'hash', label: 'Hash raportu', verdict: 'mismatch', detail: `Policzony ${actual}, w łańcuchu ${expected.reportHash}`, ...values }
}

const batchCheck: Check = (report, expected) => {
  const fromNumber = batchIdOf(expected.batchNumber)
  if (!same(fromNumber, expected.batchId)) {
    return { id: 'batch', label: 'Partia', verdict: 'mismatch', detail: 'ID partii z serwera nie jest keccak256 jej numeru' }
  }
  return same(report.batchId, fromNumber)
    ? { id: 'batch', label: 'Partia', verdict: 'match', detail: `batchId = keccak256("${expected.batchNumber}")` }
    : { id: 'batch', label: 'Partia', verdict: 'mismatch', detail: 'Raport dotyczy innej partii' }
}

const stageCheck: Check = (report, expected) =>
  report.stageId === expected.stageId
    ? { id: 'stage', label: 'Etap', verdict: 'match' }
    : { id: 'stage', label: 'Etap', verdict: 'mismatch', detail: `Raport podaje etap ${String(report.stageId)}` }

const stationCheck: Check = (report, expected) =>
  same(report.stationAddress, expected.station)
    ? { id: 'station', label: 'Stacja', verdict: 'match' }
    : { id: 'station', label: 'Stacja', verdict: 'mismatch', detail: 'Adres stacji w raporcie różni się od zdarzenia' }

export const CHECKS: readonly Check[] = [hashCheck, batchCheck, stageCheck, stationCheck]

export function combine(checks: readonly CheckResult[]): Verdict {
  if (checks.length === 0) return 'unverifiable'
  if (checks.some((check) => check.verdict === 'mismatch')) return 'mismatch'
  if (checks.some((check) => check.verdict === 'unverifiable')) return 'unverifiable'
  return 'match'
}

function unverifiable(detail: string, text: string | null = null): IntegrityResult {
  return { verdict: 'unverifiable', checks: [{ id: 'fetch', label: 'Raport', verdict: 'unverifiable', detail }], text, report: null }
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

/** Sprawdza już pobrany tekst raportu. Czysta funkcja, bez sieci. */
export function verifyReportText(text: string, expected: ExpectedReport, checks: readonly Check[] = CHECKS): IntegrityResult {
  let parsed: unknown
  try {
    parsed = JSON.parse(text)
  } catch {
    return unverifiable('Treść pod tym CID nie jest JSON-em', text)
  }
  if (!isPlainObject(parsed)) return unverifiable('Raport nie jest obiektem JSON', text)
  const results = checks.map((check) => check(parsed, expected))
  return { verdict: combine(results), checks: results, text, report: parsed }
}

export type ReportFetcher = (cid: string, options: FetchReportOptions) => Promise<string>

/** Pobiera raport po CID i sprawdza go. Błąd bramki daje `unverifiable`, nigdy wyjątek ani sukces. */
export async function verifyReport(
  cid: string,
  expected: ExpectedReport,
  { fetcher = fetchReportText, signal }: { fetcher?: ReportFetcher; signal?: AbortSignal } = {},
): Promise<IntegrityResult> {
  let text: string
  try {
    text = await fetcher(cid, { signal })
  } catch (error) {
    if (error instanceof GatewayError) return unverifiable(error.message)
    if (signal?.aborted) throw error
    return unverifiable('Nie udało się pobrać raportu')
  }
  return verifyReportText(text, expected)
}
