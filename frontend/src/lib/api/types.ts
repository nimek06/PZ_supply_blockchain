import type { components } from './schema.gen'

// Krótkie nazwy typów z OpenAPI. Plik schema.gen.ts generuje `npm run gen:api`, nie edytuj go ręcznie.
type Schemas = components['schemas']

export type Problem = Schemas['Problem']
export type AuthChallenge = Schemas['AuthChallenge']
export type AuthSession = Schemas['AuthSession']
export type SessionContext = Schemas['SessionContext']
export type Role = Schemas['Role']
export type ProjectionFreshness = Schemas['ProjectionFreshness']
export type CommandAccepted = Schemas['CommandAccepted']
export type CommandStatus = Schemas['CommandStatus']
export type CommandState = Schemas['CommandState']
export type Outcome = Schemas['Outcome']
export type QaCandidate = Schemas['QaCandidate']
export type QaCandidatePage = Schemas['QaCandidatePage']
export type QaApprovalRequest = Schemas['QaApprovalRequest']
export type Eip712Domain = Schemas['Eip712Domain']

// DEC-18 (tydzień 8). Backend Adama (W8-01..W8-03) już zwraca te pola i endpointy, ale openapi.yaml
// ich jeszcze nie opisuje (W7-06). Do tego czasu typy są tu, przepisane z DTO backendu
// (BatchResponse, HistoryEntryResponse, BatchComponentPageResponse, BatchRecallStatusResponse,
// BatchImpactResponse). Po `npm run gen:api` z nowym OpenAPI zastąpi je schema.gen.ts.

export type StageCode = Schemas['StageCode'] | 'DELIVERY'
export type HistoryOutcome = Schemas['HistoryEntry']['outcome'] | 'IN_TRANSIT'

export interface BatchDec18Fields {
  productType: string
  dppMetadataHash: string | null
  dppIpfsCid: string | null
  componentCount: number
  usedInCount: number
  recalled: boolean
  recallReasonHash: string | null
  recallReasonCid: string | null
}

/** Pola DEC-18 są opcjonalne, bo starszy backend ich nie zwraca. */
export type BatchResponse = Schemas['BatchResponse'] & Partial<BatchDec18Fields>

export type HistoryEntry = Omit<Schemas['HistoryEntry'], 'outcome' | 'stageCode'> & {
  outcome: HistoryOutcome
  stageCode: StageCode
}
export type HistoryPage = Omit<Schemas['HistoryPage'], 'items'> & { items: HistoryEntry[] }

/** Wpis listy komponentów albo "użyta w partiach". */
export interface GenealogyItem {
  batchId: string
  batchNumber: string
  productType: string
  completed: boolean
  recalled: boolean
  txHash: string
  blockNumber: number
  blockTimestamp: number
}

export interface GenealogyPage {
  items: GenealogyItem[]
  nextCursor: string | null
  projection: ProjectionFreshness
}

export interface RecalledComponent {
  depth: number
  batchId: string
  batchNumber: string
  productType: string
  recallReasonHash: string | null
  recallReasonCid: string | null
  recallBlockNumber: number | null
  recallBlockTimestamp: number | null
  recallTxHash: string | null
}

export interface RecallStatus {
  batchId: string
  batchNumber: string
  directlyRecalled: boolean
  anyComponentRecalled: boolean
  recallReasonHash: string | null
  recallReasonCid: string | null
  recallBlockNumber: number | null
  recallBlockTimestamp: number | null
  recallTxHash: string | null
  recalledComponents: RecalledComponent[]
  projection: ProjectionFreshness
}

export interface ImpactedBatch {
  depth: number
  batchId: string
  batchNumber: string
  productType: string
  completed: boolean
  recalled: boolean
  lastStageId: number | null
  lastStageCode: string | null
  lastOutcome: string | null
  lastCid: string | null
  lastBlockTimestamp: number | null
}

export interface ImpactReport {
  sourceBatchId: string
  sourceBatchNumber: string
  sourceProductType: string
  sourceRecalled: boolean
  impactedBatches: ImpactedBatch[]
  projection: ProjectionFreshness
}

// Ciała żądań zapisu według W7-06 w planie tygodnia 7. Backend ich jeszcze nie przyjmuje (W8-04, W8-06);
// po OpenAPI Mikołaja sprawdzić nazwy pól.

export interface CreateBatchRequest {
  productType?: string
  componentBatchIds?: string[]
  dppMetadata?: Record<string, unknown>
}

export interface LinkComponentsRequest {
  componentBatchIds: string[]
}

export interface RecallRequest {
  reason: string
}
