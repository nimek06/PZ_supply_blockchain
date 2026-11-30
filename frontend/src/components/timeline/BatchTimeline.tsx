import type { HistoryEntry } from '../../lib/api/types'
import { StageTimelineItem } from './StageTimelineItem'

// Kolejność jak z backendu, czyli po pozycji zdarzenia w łańcuchu. Nie sortujemy po czasie przeglądarki.
export function BatchTimeline({ entries, requiredConfirmations }: { entries: HistoryEntry[]; requiredConfirmations: number }) {
  return (
    <ol aria-label="Historia etapów" className="grid">
      {entries.map((entry) => (
        <StageTimelineItem
          key={`${entry.txHash}:${entry.logIndex}`}
          entry={entry}
          requiredConfirmations={requiredConfirmations}
        />
      ))}
    </ol>
  )
}
