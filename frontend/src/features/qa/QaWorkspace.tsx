import { useState } from 'react'
import { useSession } from '../../app/session'
import { Alert } from '../../components/ui/Alert'
import type { DataSource } from '../batches/dataSource'
import type { ApprovalWallet } from './approvalWallet'
import { QaCandidateDetails } from './QaCandidateDetails'
import { QaCandidateList } from './QaCandidateList'

// Kolejka i szczegóły kontroli. Portfel przychodzi z zewnątrz (wagmi w aplikacji, podstawiony w testach).
export function QaWorkspace({ source, wallet }: { source: DataSource; wallet: ApprovalWallet }) {
  const { state } = useSession()
  const [selected, setSelected] = useState<string | null>(null)
  const signedIn = state.status === 'signed-in'
  const isQa = signedIn && state.context.roles.includes('QA_INSPECTOR_ROLE')
  // Dane demo można przeglądać bez logowania; prawdziwa kolejka wymaga roli QA (backend i tak to sprawdza).
  const enabled = source === 'demo' || isQa

  if (!enabled) {
    return (
      <Alert tone="neutral" title={signedIn ? 'Brak roli operatora QA' : 'Wymagane logowanie'}>
        {signedIn
          ? 'To konto nie ma roli operatora QA, więc nie może zatwierdzać raportów.'
          : 'Połącz portfel i zaloguj się kontem z rolą operatora QA.'}
      </Alert>
    )
  }
  return (
    <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]">
      <QaCandidateList source={source} enabled={enabled} selected={selected} onSelect={setSelected} />
      {selected ? (
        <QaCandidateDetails source={source} commandId={selected} enabled={enabled} wallet={wallet} />
      ) : (
        <div className="grid min-h-40 place-content-center border-2 border-dashed border-line p-6 text-center text-muted">Wybierz raport z listy.</div>
      )}
    </div>
  )
}
