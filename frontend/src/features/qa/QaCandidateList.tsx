import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import type { QaCandidate } from '../../lib/api/types'
import { shortAddress } from '../../lib/format'
import { formatRelative, useNowSeconds } from '../../lib/time'
import type { DataSource } from '../batches/dataSource'
import { DemoBadge } from '../batches/DemoNotice'
import { QueryError } from '../batches/QueryError'
import { stageName } from '../batches/stages'
import { approvalDeadlineOf } from './approvalRules'
import { useQaCandidates } from './qaQueries'

interface Props {
  source: DataSource
  enabled: boolean
  selected: string | null
  onSelect: (commandId: string) => void
}

function CandidateRow({ candidate, now, selected, onSelect }: { candidate: QaCandidate; now: number; selected: boolean; onSelect: () => void }) {
  const deadline = approvalDeadlineOf(candidate)
  const expired = now >= deadline
  return (
    <li>
      <button
        type="button"
        onClick={onSelect}
        aria-current={selected ? 'true' : undefined}
        className={`grid w-full gap-1 border-l-4 px-4 py-3 text-left transition-colors ${
          selected ? 'border-signal bg-night text-panel' : 'border-transparent hover:bg-floor'
        }`}
      >
        <span className="flex flex-wrap items-center gap-2">
          <span className="text-[17px] font-bold">{candidate.batchNumber}</span>
          <span className={`text-sm ${selected ? 'text-panel/70' : 'text-muted'}`}>
            etap {candidate.stageId}: {stageName(candidate.stageId).toLowerCase()}
          </span>
          {candidate.approvalState === 'APPROVED_BY_YOU' && <Badge tone="success">zatwierdzone przez Ciebie</Badge>}
          {candidate.approvalState === 'APPROVED_BY_OTHER' && <Badge tone="neutral">zatwierdził inny operator</Badge>}
          {expired && <Badge tone="danger">po terminie</Badge>}
        </span>
        <span className={`text-sm ${selected ? 'text-panel/70' : 'text-muted'}`}>
          stacja {shortAddress(candidate.station)}, termin {formatRelative(deadline, now)}
        </span>
      </button>
    </li>
  )
}

// Kolejka WAITING_FOR_QA z chronionego API, nie z historii (tam raport trafia dopiero po zatwierdzeniu).
export function QaCandidateList({ source, enabled, selected, onSelect }: Props) {
  const query = useQaCandidates(source, enabled)
  const now = useNowSeconds(5_000)
  const title = 'Raporty do zatwierdzenia'
  const actions = <DemoBadge source={source} />

  if (query.isPending) {
    return (
      <Card title={title} actions={actions}>
        <p className="text-sm text-muted" role="status">
          Wczytuję kolejkę…
        </p>
      </Card>
    )
  }
  if (!query.data) return <QueryError error={query.error} what="kolejka QA" />

  const items = query.data.pages.flatMap((page) => page.items)
  return (
    <Card title={title} actions={actions}>
      <div className="grid gap-3">
        {query.isError && (
          <div className="grid gap-1">
            <QueryError error={query.error} what="odświeżenie kolejki" />
            <p className="text-xs text-muted">Lista poniżej jest z {new Date(query.dataUpdatedAt).toLocaleTimeString('pl-PL')} i może być nieaktualna.</p>
          </div>
        )}
        {items.length === 0 ? (
          <p className="text-sm text-muted">Nic nie czeka na zatwierdzenie. Lista odświeża się sama.</p>
        ) : (
          <ul className="-mx-5 divide-y divide-line border-y border-line sm:-mx-7" aria-label="Kandydaci do kontroli QA">
            {items.map((candidate) => (
              <CandidateRow
                key={candidate.commandId}
                candidate={candidate}
                now={now}
                selected={candidate.commandId === selected}
                onSelect={() => onSelect(candidate.commandId)}
              />
            ))}
          </ul>
        )}
        {query.hasNextPage && (
          <div>
            <Button variant="secondary" onClick={() => void query.fetchNextPage()} disabled={query.isFetchingNextPage}>
              {query.isFetchingNextPage ? 'Wczytuję…' : 'Wczytaj więcej'}
            </Button>
          </div>
        )}
      </div>
    </Card>
  )
}
