import { Alert } from '../../components/ui/Alert'
import { Badge } from '../../components/ui/Badge'
import { Card } from '../../components/ui/Card'
import { Field, Fields } from '../../components/ui/Field'
import { Mono } from '../../components/ui/Mono'
import { toApiError } from '../../lib/api/client'
import type { QaCandidate } from '../../lib/api/types'
import { formatRelative, formatUnix, useNowSeconds } from '../../lib/time'
import type { DataSource } from '../batches/dataSource'
import { DemoBadge } from '../batches/DemoNotice'
import { QueryError } from '../batches/QueryError'
import { ReportView } from '../batches/ReportView'
import { stageName } from '../batches/stages'
import { ApprovalPanel } from './ApprovalPanel'
import { approvalDeadlineOf, localHashOf } from './approvalRules'
import type { ApprovalWallet } from './approvalWallet'
import { useQaCandidate } from './qaQueries'

interface Props {
  source: DataSource
  commandId: string
  enabled: boolean
  wallet: ApprovalWallet
}

function Details({ source, candidate, wallet }: { source: DataSource; candidate: QaCandidate; wallet: ApprovalWallet }) {
  const now = useNowSeconds(5_000)
  const localHash = localHashOf(candidate)
  const hashOk = localHash !== null && localHash.toLowerCase() === candidate.reportHash.toLowerCase()
  const deadline = approvalDeadlineOf(candidate)

  return (
    <Card
      title={`${candidate.batchNumber}, etap ${candidate.stageId}: ${stageName(candidate.stageId)}`}
      actions={<DemoBadge source={source} />}
    >
      <div className="grid gap-5">
        <Fields>
          <Field label="Stacja" wide>
            <Mono>{candidate.station}</Mono>
          </Field>
          <Field label="CID raportu" wide>
            <Mono>{candidate.cid}</Mono>
          </Field>
          <Field label="Hash raportu" wide>
            <Mono>{candidate.reportHash}</Mono>
          </Field>
          <Field label="Sprawdzenie hasha">
            {hashOk ? (
              <Badge tone="success">raport zgodny z hashem</Badge>
            ) : (
              <Badge tone="danger">raport niezgodny z hashem</Badge>
            )}
          </Field>
          <Field label="Termin">
            {formatUnix(deadline)} <span className="text-muted">({formatRelative(deadline, now)})</span>
          </Field>
        </Fields>
        <div>
          <h3 className="mb-3 text-lg">Raport stacji</h3>
          <ReportView report={candidate.report as Record<string, unknown>} />
        </div>
        <ApprovalPanel source={source} candidate={candidate} wallet={wallet} localReportHash={localHash} />
      </div>
    </Card>
  )
}

export function QaCandidateDetails({ source, commandId, enabled, wallet }: Props) {
  const query = useQaCandidate(source, commandId, enabled)

  if (query.isPending) {
    return (
      <p className="text-sm text-muted" role="status">
        Wczytuję raport…
      </p>
    )
  }
  if (!query.data) {
    if (toApiError(query.error).status === 404) {
      return (
        <Alert tone="neutral" title="Ten raport nie czeka już na kontrolę">
          Mógł zostać zatwierdzony, wygasnąć albo zgłoszony ponownie. Wybierz inny z listy.
        </Alert>
      )
    }
    return <QueryError error={query.error} what="raport do kontroli" />
  }
  // Klucz po commandId: stan podpisu nie przechodzi na innego kandydata.
  return <Details key={query.data.commandId} source={source} candidate={query.data} wallet={wallet} />
}
