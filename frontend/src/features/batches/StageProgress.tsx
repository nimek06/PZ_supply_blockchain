import { LABEL } from '../../components/ui/label'
import type { BatchResponse } from '../../lib/api/types'
import { STAGES } from './stages'

type StepState = 'done' | 'next' | 'todo'

function stepState(batch: Pick<BatchResponse, 'completed' | 'nextStage'>, stageId: number): StepState {
  if (batch.completed) return 'done'
  if (batch.nextStage === null) return 'todo'
  if (stageId < batch.nextStage) return 'done'
  return stageId === batch.nextStage ? 'next' : 'todo'
}

const LABELS: Record<StepState, string> = { done: 'potwierdzony', next: 'następny', todo: 'oczekuje' }

const BARS: Record<StepState, string> = { done: 'bg-ink', next: 'bg-signal', todo: 'bg-line' }

// Trasa partii przez pięć etapów (z dostawą), z projekcji backendu. "Potwierdzony" tylko dla etapów przed nextStage.
export function StageProgress({ batch }: { batch: Pick<BatchResponse, 'completed' | 'nextStage'> }) {
  return (
    <ol className="grid grid-cols-3 gap-x-1 gap-y-4 sm:grid-cols-5" aria-label="Etapy partii">
      {STAGES.map((stage) => {
        const state = stepState(batch, stage.id)
        return (
          <li key={stage.id} aria-current={state === 'next' ? 'step' : undefined} className="min-w-0">
            <span aria-hidden className={`block h-2 ${BARS[state]}`} />
            <span className={`mt-2 block ${LABEL}`}>Etap {stage.id}</span>
            <span className={`block leading-tight font-bold ${state === 'todo' ? 'text-muted' : ''}`}>{stage.name}</span>
            <span className="block text-sm text-muted">{LABELS[state]}</span>
          </li>
        )
      })}
    </ol>
  )
}
