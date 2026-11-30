import { Link, useParams } from 'react-router'
import { Alert } from '../../components/ui/Alert'
import { BatchHistory } from '../batches/BatchHistory'
import { BatchLookup } from '../batches/BatchLookup'
import { useDataSource } from '../batches/dataSource'
import { normalizeBatchNumber } from '../batches/stages'

// Publiczny widok bez portfela: partia i historia etapów z łańcucha.
// Sprawdzenie raportu z IPFS względem hasha dochodzi w pełnym paszporcie (tydzień 7).
export function PassportPage() {
  const { batchNumber: raw = '' } = useParams()
  const [source] = useDataSource()
  const batchNumber = normalizeBatchNumber(raw)

  if (!batchNumber) {
    return <Alert tone="danger" title="Nieprawidłowy numer partii">Numer ma format B-RRRR-NNNN.</Alert>
  }
  return (
    <div className="grid gap-6">
      <div className="flex flex-wrap items-baseline justify-between gap-x-6 gap-y-1">
        <h1 className="text-xl font-semibold text-muted">Paszport partii</h1>
        <Link to="/" className="text-sm text-muted underline underline-offset-4 hover:text-ink">
          Sprawdź inną partię
        </Link>
      </div>
      <BatchLookup source={source} batchNumber={batchNumber} showQr>
        {(batch) => <BatchHistory source={source} batchId={batch.batchId} />}
      </BatchLookup>
    </div>
  )
}
