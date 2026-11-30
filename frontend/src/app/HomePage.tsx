import { useNavigate } from 'react-router'
import { BatchNumberForm } from '../features/batches/BatchNumberForm'
import { STAGES } from '../features/batches/stages'

export function HomePage() {
  const navigate = useNavigate()
  return (
    <div className="grid gap-8">
      <div className="max-w-xl">
        <h1 className="text-4xl leading-tight font-semibold sm:text-5xl">Skąd jest ten rower?</h1>
        <p className="mt-3 text-muted">
          Wpisz numer partii z etykiety albo zeskanuj jej kod QR. Zobaczysz, przez które stacje przeszła partia
          i co zapisano o niej na blockchainie. Portfel nie jest potrzebny.
        </p>
      </div>
      <div className="max-w-xl rounded-lg border border-line bg-panel p-4 sm:p-5">
        <BatchNumberForm submitLabel="Pokaż partię" onBatch={(batchNumber) => void navigate(`/passport/${batchNumber}`)} />
      </div>
      <div className="max-w-xl">
        <h2 className="text-lg font-semibold">Trasa każdej partii</h2>
        <ol className="mt-3 grid gap-2 sm:grid-cols-4">
          {STAGES.map((stage) => (
            <li key={stage.id} className="border-t-[3px] border-ink/70 pt-2 text-sm">
              {stage.name}
            </li>
          ))}
        </ol>
        <p className="mt-3 text-sm text-muted">Każda stacja podpisuje swój raport, a kontrolę jakości zatwierdza też operator zmiany.</p>
      </div>
    </div>
  )
}
