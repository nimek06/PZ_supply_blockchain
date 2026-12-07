import { Link, useParams } from 'react-router'
import { Alert } from '../../components/ui/Alert'
import { Band } from '../../components/ui/Band'
import { BatchHistory } from '../batches/BatchHistory'
import { BatchLookup } from '../batches/BatchLookup'
import { useDataSource } from '../batches/dataSource'
import { normalizeBatchNumber } from '../batches/stages'
import { ReportIntegrity } from './ReportIntegrity'

const FOOTNOTE = 'Raporty są pobierane z IPFS i porównywane ze zdarzeniami z łańcucha, które podaje indexer serwera.'

// Publiczny widok bez portfela: partia, historia etapów z łańcucha i weryfikacja każdego raportu.
export function PassportPage() {
  const { batchNumber: raw = '' } = useParams()
  const [source] = useDataSource()
  const batchNumber = normalizeBatchNumber(raw)

  return (
    <Band className="grid gap-6">
      <nav aria-label="Ścieżka" className="flex flex-wrap items-center justify-between gap-2 text-sm text-muted">
        <span>
          <Link to="/" className="hover:text-ink hover:underline">
            Start
          </Link>
          <span aria-hidden className="mx-2">
            ›
          </span>
          <h1 className="inline font-sans font-semibold tracking-normal text-ink">Paszport partii</h1>
        </span>
        <Link to="/" className="font-semibold text-ink underline decoration-signal decoration-[3px] underline-offset-[5px]">
          Sprawdź inną partię
        </Link>
      </nav>
      {batchNumber ? (
        <BatchLookup source={source} batchNumber={batchNumber} showQr>
          {(batch) => (
            <BatchHistory
              source={source}
              batchId={batch.batchId}
              footnote={FOOTNOTE}
              renderEntryExtra={(entry) => <ReportIntegrity source={source} batch={batch} entry={entry} />}
            />
          )}
        </BatchLookup>
      ) : (
        <Alert tone="danger" title="Nieprawidłowy numer partii">
          Numer ma format B-RRRR-NNNN.
        </Alert>
      )}
    </Band>
  )
}
