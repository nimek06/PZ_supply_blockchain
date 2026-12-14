import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import type { Tone } from '../../components/ui/tone'
import type { BatchResponse, HistoryEntry } from '../../lib/api/types'
import type { Verdict } from '../../lib/integrity/reportIntegrity'
import type { DataSource } from '../batches/dataSource'
import { ReportView } from '../batches/ReportView'
import { TamperPanel } from './TamperPanel'
import { expectedFor, useReportIntegrity } from './useReportIntegrity'

const VERDICTS: Record<Verdict, { label: string; description: string | null; tone: Tone }> = {
  match: { label: 'raport zgodny', description: null, tone: 'success' },
  mismatch: {
    label: 'raport niezgodny',
    description: 'Raport pod tym CID różni się od tego, który zapisano w łańcuchu.',
    tone: 'danger',
  },
  unverifiable: {
    label: 'brak możliwości weryfikacji',
    description: 'Nie udało się porównać raportu. To nie jest ani potwierdzenie, ani dowód zmiany.',
    tone: 'warning',
  },
}

const CHECK_MARKS: Record<Verdict, string> = { match: 'zgodne', mismatch: 'niezgodne', unverifiable: 'nie sprawdzono' }

interface Props {
  source: DataSource
  batch: Pick<BatchResponse, 'batchId' | 'batchNumber'>
  entry: HistoryEntry
}

// Wynik sprawdzenia raportu jednego wpisu historii. Porównanie z danymi zdarzenia z historii serwera (indexer).
export function ReportIntegrity({ source, batch, entry }: Props) {
  const query = useReportIntegrity(source, entry.cid, expectedFor(batch, entry))

  if (query.isPending) {
    return (
      <p className="text-sm text-muted" role="status">
        Sprawdzam raport w IPFS…
      </p>
    )
  }
  // Wyjątek zostaje tylko po anulowaniu; i tak nie jest to sukces.
  const result = query.data ?? null
  const verdict: Verdict = result?.verdict ?? 'unverifiable'
  const view = VERDICTS[verdict]

  return (
    <div className="grid gap-2" data-verdict={verdict}>
      <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
        <Badge tone={view.tone}>{view.label}</Badge>
        {verdict === 'unverifiable' && (
          <Button variant="ghost" onClick={() => void query.refetch()} disabled={query.isFetching}>
            {query.isFetching ? 'Sprawdzam…' : 'Sprawdź ponownie'}
          </Button>
        )}
      </div>
      {verdict === 'mismatch' && result ? (
        <TamperPanel result={result} />
      ) : (
        view.description && <p className="text-sm">{view.description}</p>
      )}
      {result && (
        <details className="fold">
          <summary>Raport i sprawdzenie</summary>
          <div className="grid gap-4 pb-4">
            <table className="text-left text-sm">
              <tbody>
                {result.checks.map((check) => (
                  <tr key={check.id} className="border-b border-line align-baseline last:border-b-0">
                    <th scope="row" className="py-1.5 pr-6 font-medium whitespace-nowrap">
                      {check.label}
                    </th>
                    <td
                      className={`py-1.5 font-semibold ${check.verdict === 'mismatch' ? 'text-bad' : check.verdict === 'match' ? 'text-ok' : 'text-warn'}`}
                    >
                      {CHECK_MARKS[check.verdict]}
                      {check.detail && <span className="block text-xs font-normal break-all text-muted">{check.detail}</span>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            {result.text !== null && <ReportView report={result.report} text={result.text} />}
          </div>
        </details>
      )}
    </div>
  )
}
