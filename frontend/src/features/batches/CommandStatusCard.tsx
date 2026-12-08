import { Badge } from '../../components/ui/Badge'
import { Card } from '../../components/ui/Card'
import { Field, Fields } from '../../components/ui/Field'
import { Mono } from '../../components/ui/Mono'
import type { CommandStatus } from '../../lib/api/types'
import { describeFailureCode } from '../../lib/api/problems'
import { describeCommand } from './commandPresentation'
import { CommandTiming } from './CommandTiming'
import type { DataSource } from './dataSource'
import { DemoBadge } from './DemoNotice'
import { stageName } from './stages'

export function CommandStatusCard({ command, source }: { command: CommandStatus; source: DataSource }) {
  const view = describeCommand(command)
  const failure = command.failureCode ? describeFailureCode(command.failureCode) : null
  const what = command.type === 'CREATE_BATCH' ? 'Utworzenie partii' : `Etap ${command.stageId ?? '?'}: ${stageName(command.stageId ?? -1)}`
  return (
    <Card
      title={what}
      actions={
        <div className="flex gap-2">
          <DemoBadge source={source} />
          <Badge tone={view.tone}>{view.label}</Badge>
        </div>
      }
    >
      <p className="text-lg font-bold">{view.description}</p>
      {failure && (
        <p className="mt-1 text-sm">
          <span className="font-bold">{failure.title}.</span> {failure.hint}
        </p>
      )}
      {!view.terminal && <p className="mt-1 text-sm text-muted">Status odświeża się automatycznie.</p>}
      <div className="mt-5 border-t border-line pt-5">
        <Fields>
          {command.batchNumber && <Field label="Partia">{command.batchNumber}</Field>}
          {command.cid && (
            <Field label="CID raportu" wide>
              <Mono>{command.cid}</Mono>
            </Field>
          )}
          {command.txHash && (
            <Field label="Transakcja" wide>
              <Mono>{command.txHash}</Mono>
            </Field>
          )}
          <CommandTiming command={command} />
          {command.failureCode && (
            <Field label="Kod błędu">
              <Mono>{command.failureCode}</Mono>
            </Field>
          )}
          <Field label="ID polecenia" wide>
            <Mono>{command.commandId}</Mono>
          </Field>
        </Fields>
      </div>
    </Card>
  )
}
