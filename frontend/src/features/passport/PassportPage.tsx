import { Fragment } from 'react'
import { Link, useParams, useSearchParams } from 'react-router'
import { Alert } from '../../components/ui/Alert'
import { Band } from '../../components/ui/Band'
import { BatchHistory } from '../batches/BatchHistory'
import { BatchLookup } from '../batches/BatchLookup'
import { useDataSource } from '../batches/dataSource'
import { productTypeName } from '../batches/productTypes'
import { normalizeBatchNumber } from '../batches/stages'
import { DeliveryRoute } from './DeliveryRoute'
import { DppCard } from './DppCard'
import { Genealogy } from './Genealogy'
import { RecallBanner } from './RecallBanner'
import { parseTrail, passportHref } from './trail'
import { ReportIntegrity } from './ReportIntegrity'
import { TamperSummary } from './TamperSummary'

const FOOTNOTE = 'Raporty są pobierane z IPFS i porównywane ze zdarzeniami z łańcucha, które podaje indexer serwera.'

// Publiczny widok bez portfela: partia, historia etapów z łańcucha i weryfikacja każdego raportu.
export function PassportPage() {
  const { batchNumber: raw = '' } = useParams()
  const [source] = useDataSource()
  const batchNumber = normalizeBatchNumber(raw)
  const [params] = useSearchParams()
  const trail = parseTrail(params.get('trail'))
  const demo = source === 'demo'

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
          {/* Ścieżka po drzewie części, np. E-bike › Bateria › Śrubki. Każdy krok to link do paszportu tej partii. */}
          {trail.map((step, index) => (
            <Fragment key={`${step.batchNumber}-${index}`}>
              <Link to={passportHref(step.batchNumber, { trail: trail.slice(0, index), demo })} className="hover:text-ink hover:underline">
                {productTypeName(step.productType)} {step.batchNumber}
              </Link>
              <span aria-hidden className="mx-2">
                ›
              </span>
            </Fragment>
          ))}
          <h1 className="inline font-sans font-semibold tracking-normal text-ink">Paszport partii</h1>
        </span>
        <Link to="/" className="font-semibold text-ink underline decoration-signal decoration-[3px] underline-offset-[5px]">
          Sprawdź inną partię
        </Link>
      </nav>
      {batchNumber ? (
        <BatchLookup source={source} batchNumber={batchNumber} showQr>
          {(batch) => (
            <>
              <RecallBanner source={source} batch={batch} trail={trail} />
              <DppCard source={source} batch={batch} />
              <Genealogy source={source} batch={batch} direction="components" trail={trail} />
              <Genealogy source={source} batch={batch} direction="used-in" trail={trail} />
              <BatchHistory
                source={source}
                batchId={batch.batchId}
                footnote={FOOTNOTE}
                renderEntryExtra={(entry) => <ReportIntegrity source={source} batch={batch} entry={entry} />}
                renderSummary={(entries) => (
                  <>
                    <TamperSummary source={source} batch={batch} entries={entries} />
                    <DeliveryRoute source={source} batch={batch} entries={entries} />
                  </>
                )}
              />
            </>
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
