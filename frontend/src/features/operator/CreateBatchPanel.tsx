import { useMutation } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { buttonClass } from '../../components/ui/buttonStyles'
import { Card } from '../../components/ui/Card'
import { useSession } from '../../app/session'
import { createBatch } from '../../lib/api/batchesApi'
import { toApiError } from '../../lib/api/client'
import type { CommandAccepted, CreateBatchRequest } from '../../lib/api/types'
import { BatchLookup } from '../batches/BatchLookup'
import { useCommandStatus } from '../batches/batchQueries'
import { CommandStatusCard } from '../batches/CommandStatusCard'
import type { DataSource } from '../batches/dataSource'
import { QueryError } from '../batches/QueryError'
import { NewBatchForm } from './NewBatchForm'
import { clearIntent, loadIntent, newIntent, saveIntent, type CreateBatchIntent } from './createBatchIntent'

export function CreateBatchPanel({ source }: { source: DataSource }) {
  const { state } = useSession()

  if (source === 'demo') {
    return (
      <Card title="Nowa partia">
        <p className="text-sm text-muted">Tworzenie partii działa tylko na prawdziwym API. Wyłącz dane demo.</p>
      </Card>
    )
  }
  if (state.status !== 'signed-in') {
    return (
      <Card title="Nowa partia">
        <p className="text-sm text-muted">Zaloguj się portfelem, żeby utworzyć partię.</p>
      </Card>
    )
  }
  if (!state.context.roles.includes('OPERATOR_ROLE')) {
    return (
      <Card title="Nowa partia">
        <p className="text-sm text-muted">To konto nie ma roli operatora, więc nie może tworzyć partii.</p>
      </Card>
    )
  }
  // key: po zmianie konta panel startuje od zera z zamiarem tego konta
  return <CreateBatchFlow key={state.context.address} address={state.context.address} />
}

function CreateBatchFlow({ address }: { address: string }) {
  const [intent, setIntent] = useState<CreateBatchIntent | null>(() => loadIntent(address))

  const update = (next: CreateBatchIntent | null) => {
    if (next) saveIntent(address, next)
    else clearIntent(address)
    setIntent(next)
  }

  const mutation = useMutation({
    mutationFn: (current: CreateBatchIntent) => createBatch(current.idempotencyKey, current.request ?? {}),
    onSuccess: (accepted: CommandAccepted, current) =>
      update({ ...current, commandId: accepted.commandId, batchNumber: accepted.batchNumber }),
  })

  const start = (request: CreateBatchRequest) => {
    const created = newIntent(Date.now(), request)
    update(created)
    mutation.mutate(created)
  }

  const reset = () => {
    mutation.reset()
    update(null)
  }

  if (!intent) {
    return (
      <Card title="Nowa partia">
        <p className="mb-3 text-sm text-muted">Numer nadaje system. Partia istnieje dopiero po potwierdzeniu transakcji na blockchainie.</p>
        <NewBatchForm onSubmit={start} />
      </Card>
    )
  }

  if (!intent.commandId) {
    const error = mutation.error ? toApiError(mutation.error) : null
    const transient = error !== null && (error.isNetworkError || (error.status ?? 0) >= 500)
    return (
      <Card title="Nowa partia">
        {mutation.isPending && (
          <p className="text-sm text-muted" role="status">
            Wysyłam polecenie utworzenia partii…
          </p>
        )}
        {!mutation.isPending && !error && (
          <Alert tone="warning" title="Poprzednie zgłoszenie nie ma jeszcze odpowiedzi">
            Wyślij je ponownie. Ten sam klucz sprawi, że backend nie utworzy drugiej partii.
          </Alert>
        )}
        {error && <QueryError error={error} what="utworzenie partii" />}
        {!mutation.isPending && (
          <div className="mt-3 flex flex-wrap gap-2">
            {(transient || !error) && <Button onClick={() => mutation.mutate(intent)}>Ponów to samo zgłoszenie</Button>}
            <Button variant="secondary" onClick={reset}>
              {transient || !error ? 'Porzuć' : 'Zacznij od nowa'}
            </Button>
          </div>
        )}
      </Card>
    )
  }

  return <CreatedBatch intent={intent} onNew={reset} />
}

// Po tylu sekundach bez wyniku podpowiadamy, gdzie szukać problemu. Polling trwa dalej.
export const SLOW_COMMAND_MS = 60_000

function CreatedBatch({ intent, onNew }: { intent: CreateBatchIntent; onNew: () => void }) {
  const command = useCommandStatus('api', intent.commandId ?? null)
  const status = command.data?.status
  const batchNumber = command.data?.batchNumber ?? intent.batchNumber ?? null
  const waiting = command.data !== undefined && status !== 'CONFIRMED' && status !== 'FAILED'
  const slow = waiting && command.dataUpdatedAt - intent.createdAt > SLOW_COMMAND_MS

  return (
    <div className="grid gap-4">
      {command.isPending && (
        <Card title="Nowa partia">
          <p className="text-sm text-muted" role="status">
            Wczytuję status polecenia…
          </p>
        </Card>
      )}
      {command.isError && <QueryError error={command.error} what="polecenie utworzenia partii" />}
      {command.data && <CommandStatusCard command={command.data} source="api" />}
      {slow && (
        <Alert tone="warning" title="Polecenie czeka dłużej niż minutę">
          Sprawdź, czy backend ma włączony worker i indexer oraz czy Anvil działa. Status dalej odświeża się sam.
        </Alert>
      )}
      {status === 'FAILED' && (
        <Alert tone="danger" title="Partia nie powstała">
          Ponowienie tego samego polecenia da ten sam wynik. Kolejna próba to nowe polecenie i nowy numer partii.
        </Alert>
      )}
      {status === 'CONFIRMED' && batchNumber && (
        <>
          <div className="flex flex-wrap items-center gap-3">
            <Link
              to={`/passport/${batchNumber}`}
              className={buttonClass('primary')}
            >
              Otwórz publiczny paszport {batchNumber}
            </Link>
            <span className="text-sm text-muted">Paszport działa bez portfela, ten sam adres jest w kodzie QR.</span>
          </div>
          <BatchLookup source="api" batchNumber={batchNumber} />
        </>
      )}
      {(status === 'CONFIRMED' || status === 'FAILED' || command.isError) && (
        <div>
          <Button variant="secondary" onClick={onNew}>
            {status === 'FAILED' ? 'Utwórz nową partię' : 'Utwórz kolejną partię'}
          </Button>
        </div>
      )}
    </div>
  )
}
