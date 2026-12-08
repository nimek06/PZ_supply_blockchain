import { useQuery } from '@tanstack/react-query'
import { config } from '../../lib/config'
import { fetchReportText } from '../../lib/ipfs/gateway'
import { verifyReport, type ExpectedReport } from '../../lib/integrity/reportIntegrity'
import type { DataSource } from '../batches/dataSource'
import { demoFetchReport } from '../batches/demoReports'

export const integrityKeys = {
  all: ['report-integrity'] as const,
  report: (source: DataSource, cid: string, expected: ExpectedReport) =>
    ['report-integrity', source, config.chainId, cid, expected.reportHash, expected.batchId, expected.stageId, expected.station] as const,
}

/**
 * Wynik sprawdzenia raportu. Treść pod CID się nie zmienia, więc wynik nie wygasa;
 * `unverifiable` (np. Kubo niedostępne) można sprawdzić ponownie przez refetch.
 */
export function useReportIntegrity(source: DataSource, cid: string, expected: ExpectedReport) {
  return useQuery({
    queryKey: integrityKeys.report(source, cid, expected),
    queryFn: ({ signal }) => verifyReport(cid, expected, { signal, fetcher: source === 'demo' ? demoFetchReport : fetchReportText }),
    staleTime: Infinity,
    retry: false,
  })
}
