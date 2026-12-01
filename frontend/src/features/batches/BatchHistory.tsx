import { useQueryClient } from '@tanstack/react-query'
import { BatchTimeline } from '../../components/timeline/BatchTimeline'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { batchKeys, isCursorStale, useBatchHistory } from './batchQueries'
import type { DataSource } from './dataSource'
import { DemoBadge } from './DemoNotice'
import { QueryError } from './QueryError'

// Historia z API (zdarzenia z łańcucha), nie wyliczana z nextStage.
// Pusta lista to "brak etapów", błąd zawsze jest widoczny jako błąd.
export function BatchHistory({ source, batchId }: { source: DataSource; batchId: string }) {
  const query = useBatchHistory(source, batchId)
  const queryClient = useQueryClient()
  const restart = () => void queryClient.resetQueries({ queryKey: batchKeys.history(source, batchId), exact: true })

  const title = 'Historia etapów'
  const actions = <DemoBadge source={source} />

  if (query.isPending) {
    return (
      <Card title={title} actions={actions}>
        <p className="text-sm text-muted" role="status">
          Wczytuję historię…
        </p>
      </Card>
    )
  }
  if (!query.data) {
    return isCursorStale(query.error) ? <StaleCursor onRestart={restart} /> : <QueryError error={query.error} what="historia partii" />
  }

  const pages = query.data.pages
  const entries = pages.flatMap((page) => page.items)
  const projection = pages[pages.length - 1]!.projection
  const stale = pages.some((page) => page.projection.stale === true)
  // Dane są, ale odświeżenie albo kolejna strona się nie udały.
  const laterError = query.isError ? query.error : null

  return (
    <Card title={title} actions={actions}>
      <div className="grid gap-4">
        {stale && (
          <Alert tone="warning" title="Historia może być nieaktualna">
            Serwer nie odczytał jeszcze najnowszych bloków. Ostatni odczytany blok: {projection.lastIndexedBlock}.
          </Alert>
        )}
        {entries.length === 0 ? (
          <p className="text-sm text-muted">Brak potwierdzonych etapów. Partia czeka na pierwszy raport stacji.</p>
        ) : (
          <BatchTimeline entries={entries} requiredConfirmations={projection.requiredConfirmations} />
        )}
        {laterError && (isCursorStale(laterError) ? <StaleCursor onRestart={restart} /> : <QueryError error={laterError} what="historia partii" />)}
        {query.hasNextPage && !isCursorStale(laterError) && (
          <div>
            <Button variant="secondary" onClick={() => void query.fetchNextPage()} disabled={query.isFetchingNextPage}>
              {query.isFetchingNextPage ? 'Wczytuję…' : 'Wczytaj kolejne etapy'}
            </Button>
          </div>
        )}
        <p className="text-sm text-muted">
          Hash raportu pochodzi z blockchaina. Ta strona nie porównuje go z plikiem raportu w IPFS.
        </p>
      </div>
    </Card>
  )
}

function StaleCursor({ onRestart }: { onRestart: () => void }) {
  return (
    <Alert tone="warning" title="Historia zmieniła się w trakcie przeglądania">
      Łańcuch mógł się zreorganizować, więc dalsze strony nie pasują do wczytanych.
      <div className="mt-2">
        <Button variant="secondary" onClick={onRestart}>
          Wczytaj historię od początku
        </Button>
      </div>
    </Alert>
  )
}
