import { Field } from '../../components/ui/Field'
import type { CommandStatus } from '../../lib/api/types'
import { formatRelative, formatUnix, useNowSeconds } from '../../lib/time'

function When({ seconds, now }: { seconds: number; now: number }) {
  return (
    <>
      {formatUnix(seconds)} <span className="text-muted">({formatRelative(seconds, now)})</span>
    </>
  )
}

// Terminy polecenia: podpis stacji, zaplanowane ponowienie tej samej treści i dopuszczenie nowego raportu.
export function CommandTiming({ command }: { command: Pick<CommandStatus, 'status' | 'deadline' | 'retryAt' | 'retryAllowedAfter'> }) {
  const now = useNowSeconds(5_000)
  const { deadline, retryAt, retryAllowedAfter } = command
  return (
    <>
      {deadline != null && command.status !== 'CONFIRMED' && (
        <Field label="Termin podpisu">
          <When seconds={deadline} now={now} />
        </Field>
      )}
      {retryAt != null && command.status !== 'FAILED' && command.status !== 'CONFIRMED' && (
        <Field label="Ponowienie">
          tej samej treści <When seconds={retryAt} now={now} />
        </Field>
      )}
      {retryAllowedAfter != null && command.status === 'FAILED' && (
        <Field label="Nowy raport">
          {retryAllowedAfter <= now ? (
            'można już zgłosić ten etap ponownie, nowym raportem i podpisem'
          ) : (
            <>
              dozwolony po <When seconds={retryAllowedAfter} now={now} />
            </>
          )}
        </Field>
      )}
    </>
  )
}
