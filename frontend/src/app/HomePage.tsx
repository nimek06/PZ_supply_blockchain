import { Link, useNavigate } from 'react-router'
import { Band } from '../components/ui/Band'
import { buttonClass } from '../components/ui/buttonStyles'
import { BatchNumberForm } from '../features/batches/BatchNumberForm'

const SHORTCUTS = [
  {
    title: 'Załóż partię',
    text: 'Numer nadaje system, a partia istnieje dopiero po potwierdzeniu w łańcuchu.',
    to: '/operator',
    action: 'Panel operatora',
  },
  {
    title: 'Zatwierdź kontrolę',
    text: 'Raport z kontroli jakości zamyka etap dopiero z Twoim drugim podpisem.',
    to: '/qa',
    action: 'Kontrola QA',
  },
  {
    title: 'Zobacz przykład',
    text: 'Partia z danymi demo, także z raportem zmienionym po zapisie.',
    to: '/passport/B-2026-0011?demo=1',
    action: 'Otwórz paszport',
  },
]

export function HomePage() {
  const navigate = useNavigate()
  return (
    <>
      <Band tone="dark" className="sm:!py-16">
        <div className="max-w-2xl">
          <span className="inline-block bg-signal px-2 py-1 text-sm font-bold text-ink">Paszport partii</span>
          <h1 className="mt-3 text-4xl font-extrabold sm:text-6xl">Sprawdź, skąd jest rower</h1>
          <p className="mt-3 mb-8 text-lg text-panel/75">Numer partii jest na etykiecie, obok kodu QR. Portfel nie jest potrzebny.</p>
          <BatchNumberForm tone="dark" submitLabel="Pokaż partię" onBatch={(batchNumber) => void navigate(`/passport/${batchNumber}`)} />
        </div>
      </Band>
      <Band tone="white">
        <div className="grid gap-10 sm:grid-cols-3">
          {SHORTCUTS.map((item) => (
            <div key={item.title} className="flex flex-col items-start gap-2">
              <h2 className="text-xl">{item.title}</h2>
              <p className="grow text-muted">{item.text}</p>
              <Link to={item.to} className={`${buttonClass('secondary')} mt-2`}>
                {item.action}
              </Link>
            </div>
          ))}
        </div>
      </Band>
    </>
  )
}
