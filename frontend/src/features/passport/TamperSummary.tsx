import { useQueries } from '@tanstack/react-query'
import { Alert } from '../../components/ui/Alert'
import type { BatchResponse, HistoryEntry } from '../../lib/api/types'
import type { DataSource } from '../batches/dataSource'
import { stageName } from '../batches/stages'
import { expectedFor, reportIntegrityQuery } from './useReportIntegrity'

interface Props {
  source: DataSource
  batch: Pick<BatchResponse, 'batchId' | 'batchNumber'>
  entries: HistoryEntry[]
}

// Podsumowanie nad historią: od razu widać, czy któryś raport podmieniono. Korzysta z tych samych zapytań co wpisy.
export function TamperSummary({ source, batch, entries }: Props) {
  const results = useQueries({
    queries: entries.map((entry) => reportIntegrityQuery(source, entry.cid, expectedFor(batch, entry))),
  })
  if (entries.length === 0) return null
  if (results.some((result) => result.isPending)) {
    return (
      <p className="text-sm text-muted" role="status">
        Sprawdzam raporty w IPFS…
      </p>
    )
  }
  const verdicts = results.map((result) => result.data?.verdict ?? 'unverifiable')
  const tampered = entries.filter((_, index) => verdicts[index] === 'mismatch')
  const unverifiable = verdicts.filter((verdict) => verdict === 'unverifiable').length

  if (tampered.length > 0) {
    return (
      <Alert tone="danger" title={`Wykryto podmieniony raport: ${tampered.length} z ${entries.length}`}>
        Niezgodne etapy: {tampered.map((entry) => `${entry.stageId} ${stageName(entry.stageId).toLowerCase()}`).join(', ')}. Szczegóły i
        porównanie hashy są przy wpisach poniżej.
      </Alert>
    )
  }
  if (unverifiable > 0) {
    return (
      <Alert tone="warning" title={`Nie udało się sprawdzić ${unverifiable} z ${entries.length} raportów`}>
        Pozostałe są zgodne z łańcuchem. Niesprawdzony raport to nie jest ani potwierdzenie, ani dowód zmiany.
      </Alert>
    )
  }
  return (
    <Alert tone="success" title={`Wszystkie raporty zgodne z łańcuchem (${entries.length})`}>
      Każdy plik z IPFS ma ten sam hash, partię, etap i stację co zdarzenie w łańcuchu.
    </Alert>
  )
}
