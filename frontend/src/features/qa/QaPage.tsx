import { Card } from '../../components/ui/Card'
import { useSession } from '../../app/session'

// Zatwierdzenie kontroli jakości: drugi podpis (StageApproval) operatora zmiany obok podpisu stacji.
export function QaPage() {
  const { state } = useSession()
  const signedIn = state.status === 'signed-in'
  const isQa = signedIn && state.context.roles.includes('QA_INSPECTOR_ROLE')

  return (
    <div className="grid gap-6">
      <div className="max-w-xl">
        <h1 className="text-3xl font-semibold">Kontrola QA</h1>
        <p className="mt-1 text-muted">
          Raport z kontroli jakości zamyka etap dopiero wtedy, gdy obok podpisu stacji zatwierdzi go operator zmiany.
          Podpis składasz w portfelu, bez opłaty za transakcję.
        </p>
      </div>
      <Card>
        <p className="text-[15px]">
          {!signedIn
            ? 'Połącz portfel i zaloguj się kontem z rolą operatora QA.'
            : isQa
              ? 'Zalogowano jako operator QA.'
              : 'To konto nie ma roli operatora QA, więc nie może zatwierdzać raportów.'}
        </p>
      </Card>
    </div>
  )
}
