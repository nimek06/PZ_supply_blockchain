import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { useSession } from '../../app/session'
import type { QaCandidate } from '../../lib/api/types'
import { config } from '../../lib/config'
import { formatUnix, useNowSeconds } from '../../lib/time'
import type { DataSource } from '../batches/dataSource'
import { ApprovalProgress } from './ApprovalProgress'
import { approvalBlockers, approvalDeadlineOf } from './approvalRules'
import type { ApprovalWallet } from './approvalWallet'
import { describeApprovalError, useStageApproval } from './useStageApproval'

interface Props {
  source: DataSource
  candidate: QaCandidate
  wallet: ApprovalWallet
  localReportHash: string | null
}

const SOON_SECONDS = 60

// Drugi klucz kontroli: podpis StageApproval operatora zmiany. Bez transakcji i gazu, transakcję wysyła relayer.
export function ApprovalPanel({ source, candidate, wallet, localReportHash }: Props) {
  const { state: session } = useSession()
  const now = useNowSeconds()
  const approval = useStageApproval(wallet)
  const deadline = approvalDeadlineOf(candidate)

  if (approval.phase === 'submitted') return <ApprovalProgress source={source} candidate={candidate} />

  const blockers = approvalBlockers({
    source,
    session,
    wallet,
    candidate,
    localReportHash,
    now,
    deployment: { chainId: config.chainId, contractAddress: config.contractAddress },
  })
  const busy = approval.phase === 'signing' || approval.phase === 'submitting'
  const error = approval.error ? describeApprovalError(approval.error) : null

  return (
    <div className="grid gap-3">
      <p className="text-sm">
        Podpisujesz: partia {candidate.batchNumber}, etap {candidate.stageId}, hash raportu i termin {formatUnix(deadline)}. Podpis
        dotyczy tylko tego raportu.
      </p>
      {candidate.approvalState === 'APPROVED_BY_YOU' && (
        <Alert tone="success" title="Już to zatwierdziłeś">
          Możesz wysłać zatwierdzenie jeszcze raz, backend przyjmie je bez zmian.
        </Alert>
      )}
      {blockers.length === 0 && deadline - now < SOON_SECONDS && (
        <Alert tone="warning" title="Termin mija za mniej niż minutę">
          Relayer może nie zdążyć wysłać transakcji.
        </Alert>
      )}
      {blockers.length > 0 && (
        <Alert tone="warning" title="Nie można zatwierdzić">
          <ul className="list-disc pl-4">
            {blockers.map((blocker) => (
              <li key={blocker.code}>{blocker.message}</li>
            ))}
          </ul>
        </Alert>
      )}
      {error && (
        <Alert tone={error.tone} title={error.title}>
          {error.hint}
        </Alert>
      )}
      <div className="flex flex-wrap gap-2">
        <Button onClick={() => approval.approve(candidate)} disabled={blockers.length > 0 || busy}>
          {approval.phase === 'signing'
            ? 'Podpisz w portfelu…'
            : approval.phase === 'submitting'
              ? 'Wysyłam zatwierdzenie…'
              : 'Zatwierdź podpisem w portfelu'}
        </Button>
        {error?.canResend && now < deadline && (
          <Button variant="secondary" onClick={approval.resend} disabled={busy}>
            Wyślij ten sam podpis ponownie
          </Button>
        )}
      </div>
    </div>
  )
}
