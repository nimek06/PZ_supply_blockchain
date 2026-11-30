import { useIsFetching, useQueryClient } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import type { BatchResponse } from '../../lib/api/types'
import { BatchSummary } from './BatchSummary'
import { batchKeys, useBatchByNumber } from './batchQueries'
import type { DataSource } from './dataSource'
import { QueryError } from './QueryError'

interface Props {
  source: DataSource
  batchNumber: string | null
  showQr?: boolean
  /** Dodatkowa treść pod podsumowaniem, np. historia. Dostaje partię z API, więc batchId jest z backendu. */
  children?: (batch: BatchResponse) => ReactNode
}

// Osobne stany: brak numeru, ładowanie, błąd, dane. Nic nie udaje pustego wyniku.
export function BatchLookup({ source, batchNumber, showQr, children }: Props) {
  const query = useBatchByNumber(source, batchNumber)
  const queryClient = useQueryClient()
  const batchId = query.data?.batchId ?? ''
  const historyFetching = useIsFetching({ queryKey: batchKeys.history(source, batchId) }) > 0

  if (batchNumber === null) {
    return (
      <Card>
        <p className="text-sm text-muted">Wpisz numer partii albo zeskanuj kod, żeby zobaczyć jej stan.</p>
      </Card>
    )
  }
  if (query.isPending) {
    return (
      <Card>
        <p className="text-sm text-muted" role="status">
          Wczytuję partię {batchNumber}…
        </p>
      </Card>
    )
  }
  if (query.isError && !query.data) return <QueryError error={query.error} what={`partia ${batchNumber}`} />

  const refresh = () => {
    void query.refetch()
    void queryClient.invalidateQueries({ queryKey: batchKeys.history(source, query.data.batchId), exact: true })
  }
  const fetching = query.isFetching || historyFetching

  return (
    <div className="grid gap-4">
      <div className="grid gap-2">
        {query.isError && <QueryError error={query.error} what={`odświeżenie partii ${batchNumber}`} />}
        <BatchSummary batch={query.data} source={source} updatedAt={query.dataUpdatedAt} showQr={showQr} />
        <div className="flex justify-end">
          <Button variant="ghost" onClick={refresh} disabled={fetching}>
            {fetching ? 'Odświeżam…' : 'Odśwież'}
          </Button>
        </div>
      </div>
      {children?.(query.data)}
    </div>
  )
}
