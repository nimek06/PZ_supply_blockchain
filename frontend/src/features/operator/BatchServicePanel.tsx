import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useEffect, useId, useRef, useState, type FormEvent } from 'react'
import { useSession } from '../../app/session'
import { Alert } from '../../components/ui/Alert'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import type { BatchResponse } from '../../lib/api/types'
import { batchIdOf } from '../../lib/blockchain/typedData'
import { BatchNumberForm } from '../batches/BatchNumberForm'
import { useBatchByNumber } from '../batches/batchQueries'
import type { DataSource } from '../batches/dataSource'
import { submitLinkComponents, submitRecall, useImpact } from '../batches/dec18Queries'
import { productTypeName } from '../batches/productTypes'
import { QueryError } from '../batches/QueryError'
import { stageName } from '../batches/stages'
import { parseBatchNumbers } from './batchForm'

// Części i akcja serwisowa dla istniejącej partii (DEC-18, W8-07). Na API zapis czeka na backend (W8-04, W8-06);
// w trybie demo działa na danych w pamięci strony.

export function BatchServicePanel({ source }: { source: DataSource }) {
  const { state } = useSession()
  const [batchNumber, setBatchNumber] = useState<string | null>(null)
  const batch = useBatchByNumber(source, batchNumber)

  if (source === 'api' && state.status !== 'signed-in') {
    return (
      <Card title="Części i akcja serwisowa">
        <p className="text-sm text-muted">Zaloguj się portfelem, żeby dopinać części albo wycofać partię.</p>
      </Card>
    )
  }

  return (
    <Card title="Części i akcja serwisowa">
      <div className="grid gap-5">
        <BatchNumberForm label="Partia do zmiany" submitLabel="Wybierz partię" onBatch={setBatchNumber} />
        {batch.isError && <QueryError error={batch.error} what={`partia ${batchNumber}`} />}
        {batch.data && (
          <div className="grid gap-5 border-t border-line pt-5">
            <p className="flex flex-wrap items-center gap-2">
              <span className="text-lg font-bold">
                {productTypeName(batch.data.productType)} {batch.data.batchNumber}
              </span>
              {batch.data.recalled && <Badge tone="danger">wycofana</Badge>}
              {batch.data.completed ? <Badge tone="success">ukończona</Badge> : <Badge tone="pending">w produkcji</Badge>}
              <span className="text-sm text-muted">
                części: {batch.data.componentCount ?? 0}, użyta w: {batch.data.usedInCount ?? 0}
              </span>
            </p>
            <LinkComponentsForm key={`link-${batch.data.batchId}`} source={source} batch={batch.data} />
            <RecallAction key={`recall-${batch.data.batchId}`} source={source} batch={batch.data} />
          </div>
        )}
      </div>
    </Card>
  )
}

function LinkComponentsForm({ source, batch }: { source: DataSource; batch: BatchResponse }) {
  const queryClient = useQueryClient()
  const [text, setText] = useState('')
  const [error, setError] = useState<string | null>(null)
  const id = useId()
  const mutation = useMutation({
    mutationFn: ({ ids, key }: { ids: string[]; key: string }) => submitLinkComponents(source, batch.batchId, ids, key),
    onSuccess: () => {
      setText('')
      void queryClient.invalidateQueries({ queryKey: ['batch', source] })
    },
  })

  const submit = (event: FormEvent) => {
    event.preventDefault()
    const parsed = parseBatchNumbers(text)
    const problem = parsed.error ?? (parsed.numbers.length === 0 ? 'Podaj co najmniej jeden numer partii.' : null)
    setError(problem)
    if (!problem) mutation.mutate({ ids: parsed.numbers.map(batchIdOf), key: crypto.randomUUID() })
  }

  if (batch.completed) {
    return <p className="text-sm text-muted">Partia jest zamknięta, więc nie można dopiąć do niej kolejnych części.</p>
  }

  return (
    <form onSubmit={submit} className="grid gap-2" noValidate>
      <label htmlFor={id} className="text-sm font-semibold">
        Dopnij części do otwartej partii
      </label>
      <div className="flex flex-col gap-2 sm:flex-row">
        <input
          id={id}
          value={text}
          onChange={(event) => setText(event.target.value)}
          placeholder="B-2026-0001, B-2026-0002"
          autoComplete="off"
          aria-invalid={error !== null}
          className="grow font-mono"
        />
        <Button type="submit" disabled={mutation.isPending}>
          {mutation.isPending ? 'Wysyłam…' : 'Dopnij części'}
        </Button>
      </div>
      {error && <p className="text-sm text-bad">{error}</p>}
      {mutation.isError && <QueryError error={mutation.error} what="dopięcie części" />}
      {mutation.isSuccess && (
        <Alert tone="success" title="Zgłoszono dopięcie części">
          Polecenie {mutation.data.commandId}. Części pojawią się w paszporcie po potwierdzeniu transakcji.
        </Alert>
      )}
    </form>
  )
}

