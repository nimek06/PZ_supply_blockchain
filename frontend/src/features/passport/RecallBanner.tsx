import { Link } from 'react-router'
import { Alert } from '../../components/ui/Alert'
import type { BatchResponse } from '../../lib/api/types'
import { formatUnix } from '../../lib/time'
import type { DataSource } from '../batches/dataSource'
import { useRecallStatus } from '../batches/dec18Queries'
import { productTypeName } from '../batches/productTypes'
import { useDocument } from './documentQuery'
import { passportHref, type TrailStep } from './trail'

// Akcja serwisowa (Instant Recall): partia wycofana sama albo przez wycofaną część w dowolnej głębokości drzewa.

function Reason({ source, cid, hash }: { source: DataSource; cid: string | null; hash: string | null }) {
  const query = useDocument(source, cid, hash)
  if (!cid || !hash) return null
  const reason = query.data?.verdict === 'match' ? query.data.doc?.reason : null
  if (typeof reason === 'string') return <p>Powód: {reason}</p>
  if (query.isPending) return <p>Pobieram powód z IPFS…</p>
  return <p>Nie udało się sprawdzić powodu w IPFS (CID {cid}).</p>
}

export function RecallBanner({ source, batch, trail }: { source: DataSource; batch: BatchResponse; trail: TrailStep[] }) {
  const query = useRecallStatus(source, batch.batchId)
  const status = query.data
  if (!status || (!status.directlyRecalled && !status.anyComponentRecalled)) return null
  const here = [...trail, { batchNumber: batch.batchNumber, productType: batch.productType ?? null }]

  return (
    <div className="grid gap-2">
      {status.directlyRecalled && (
        <Alert tone="danger" title="Partia wycofana (akcja serwisowa)">
          <Reason source={source} cid={status.recallReasonCid} hash={status.recallReasonHash} />
          {status.recallBlockTimestamp != null && <p>Zapisano w łańcuchu {formatUnix(status.recallBlockTimestamp)}.</p>}
        </Alert>
      )}
      {status.anyComponentRecalled && (
        <Alert tone="danger" title="Wycofano część użytą w tej partii">
          <ul className="list-disc pl-5">
            {status.recalledComponents.map((component) => (
              <li key={component.batchId}>
                <Link
                  className="font-semibold underline"
                  to={passportHref(component.batchNumber, { trail: here, demo: source === 'demo' })}
                >
                  {productTypeName(component.productType)} {component.batchNumber}
                </Link>
                {component.depth > 1 ? `, poziom ${component.depth} w drzewie części` : ''}
              </li>
            ))}
          </ul>
        </Alert>
      )}
    </div>
  )
}
