import type { ReactNode } from 'react'
import { BatchQrCode } from '../../components/qr/BatchQrCode'
import { Alert } from '../../components/ui/Alert'
import { Badge } from '../../components/ui/Badge'
import { Field, Fields } from '../../components/ui/Field'
import { Mono } from '../../components/ui/Mono'
import type { BatchResponse } from '../../lib/api/types'
import type { DataSource } from './dataSource'
import { DemoBadge } from './DemoNotice'
import { StageProgress } from './StageProgress'
import { productTypeName } from './productTypes'
import { stageName } from './stages'

interface Props {
  batch: BatchResponse
  source: DataSource
  updatedAt?: number
  showQr?: boolean
  /** Akcje obok nagłówka, np. odświeżenie. */
  actions?: ReactNode
}

// Stan partii jak status przesyłki: numer, jedno zdanie o tym, co dalej, pasek etapów i dane z etykiety.
export function BatchSummary({ batch, source, updatedAt, showQr = false, actions }: Props) {
  const stale = batch.projection.stale === true
  const qr = showQr && source === 'api'
  return (
    <section className="grid gap-6 bg-panel p-5 sm:p-7">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          {batch.productType && <p className="text-lg font-bold text-muted">{productTypeName(batch.productType)}</p>}
          <h2 className="text-3xl font-extrabold sm:text-4xl">{`Partia ${batch.batchNumber}`}</h2>
          <div className="mt-2 flex flex-wrap gap-2">
            {batch.recalled && <Badge tone="danger">wycofana</Badge>}
            {batch.completed ? <Badge tone="success">ukończona</Badge> : <Badge tone="pending">w produkcji</Badge>}
            <DemoBadge source={source} />
          </div>
        </div>
        {actions}
      </div>
      {stale && (
        <Alert tone="warning" title="Dane mogą być nieaktualne">
          Serwer nie odczytał jeszcze najnowszych bloków. Ostatni odczytany blok: {batch.projection.lastIndexedBlock}.
        </Alert>
      )}
      {batch.completed ? (
        <p className="text-xl font-bold">Wszystkie etapy są potwierdzone w łańcuchu.</p>
      ) : (
        batch.nextStage !== null && (
          <p className="text-xl font-bold">
            Czeka na raport stacji: {stageName(batch.nextStage).toLowerCase()} (etap {batch.nextStage}).
          </p>
        )
      )}
      <StageProgress batch={batch} />
      <div className={`grid gap-6 border-t border-line pt-5 ${qr ? 'sm:grid-cols-[1fr_auto]' : ''}`}>
        <Fields>
          <Field label="ID partii" wide>
            <Mono>{batch.batchId}</Mono>
          </Field>
          <Field label="Odczyt do bloku">
            {batch.projection.lastIndexedBlock}
            {stale ? ', dane nieaktualne' : ''}
          </Field>
          {batch.productType && (
            <Field label="Typ produktu">
              <Mono>{batch.productType}</Mono>
            </Field>
          )}
          <Field label="Wymagane potwierdzenia">{batch.projection.requiredConfirmations}</Field>
          {updatedAt !== undefined && updatedAt > 0 && <Field label="Odczytano">{new Date(updatedAt).toLocaleTimeString('pl-PL')}</Field>}
        </Fields>
        {qr && <BatchQrCode batchNumber={batch.batchNumber} appOrigin={window.location.origin} />}
      </div>
    </section>
  )
}
