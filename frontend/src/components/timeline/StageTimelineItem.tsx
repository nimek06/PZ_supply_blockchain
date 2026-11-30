import { stageName } from '../../features/batches/stages'
import type { HistoryEntry } from '../../lib/api/types'
import { Badge } from '../ui/Badge'
import { Field, Fields } from '../ui/Field'
import { Mono } from '../ui/Mono'

interface Props {
  entry: HistoryEntry
  requiredConfirmations: number
}

// Jeden wpis historii: zdarzenie etapu z łańcucha. Hash raportu pokazujemy, ale go tu nie sprawdzamy.
export function StageTimelineItem({ entry, requiredConfirmations }: Props) {
  const rejected = entry.outcome === 'REJECTED'
  return (
    <li className="group relative pb-7 pl-7 last:pb-0">
      <span aria-hidden className="absolute top-4 bottom-0 left-[7px] w-0.5 bg-line group-last:hidden" />
      <span
        aria-hidden
        className={`absolute top-1.5 left-0 size-4 rounded-full border-[3px] ${
          rejected ? 'border-bad bg-panel' : entry.confirmed ? 'border-ink bg-ink' : 'border-ink bg-panel'
        }`}
      />
      <div className="flex flex-wrap items-center gap-2">
        <h3 className="text-lg font-semibold">
          Etap {entry.stageId}: {stageName(entry.stageId)}
        </h3>
        {rejected ? <Badge tone="danger">odrzucony</Badge> : <Badge tone="success">ukończony</Badge>}
        {!entry.confirmed && <Badge tone="pending">czeka na potwierdzenie</Badge>}
      </div>
      {rejected && <p className="mt-1 text-[15px]">Stacja zgłosiła wynik negatywny, partia nie przeszła dalej.</p>}
      <div className="mt-3">
        <Fields>
          <Field label="Stacja">
            <Mono>{entry.station}</Mono>
          </Field>
          {entry.qaOperator && (
            <Field label="Operator QA">
              <Mono>{entry.qaOperator}</Mono>
            </Field>
          )}
          <Field label="CID raportu">
            <Mono>{entry.cid}</Mono>
          </Field>
          <Field label="Hash raportu">
            <Mono>{entry.reportHash}</Mono>
          </Field>
          <Field label="Transakcja">
            <Mono>{entry.txHash}</Mono>
          </Field>
          <Field label="Blok">
            {entry.blockNumber}
            <span className="text-muted">
              {entry.txIndex !== undefined ? `, transakcja ${entry.txIndex}` : ''}, log {entry.logIndex}
            </span>
          </Field>
          <Field label="Potwierdzenia">
            {entry.confirmations} z {requiredConfirmations}
          </Field>
        </Fields>
      </div>
    </li>
  )
}
