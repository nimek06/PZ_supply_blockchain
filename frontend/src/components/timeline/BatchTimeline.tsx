import type { ReactNode } from 'react'
import type { HistoryEntry } from '../../lib/api/types'
import { entryKey, stageAttempts } from './attempts'
import { StageTimelineItem } from './StageTimelineItem'

interface Props {
  entries: HistoryEntry[]
  requiredConfirmations: number
  /** Dodatkowa treść pod wpisem, np. wynik weryfikacji raportu w paszporcie. */
  renderEntryExtra?: (entry: HistoryEntry) => ReactNode
}

// Kolejność jak z backendu, czyli po pozycji zdarzenia w łańcuchu. Nie sortujemy po czasie przeglądarki.
export function BatchTimeline({ entries, requiredConfirmations, renderEntryExtra }: Props) {
  const attempts = stageAttempts(entries)
  return (
    <ol aria-label="Historia etapów" className="grid">
      {entries.map((entry) => {
        const key = entryKey(entry)
        return (
          <StageTimelineItem key={key} entry={entry} requiredConfirmations={requiredConfirmations} attempt={attempts.get(key)}>
            {renderEntryExtra?.(entry)}
          </StageTimelineItem>
        )
      })}
    </ol>
  )
}
