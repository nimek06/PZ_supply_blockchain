import { BatchQrCode } from '../../components/qr/BatchQrCode'
import { Alert } from '../../components/ui/Alert'
import { Badge } from '../../components/ui/Badge'
import { Field, Fields } from '../../components/ui/Field'
import { Mono } from '../../components/ui/Mono'
import type { BatchResponse } from '../../lib/api/types'
import type { DataSource } from './dataSource'
import { DemoBadge } from './DemoNotice'
import { StageProgress } from './StageProgress'
import { stageName } from './stages'

interface Props {
  batch: BatchResponse
  source: DataSource
  updatedAt?: number
  showQr?: boolean
}

export function BatchSummary({ batch, source, updatedAt, showQr = false }: Props) {
  const stale = batch.projection.stale === true
  return (
    <section className="rounded-lg border border-line bg-panel">
      <div className="grid gap-5 p-4 sm:p-6">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
          <h2 className="text-2xl font-semibold sm:text-3xl">{`Partia ${batch.batchNumber}`}</h2>
          {batch.completed ? <Badge tone="success">ukończona</Badge> : <Badge tone="pending">w produkcji</Badge>}
          <DemoBadge source={source} />
        </div>
        {stale && (
          <Alert tone="warning" title="Dane mogą być nieaktualne">
            Serwer nie odczytał jeszcze najnowszych bloków. Ostatni odczytany blok: {batch.projection.lastIndexedBlock}.
          </Alert>
        )}
        <StageProgress batch={batch} />
        {!batch.completed && batch.nextStage !== null && (
          <p className="text-[15px]">
            Czeka na raport stacji: {stageName(batch.nextStage).toLowerCase()} (etap {batch.nextStage}).
          </p>
        )}
      </div>
      <div className="flex flex-col gap-6 border-t border-line bg-floor/40 p-4 sm:flex-row sm:items-start sm:justify-between sm:p-6">
        <Fields>
          <Field label="ID partii">
            <Mono>{batch.batchId}</Mono>
          </Field>
          <Field label="Stan odczytu">
            blok {batch.projection.lastIndexedBlock}, wymagane potwierdzenia: {batch.projection.requiredConfirmations}
            {stale ? ', dane nieaktualne' : ''}
          </Field>
          {updatedAt !== undefined && updatedAt > 0 && (
            <Field label="Odczytano">{new Date(updatedAt).toLocaleTimeString('pl-PL')}</Field>
          )}
        </Fields>
        {showQr && source === 'api' && <BatchQrCode batchNumber={batch.batchNumber} appOrigin={window.location.origin} />}
      </div>
    </section>
  )
}
