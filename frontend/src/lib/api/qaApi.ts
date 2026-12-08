import { api } from './client'
import type { CommandStatus, QaApprovalRequest, QaCandidate, QaCandidatePage } from './types'

// Chroniona kolejka kontroli QA (rola QA_INSPECTOR_ROLE). Kandydaci to polecenia w WAITING_FOR_QA.

export async function listQaCandidates(cursor: string | null, limit: number, signal?: AbortSignal): Promise<QaCandidatePage> {
  const params: Record<string, string | number> = { limit }
  if (cursor !== null) params.cursor = cursor
  const { data } = await api.get<QaCandidatePage>('/qa/candidates', { params, signal })
  return data
}

export async function getQaCandidate(commandId: string, signal?: AbortSignal): Promise<QaCandidate> {
  const { data } = await api.get<QaCandidate>(`/qa/candidates/${encodeURIComponent(commandId)}`, { signal })
  return data
}

/** Ten sam operator może wysłać ten sam podpis ponownie, backend odpowie idempotentnie 200. */
export async function submitQaApproval(commandId: string, body: QaApprovalRequest): Promise<CommandStatus> {
  const { data } = await api.post<CommandStatus>(`/qa/candidates/${encodeURIComponent(commandId)}/approval`, body)
  return data
}
