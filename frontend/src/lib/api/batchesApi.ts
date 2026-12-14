import { api } from './client'
import type { BatchResponse, CommandAccepted, CreateBatchRequest, HistoryPage } from './types'

export async function getBatch(batchId: string, signal?: AbortSignal): Promise<BatchResponse> {
  const { data } = await api.get<BatchResponse>(`/batches/${encodeURIComponent(batchId)}`, { signal })
  return data
}

export async function getBatchByNumber(batchNumber: string, signal?: AbortSignal): Promise<BatchResponse> {
  const { data } = await api.get<BatchResponse>(`/batch-numbers/${encodeURIComponent(batchNumber)}`, { signal })
  return data
}

export interface HistoryRequest {
  cursor: string | null
  limit: number
  signal?: AbortSignal
}

/** Jedna strona potwierdzonych etapów. Kursor jest nieprzezroczysty, przekazujemy go bez zmian. */
export async function getBatchHistory(batchId: string, { cursor, limit, signal }: HistoryRequest): Promise<HistoryPage> {
  const params: Record<string, string | number> = { limit }
  if (cursor !== null) params.cursor = cursor
  const { data } = await api.get<HistoryPage>(`/batches/${encodeURIComponent(batchId)}/history`, { params, signal })
  return data
}

/**
 * Ten sam `idempotencyKey` dla ponowienia tego samego zamiaru, nowy dla nowej partii.
 * Puste pola DEC-18 nie są wysyłane, więc bez nich idzie `{}` jak dotąd.
 */
export async function createBatch(idempotencyKey: string, request: CreateBatchRequest = {}): Promise<CommandAccepted> {
  const { data } = await api.post<CommandAccepted>('/batches', request, { headers: { 'Idempotency-Key': idempotencyKey } })
  return data
}
