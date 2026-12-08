// @vitest-environment node
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import { GatewayError } from '../ipfs/gateway'
import { combine, verifyReport, verifyReportText, type ExpectedReport } from './reportIntegrity'

const FIXTURES = fileURLToPath(new URL('../../../../shared/fixtures/', import.meta.url))

interface Fixture {
  batchNumber: string
  report: Record<string, unknown> & { batchId: string; stageId: number; stationAddress: string }
  canonicalReportJcs: string
  reportHash: string
}

const fixture = JSON.parse(readFileSync(FIXTURES + 'report-valid-stage2.json', 'utf8')) as Fixture

const expected: ExpectedReport = {
  reportHash: fixture.reportHash,
  batchNumber: fixture.batchNumber,
  batchId: fixture.report.batchId,
  stageId: fixture.report.stageId,
  station: fixture.report.stationAddress.toUpperCase().replace('0X', '0x'),
}

describe('verifyReportText', () => {
  it('raport z fixture’a jest zgodny, niezależnie od formatowania JSON', () => {
    expect(verifyReportText(fixture.canonicalReportJcs, expected).verdict).toBe('match')
    const pretty = verifyReportText(JSON.stringify(fixture.report, null, 2), expected)
    expect(pretty.verdict).toBe('match')
    expect(pretty.checks.map((check) => check.verdict)).toEqual(['match', 'match', 'match', 'match'])
  })

  it('zmieniony jeden bajt raportu daje niezgodność hasha', () => {
    const tampered = fixture.canonicalReportJcs.replace('"defectsFound":0', '"defectsFound":1')
    expect(tampered).not.toBe(fixture.canonicalReportJcs)
    const result = verifyReportText(tampered, expected)
    expect(result.verdict).toBe('mismatch')
    expect(result.checks.find((check) => check.id === 'hash')?.verdict).toBe('mismatch')
  })

  it('raport innej partii albo etapu jest niezgodny, nawet przy zgodnym hashu', () => {
    expect(verifyReportText(fixture.canonicalReportJcs, { ...expected, batchNumber: 'B-2026-0001' }).verdict).toBe('mismatch')
    expect(verifyReportText(fixture.canonicalReportJcs, { ...expected, stageId: 3 }).verdict).toBe('mismatch')
    expect(verifyReportText(fixture.canonicalReportJcs, { ...expected, station: '0x0000000000000000000000000000000000000001' }).verdict).toBe('mismatch')
  })

  it('nie-JSON i JSON, który nie jest obiektem, to brak możliwości weryfikacji', () => {
    expect(verifyReportText('<html><script>alert(1)</script></html>', expected).verdict).toBe('unverifiable')
    expect(verifyReportText('[1,2]', expected).verdict).toBe('unverifiable')
    expect(verifyReportText('', expected).verdict).toBe('unverifiable')
  })
})

describe('verifyReport', () => {
  it('błąd bramki to brak możliwości weryfikacji, nie sukces', async () => {
    const timeout = async () => {
      throw new GatewayError('TIMEOUT', 'Bramka IPFS nie odpowiedziała na czas')
    }
    const result = await verifyReport('bafy', expected, { fetcher: timeout })
    expect(result.verdict).toBe('unverifiable')
    expect(result.checks[0]?.detail).toMatch(/nie odpowiedziała/)
  })

  it('pobrany raport jest sprawdzany', async () => {
    const result = await verifyReport('bafy', expected, { fetcher: async () => fixture.canonicalReportJcs })
    expect(result.verdict).toBe('match')
    expect(result.report?.stageId).toBe(2)
  })
})

describe('combine', () => {
  it('niezgodność wygrywa z brakiem weryfikacji, pusta lista to brak weryfikacji', () => {
    const at = (verdict: 'match' | 'mismatch' | 'unverifiable') => ({ id: verdict, label: verdict, verdict })
    expect(combine([at('match'), at('unverifiable'), at('mismatch')])).toBe('mismatch')
    expect(combine([at('match'), at('unverifiable')])).toBe('unverifiable')
    expect(combine([at('match')])).toBe('match')
    expect(combine([])).toBe('unverifiable')
  })
})
