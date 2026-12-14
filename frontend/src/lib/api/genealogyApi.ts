import { api } from './client'
import type {
  CommandAccepted,
  GenealogyPage,
  ImpactReport,
  LinkComponentsRequest,
  RecallRequest,
  RecallStatus,
} from './types'

// Genealogia partii i akcje serwisowe (DEC-18). Odczyt działa na backendzie Adama (W8-02, W8-03),
// zapis (dopinanie części, recall) czeka na backend Mikołaja (W8-04, W8-06).

export type GenealogyDirection = 'components' | 'used-in'

export interface GenealogyRequest {
  cursor: string | null
  limit: number
  productType?: string | null
  signal?: AbortSignal
}

/** Komponenty partii (`components`) albo partie, w których ją użyto (`used-in`). Strona po stronie. */
export async function getGenealogy(
  batchId: string,
  direction: GenealogyDirection,
  { cursor, limit, productType, signal }: GenealogyRequest,
): Promise<GenealogyPage> {
  const params: Record<string, string | number> = { limit }
  if (cursor !== null) params.cursor = cursor
  if (productType) params.productType = productType
  const { data } = await api.get<GenealogyPage>(`/batches/${encodeURIComponent(batchId)}/${direction}`, { params, signal })
  return data
}

export async function getRecallStatus(batchId: string, signal?: AbortSignal): Promise<RecallStatus> {
  const { data } = await api.get<RecallStatus>(`/batches/${encodeURIComponent(batchId)}/recall-status`, { signal })
  return data
}

/** Partie w górę drzewa, których dotyczy akcja serwisowa na tej partii. */
export async function getImpact(batchId: string, signal?: AbortSignal): Promise<ImpactReport> {
  const { data } = await api.get<ImpactReport>(`/batches/${encodeURIComponent(batchId)}/impact`, { signal })
  return data
}

export async function linkComponents(batchId: string, body: LinkComponentsRequest, idempotencyKey: string): Promise<CommandAccepted> {
  const { data } = await api.post<CommandAccepted>(`/batches/${encodeURIComponent(batchId)}/components`, body, {
    headers: { 'Idempotency-Key': idempotencyKey },
  })
  return data
}

export async function recallBatch(batchId: string, body: RecallRequest, idempotencyKey: string): Promise<CommandAccepted> {
  const { data } = await api.post<CommandAccepted>(`/batches/${encodeURIComponent(batchId)}/recall`, body, {
    headers: { 'Idempotency-Key': idempotencyKey },
  })
  return data
}