function RecallAction({ source, batch }: { source: DataSource; batch: BatchResponse }) {
  const [open, setOpen] = useState(false)
  if (batch.recalled) return <Alert tone="danger" title="Ta partia jest już wycofana" />
  return (
    <div className="grid gap-2">
      <div>
        <Button variant="secondary" onClick={() => setOpen(true)}>
          Wycofaj partię (recall)
        </Button>
      </div>
      {open && <RecallDialog source={source} batch={batch} onClose={() => setOpen(false)} />}
    </div>
  )
}

function RecallDialog({ source, batch, onClose }: { source: DataSource; batch: BatchResponse; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const queryClient = useQueryClient()
  const impact = useImpact(source, batch.batchId)
  const [reason, setReason] = useState('')
  const [idempotencyKey] = useState(() => crypto.randomUUID())
  const titleId = useId()
  const mutation = useMutation({
    mutationFn: () => submitRecall(source, batch.batchId, reason.trim(), idempotencyKey),
    onSuccess: () => void queryClient.invalidateQueries({ queryKey: ['batch', source] }),
  })

  useEffect(() => {
    const element = dialog.current
    // jsdom nie ma showModal; wtedy wystarczy atrybut open
    if (element && typeof element.showModal === 'function') element.showModal()
    else element?.setAttribute('open', '')
  }, [])

  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (reason.trim()) mutation.mutate()
  }
  const close = () => {
    dialog.current?.close?.()
    onClose()
  }
  const impacted = impact.data?.impactedBatches ?? []

  return (
    <dialog ref={dialog} aria-labelledby={titleId} onClose={onClose} className="m-auto w-[min(40rem,calc(100%-2rem))] bg-panel p-6 backdrop:bg-ink/60">
      <form onSubmit={submit} className="grid gap-4">
        <h2 id={titleId} className="text-2xl">
          Wycofać partię {batch.batchNumber}?
        </h2>
        <p className="text-sm">Akcja serwisowa jest zapisywana w łańcuchu i nie da się jej cofnąć. Paszporty partii z tą częścią pokażą ostrzeżenie.</p>
        <section className="grid gap-2">
          <h3 className="text-lg">Których partii to dotyczy</h3>
          {impact.isPending ? (
            <p className="text-sm text-muted" role="status">
              Sprawdzam drzewo części…
            </p>
          ) : impact.isError ? (
            <QueryError error={impact.error} what="zasięg akcji serwisowej" />
          ) : impacted.length === 0 ? (
            <p className="text-sm text-muted">Tej partii nie użyto w innych partiach. Akcja dotyczy tylko jej.</p>
          ) : (
            <ul className="grid gap-1 text-sm">
              {impacted.map((item) => (
                <li key={item.batchId}>
                  <span className="font-semibold">
                    {productTypeName(item.productType)} {item.batchNumber}
                  </span>
                  , poziom {item.depth}
                  {item.lastStageId !== null ? `, ostatni etap: ${stageName(item.lastStageId).toLowerCase()}` : ''}
                  {item.recalled ? ', już wycofana' : ''}
                </li>
              ))}
            </ul>
          )}
        </section>
        <label className="grid gap-1.5 text-sm font-semibold">
          Powód (zapisany w IPFS, hash w łańcuchu)
          <textarea
            value={reason}
            onChange={(event) => setReason(event.target.value)}
            rows={3}
            required
            className="border-2 border-ink/55 bg-panel p-3 font-normal"
          />
        </label>
        {mutation.isError && <QueryError error={mutation.error} what="wycofanie partii" />}
        {mutation.isSuccess ? (
          <>
            <Alert tone="success" title="Zgłoszono wycofanie partii">
              Polecenie {mutation.data.commandId}. Ostrzeżenie pojawi się w paszportach po potwierdzeniu transakcji.
            </Alert>
            <div>
              <Button type="button" onClick={close}>
                Zamknij
              </Button>
            </div>
          </>
        ) : (
          <div className="flex flex-wrap gap-2">
            <Button type="submit" disabled={!reason.trim() || mutation.isPending}>
              {mutation.isPending ? 'Wysyłam…' : 'Wycofaj partię'}
            </Button>
            <Button type="button" variant="secondary" onClick={close}>
              Anuluj
            </Button>
          </div>
        )}
      </form>
    </dialog>
  )
}
