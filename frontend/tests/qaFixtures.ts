import vector from '../../shared/fixtures/signature-vector.json'
import type { QaCandidate, SessionContext } from '../src/lib/api/types'

// Kandydat QA z wektora T008 (raport etapu 2 i podpis operatora Anvil #2). Tylko do testów.

export const VECTOR = vector as unknown as {
  batchNumber: string
  report: Record<string, unknown> & { batchId: string; stageId: number; stationAddress: string }
  reportHash: string
  stageApproval: { message: { deadline: number }; digest: string; signature: `0x${string}`; signer: `0x${string}` }
}

// Publiczne klucze deweloperskie Anvila, tylko lokalnie.
export const ANVIL_STATION_KEY = '0x59c6995e998f97a5a0044966f0945389dc9e86dae88c7a8412f4603b6b78690d'
export const ANVIL_QA_KEY = '0x5de4111afa1a4b94908f83103eb1f1706367c2e68ca870fc3fb9a804cdab365a'
export const QA_ADDRESS = VECTOR.stageApproval.signer

export const COMMAND_ID = '11111111-1111-4111-8111-111111111111'

export function vectorCandidate(fields: Partial<QaCandidate> = {}): QaCandidate {
  const deadline = VECTOR.stageApproval.message.deadline
  return {
    commandId: COMMAND_ID,
    batchId: VECTOR.report.batchId,
    batchNumber: VECTOR.batchNumber,
    stageId: VECTOR.report.stageId,
    station: VECTOR.report.stationAddress,
    reportHash: VECTOR.reportHash,
    cid: 'bafkreib4pqtikzdjlj4zigobmd63lig7u6oqxvbvqbk6qdudkjeubguuu4',
    report: VECTOR.report as QaCandidate['report'],
    deadline,
    approvalDeadlineSuggested: deadline,
    domain: { name: 'SupplyChain', version: '1', chainId: 31337, verifyingContract: '0x5fbdb2315678afecb367f032d93f642f64180aa3' },
    approvalState: 'NONE',
    ...fields,
  }
}

export function qaSession(address: string = QA_ADDRESS, roles: SessionContext['roles'] = ['QA_INSPECTOR_ROLE']): SessionContext {
  return { address, roles, expiresAt: 4_000_000_000, chainId: 31337, verifyingContract: '0x5FbDB2315678afecb367f032d93F642f64180aa3' }
}
