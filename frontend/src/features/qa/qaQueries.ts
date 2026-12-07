import { useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { ApiError } from '../../lib/api/client'
import { getQaCandidate, listQaCandidates } from '../../lib/api/qaApi'
import type { BatchResponse } from '../../lib/api/types'
import { config } from '../../lib/config'
import type { DataSource } from '../batches/dataSource'
import { demoQaCandidate, demoQaCandidates } from './qaDemoData'

export const QA_POLL_MS = 5_000
export const QA_PAGE_SIZE = 20

export const qaKeys = {
  all: ['qa'] as const,
  list: (source: DataSource) => ['qa', source, config.chainId, 'list'] as const,
  candidate: (source: DataSource, commandId: string) => ['qa', source, config.chainId, 'candidate', commandId] as const,
}

/** Odpytuje dalej przy braku sieci i 5xx, kończy na trwałym błędzie (401, 403, 404). */
export function pollUnlessPermanent(query: { state: { error: unknown } }): number | false {
  const { error } = query.state
  if (error instanceof ApiError && error.status !== null && error.status < 500) return false
  return QA_POLL_MS
}

/** Chroniona kolejka WAITING_FOR_QA. Nowi kandydaci pojawiają się sami, bez przeładowania. */
export function useQaCandidates(source: DataSource, enabled: boolean) {
  return useInfiniteQuery({
    queryKey: qaKeys.list(source),
    queryFn: ({ pageParam, signal }) => (source === 'demo' ? demoQaCandidates(signal) : listQaCandidates(pageParam, QA_PAGE_SIZE, signal)),
    initialPageParam: null as string | null,
    getNextPageParam: (lastPage) => lastPage.nextCursor,
    enabled,
    refetchInterval: pollUnlessPermanent,
  })
}

export function useQaCandidate(source: DataSource, commandId: string | null, enabled: boolean) {
  return useQuery({
    queryKey: qaKeys.candidate(source, commandId ?? ''),
    queryFn: ({ signal }) => (source === 'demo' ? demoQaCandidate(commandId!, signal) : getQaCandidate(commandId!, signal)),
    enabled: enabled && commandId !== null,
    refetchInterval: pollUnlessPermanent,
  })
}

/** Etap jest za partią, gdy indexer potwierdził zdarzenie i projekcja przesunęła `nextStage`. */
export function stagePassed(batch: Pick<BatchResponse, 'completed' | 'nextStage'>, stageId: number): boolean {
  return batch.completed || (batch.nextStage !== null && batch.nextStage > stageId)
}
