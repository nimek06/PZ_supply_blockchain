import { useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { getGenealogy, getImpact, getRecallStatus, linkComponents, recallBatch, type GenealogyDirection } from '../../lib/api/genealogyApi'
import type { CommandAccepted } from '../../lib/api/types'
import { config } from '../../lib/config'
import type { DataSource } from './dataSource'
import { demoGenealogy, demoImpact, demoLinkBatchComponents, demoRecallBatch, demoRecallStatus } from './demoData'

// Zapytania DEC-18: genealogia, stan akcji serwisowej i jej zasięg. Klucze zaczynają się od 'batch',
// więc odświeżenie partii (np. po recallu) odświeża też te widoki.

export const GENEALOGY_PAGE_SIZE = 20

export const dec18Keys = {
  genealogy: (source: DataSource, batchId: string, direction: GenealogyDirection, productType: string | null) =>
    ['batch', source, config.chainId, 'genealogy', batchId, direction, productType ?? ''] as const,
  recallStatus: (source: DataSource, batchId: string) => ['batch', source, config.chainId, 'recall-status', batchId] as const,
  impact: (source: DataSource, batchId: string) => ['batch', source, config.chainId, 'impact', batchId] as const,
}

export function useGenealogy(source: DataSource, batchId: string, direction: GenealogyDirection, productType: string | null) {
  return useInfiniteQuery({
    queryKey: dec18Keys.genealogy(source, batchId, direction, productType),
    queryFn: ({ pageParam, signal }) => {
      const request = { cursor: pageParam, limit: GENEALOGY_PAGE_SIZE, productType, signal }
      return source === 'demo' ? demoGenealogy(batchId, direction, request) : getGenealogy(batchId, direction, request)
    },
    initialPageParam: null as string | null,
    getNextPageParam: (lastPage) => lastPage.nextCursor,
  })
}

export function useRecallStatus(source: DataSource, batchId: string) {
  return useQuery({
    queryKey: dec18Keys.recallStatus(source, batchId),
    queryFn: ({ signal }) => (source === 'demo' ? demoRecallStatus(batchId, signal) : getRecallStatus(batchId, signal)),
  })
}

export function useImpact(source: DataSource, batchId: string | null) {
  return useQuery({
    queryKey: dec18Keys.impact(source, batchId ?? ''),
    queryFn: ({ signal }) => (source === 'demo' ? demoImpact(batchId!, signal) : getImpact(batchId!, signal)),
    enabled: batchId !== null,
  })
}

export function submitRecall(source: DataSource, batchId: string, reason: string, idempotencyKey: string): Promise<CommandAccepted> {
  return source === 'demo' ? demoRecallBatch(batchId, reason) : recallBatch(batchId, { reason }, idempotencyKey)
}

export function submitLinkComponents(
  source: DataSource,
  batchId: string,
  componentBatchIds: string[],
  idempotencyKey: string,
): Promise<CommandAccepted> {
  return source === 'demo'
    ? demoLinkBatchComponents(batchId, componentBatchIds)
    : linkComponents(batchId, { componentBatchIds }, idempotencyKey)
}
