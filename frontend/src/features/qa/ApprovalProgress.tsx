import { Link } from 'react-router'
import { Alert } from '../../components/ui/Alert'
import type { QaCandidate } from '../../lib/api/types'
import { useNowSeconds } from '../../lib/time'
import { useBatchByNumber } from '../batches/batchQueries'
import type { DataSource } from '../batches/dataSource'
import { approvalDeadlineOf } from './approvalRules'
import { stagePassed } from './qaQueries'

// Po zapisaniu approval relayer wysyła completeStage z dwoma podpisami, a indexer potwierdza zdarzenie.
// Status polecenia jest tylko dla właściciela (stacji), więc operator QA śledzi publiczną projekcję partii.
export function ApprovalProgress({ source, candidate }: { source: DataSource; candidate: QaCandidate }) {
  const batch = useBatchByNumber(source, candidate.batchNumber, { until: (data) => stagePassed(data, candidate.stageId) })
  const now = useNowSeconds(5_000)
  const confirmed = batch.data ? stagePassed(batch.data, candidate.stageId) : false
  const passport = (
    <Link to={`/passport/${candidate.batchNumber}`} className="underline underline-offset-4">
      Otwórz paszport partii
    </Link>
  )

  if (confirmed) {
    return (
      <Alert tone="success" title="Potwierdzone w łańcuchu">
        Etap {candidate.stageId} partii {candidate.batchNumber} jest ukończony z dwoma podpisami. {passport}
      </Alert>
    )
  }
  if (now >= approvalDeadlineOf(candidate)) {
    return (
      <Alert tone="warning" title="Brak potwierdzenia przed terminem">
        Zatwierdzenie zapisano, ale etap nie został jeszcze potwierdzony, a termin podpisu minął. Jeśli transakcja nie weszła
        do bloku, polecenie zakończy się błędem i stacja musi zgłosić nowy raport. {passport}
      </Alert>
    )
  }
  return (
    <Alert tone="pending" title="Zatwierdzenie zapisane, czekam na blockchain">
      Relayer wysyła transakcję z podpisem stacji i Twoim. Ten widok sprawdza stan partii co kilka sekund.
      {batch.isError && <span className="block">Chwilowy błąd odczytu partii, ponawiam.</span>}
    </Alert>
  )
}
