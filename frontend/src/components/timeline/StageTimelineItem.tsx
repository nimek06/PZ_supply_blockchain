import type { ReactNode } from 'react'
import { stageName } from '../../features/batches/stages'
import type { HistoryEntry } from '../../lib/api/types'
import { shortAddress } from '../../lib/format'
import { formatUnix } from '../../lib/time'
import { Badge } from '../ui/Badge'
import { Field, Fields } from '../ui/Field'
import { LABEL } from '../ui/label'
import { Mono } from '../ui/Mono'
import type { Attempt } from './attempts'

interface Props {
  entry: HistoryEntry
  requiredConfirmations: number
  attempt?: Attempt
  children?: ReactNode
}

function BlockTime({ seconds }: { seconds: number }) {
  return (
    <span>
      <time dateTime={new Date(seconds * 1000).toISOString()}>{formatUnix(seconds)}</time>, czas bloku
    </span>
  )
}

// Jeden wpis historii jak w śledzeniu przesyłki: czas po lewej, znacznik na linii, zdarzenie po prawej.
export function StageTimelineItem({ entry, requiredConfirmations, attempt, children }: Props) {
  const rejected = entry.outcome === 'REJECTED'
  const inTransit = entry.outcome === 'IN_TRANSIT'
  const marker = rejected ? 'bg-bad' : inTransit ? 'bg-wait' : entry.confirmed ? 'bg-ink' : 'border-2 border-ink bg-panel'
  return (
    <li className="group grid grid-cols-[1rem_minmax(0,1fr)] gap-x-4 sm:grid-cols-[8.5rem_1rem_minmax(0,1fr)]">
      {/* Na telefonie czas jest nad wpisem, na szerszym ekranie w lewej kolumnie. */}
      <div className="col-start-2 row-start-1 text-sm text-muted sm:col-start-1 sm:pt-0.5">
        {entry.blockTimestamp != null ? <BlockTime seconds={entry.blockTimestamp} /> : <span className="max-sm:hidden">blok {entry.blockNumber}</span>}
      </div>
      <div aria-hidden className="relative col-start-1 row-span-2 row-start-1 flex justify-center sm:col-start-2 sm:row-span-1">
        <span className={`relative z-10 mt-1 size-3.5 ${marker}`} />
        <span className="absolute top-1 bottom-0 w-0.5 bg-line group-last:hidden" />
      </div>
      <div className="col-start-2 grid gap-2 pb-8 group-last:pb-0 sm:col-start-3 sm:row-start-1">
        <div>
          <div className="flex flex-wrap items-end gap-x-3 gap-y-1">
            <h3 className="text-xl">
              <span className={`block ${LABEL}`}>
                Etap {entry.stageId}
                <span className="sr-only">: </span>
              </span>
              {stageName(entry.stageId)}
            </h3>
            {rejected ? (
              <Badge tone="danger">odrzucony</Badge>
            ) : inTransit ? (
              <Badge tone="pending">w drodze</Badge>
            ) : (
              <Badge tone="success">ukończony</Badge>
            )}
            {!entry.confirmed && <Badge tone="pending">czeka na potwierdzenie</Badge>}
            {attempt && attempt.total > 1 && (
              <span className="text-sm text-muted">
                próba {attempt.attempt} z {attempt.total}
              </span>
            )}
          </div>
        </div>
        <p className="flex flex-wrap gap-x-4 text-sm text-muted">
          {/* Bez czasu bloku numer bloku jest już w lewej kolumnie (poza telefonem). */}
          <span className={entry.blockTimestamp == null ? 'sm:hidden' : ''}>blok {entry.blockNumber}</span>
          <span>
            potwierdzenia{' '}
            <span>
              {entry.confirmations} z {requiredConfirmations}
            </span>
          </span>
          <span title={entry.station}>stacja {shortAddress(entry.station)}</span>
          {entry.qaOperator && <span title={entry.qaOperator}>QA {shortAddress(entry.qaOperator)}</span>}
        </p>
        {rejected && <p>Stacja zgłosiła wynik negatywny, partia nie przeszła dalej.</p>}
        {inTransit && <p>Przystanek w transporcie. Partia jest w drodze, etap nie jest jeszcze zamknięty.</p>}
        <div className="grid gap-2">
          {children}
          <details className="fold border-b">
            <summary>Dane zdarzenia</summary>
            <div className="pb-4">
              <Fields>
                <Field label="Stacja" wide>
                  <Mono>{entry.station}</Mono>
                </Field>
                {entry.qaOperator && (
                  <Field label="Operator QA" wide>
                    <Mono>{entry.qaOperator}</Mono>
                  </Field>
                )}
                <Field label="CID raportu" wide>
                  <Mono>{entry.cid}</Mono>
                </Field>
                <Field label="Hash raportu" wide>
                  <Mono>{entry.reportHash}</Mono>
                </Field>
                <Field label="Transakcja" wide>
                  <Mono>{entry.txHash}</Mono>
                </Field>
                <Field label="Pozycja">
                  blok {entry.blockNumber}
                  {entry.txIndex !== undefined ? `, transakcja ${entry.txIndex}` : ''}, log {entry.logIndex}
                </Field>
              </Fields>
            </div>
          </details>
        </div>
      </div>
    </li>
  )
}
