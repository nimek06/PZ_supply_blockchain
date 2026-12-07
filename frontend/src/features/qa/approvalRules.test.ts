// @vitest-environment node
import { describe, expect, it } from 'vitest'
import { approvalBlockers, localHashOf, type ApprovalContext } from './approvalRules'
import { QA_ADDRESS, qaSession, VECTOR, vectorCandidate } from '../../../tests/qaFixtures'

const candidate = vectorCandidate()
const now = VECTOR.stageApproval.message.deadline - 300

function ctx(overrides: Partial<ApprovalContext> = {}): ApprovalContext {
  return {
    source: 'api',
    session: { status: 'signed-in', context: qaSession() },
    wallet: { address: QA_ADDRESS, chainId: 31337 },
    candidate,
    localReportHash: localHashOf(candidate),
    now,
    deployment: { chainId: 31337, contractAddress: '0x5FbDB2315678afecb367f032d93F642f64180aa3' },
    ...overrides,
  }
}

const codes = (overrides: Partial<ApprovalContext>) => approvalBlockers(ctx(overrides)).map((blocker) => blocker.code)

describe('approvalBlockers', () => {
  it('poprawny kandydat i operator QA na właściwej sieci: brak blokad', () => {
    expect(approvalBlockers(ctx())).toEqual([])
  })

  it('dane demo, brak logowania i brak roli QA', () => {
    expect(codes({ source: 'demo' })).toContain('DEMO')
    expect(codes({ session: { status: 'signed-out' } })).toContain('NOT_SIGNED_IN')
    expect(codes({ session: { status: 'signed-in', context: qaSession(QA_ADDRESS, ['OPERATOR_ROLE']) } })).toContain('NOT_QA')
  })

  it('portfel: rozłączony, inne konto niż sesja, zła sieć', () => {
    expect(codes({ wallet: {} })).toContain('WALLET_DISCONNECTED')
    expect(codes({ wallet: { address: VECTOR.report.stationAddress, chainId: 31337 } })).toEqual(['WALLET_ACCOUNT_MISMATCH'])
    expect(codes({ wallet: { address: QA_ADDRESS.toLowerCase(), chainId: 1 } })).toEqual(['WRONG_CHAIN'])
  })

  it('domena z backendu musi wskazywać tę samą sieć i kontrakt', () => {
    expect(codes({ candidate: vectorCandidate({ domain: { ...candidate.domain, chainId: 80002 } }) })).toEqual(['DOMAIN_MISMATCH'])
    expect(
      codes({ candidate: vectorCandidate({ domain: { ...candidate.domain, verifyingContract: '0x0000000000000000000000000000000000000001' } }) }),
    ).toEqual(['DOMAIN_MISMATCH'])
  })

  it('operator nie może mieć adresu stacji', () => {
    const station = VECTOR.report.stationAddress
    expect(codes({ session: { status: 'signed-in', context: qaSession(station) }, wallet: { address: station, chainId: 31337 } })).toEqual([
      'SAME_AS_STATION',
    ])
  })

  it('raport niezgodny z hashem do podpisu blokuje zatwierdzenie', () => {
    const tampered = vectorCandidate({ report: { ...candidate.report, qaPassed: false } })
    expect(codes({ candidate: tampered, localReportHash: localHashOf(tampered) })).toEqual(['HASH_MISMATCH'])
    expect(codes({ localReportHash: null })).toEqual(['HASH_MISMATCH'])
  })

  it('po terminie i przy zatwierdzeniu innego operatora', () => {
    expect(codes({ now: VECTOR.stageApproval.message.deadline })).toEqual(['EXPIRED'])
    expect(codes({ candidate: vectorCandidate({ approvalState: 'APPROVED_BY_OTHER' }) })).toEqual(['APPROVED_BY_OTHER'])
    expect(codes({ candidate: vectorCandidate({ approvalState: 'APPROVED_BY_YOU' }) })).toEqual([])
  })
})
