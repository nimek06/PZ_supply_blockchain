import { queryOptions, useQuery } from '@tanstack/react-query'
import type { BatchResponse, HistoryEntry } from '../../lib/api/types'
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

/** Z czym porównujemy raport: dane zdarzenia z historii i numer partii. */
export function expectedFor(batch: Pick<BatchResponse, 'batchId' | 'batchNumber'>, entry: HistoryEntry): ExpectedReport {
  return {
    reportHash: entry.reportHash,
    batchNumber: batch.batchNumber,
    batchId: batch.batchId,
    stageId: entry.stageId,
    station: entry.station,
  }
}

/**
 * Zapytanie o wynik sprawdzenia raportu. Treść pod CID się nie zmienia, więc wynik nie wygasa;
 * `unverifiable` (np. Kubo niedostępne) można sprawdzić ponownie przez refetch.
 * Ten sam klucz w każdym widoku, więc wpis historii i podsumowanie nie pobierają raportu dwa razy.
 */
export function reportIntegrityQuery(source: DataSource, cid: string, expected: ExpectedReport) {
  return queryOptions({
    queryKey: integrityKeys.report(source, cid, expected),
    queryFn: ({ signal }) => verifyReport(cid, expected, { signal, fetcher: source === 'demo' ? demoFetchReport : fetchReportText }),
    staleTime: Infinity,
    retry: false,
  })
}

export function useReportIntegrity(source: DataSource, cid: string, expected: ExpectedReport) {
  return useQuery(reportIntegrityQuery(source, cid, expected))
}
