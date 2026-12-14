import { queryOptions, useQuery } from '@tanstack/react-query'
import { config } from '../../lib/config'
import { verifyDocument } from '../../lib/integrity/documentIntegrity'
import { fetchReportText } from '../../lib/ipfs/gateway'
import type { DataSource } from '../batches/dataSource'
import { demoFetchReport } from '../batches/demoReports'

// Dokument z IPFS sprawdzany względem hasha z łańcucha (dppMetadata, powód akcji serwisowej). Treść pod CID się nie zmienia.
export function documentQuery(source: DataSource, cid: string | null, expectedHash: string | null) {
  return queryOptions({
    queryKey: ['document-integrity', source, config.chainId, cid ?? '', expectedHash ?? ''] as const,
    queryFn: ({ signal }) => verifyDocument(cid!, expectedHash!, { signal, fetcher: source === 'demo' ? demoFetchReport : fetchReportText }),
    enabled: cid !== null && expectedHash !== null,
    staleTime: Infinity,
    retry: false,
  })
}

export function useDocument(source: DataSource, cid: string | null | undefined, expectedHash: string | null | undefined) {
  return useQuery(documentQuery(source, cid ?? null, expectedHash ?? null))
}
