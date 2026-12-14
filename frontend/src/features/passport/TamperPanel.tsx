import { LABEL } from '../../components/ui/label'
import type { IntegrityResult } from '../../lib/integrity/reportIntegrity'

// Alarm Live Tamper: raport w IPFS nie jest tym, którego hash zapisano w łańcuchu.
// Pokazujemy oba hashe jeden pod drugim i zaznaczamy znaki, którymi się różnią.

function HashLine({ label, value, other }: { label: string; value: string; other: string }) {
  return (
    <div className="min-w-0">
      <p className={LABEL}>{label}</p>
      <code className="mt-0.5 block font-mono text-[13px] break-all">
        {Array.from(value, (char, index) =>
          char === other[index] ? (
            <span key={index}>{char}</span>
          ) : (
            <mark key={index} className="bg-bad/15 font-bold text-bad">
              {char}
            </mark>
          ),
        )}
      </code>
    </div>
  )
}

/** `description` zmienia opis, np. dla paszportu UE zamiast raportu stacji. */
export function TamperPanel({ result, description }: { result: Pick<IntegrityResult, 'checks'>; description?: string }) {
  const hash = result.checks.find((check) => check.id === 'hash' && check.verdict === 'mismatch')
  const otherProblems = result.checks.filter((check) => check.verdict === 'mismatch' && check.id !== 'hash')

  return (
    <div role="alert" className="grid gap-3 border-l-4 border-bad bg-bad/5 p-4">
      <div>
        <p className="font-mono text-lg font-bold tracking-wide text-bad">{hash ? 'HASH MISMATCH' : 'RAPORT NIE PASUJE DO ZDARZENIA'}</p>
        <p className="text-sm">
          {hash
            ? (description ??
              'Plik w IPFS różni się od raportu, którego hash stacja podpisała i zapisała w łańcuchu. Ktoś zmienił raport po zapisie.')
            : 'Hash się zgadza, ale raport opisuje coś innego niż zdarzenie w łańcuchu.'}
        </p>
      </div>
      {hash?.expected && hash.actual && (
        <div className="grid gap-2">
          <HashLine label="Hash w łańcuchu (podpisany)" value={hash.expected} other={hash.actual} />
          <HashLine label="Hash policzony z pliku z IPFS" value={hash.actual} other={hash.expected} />
        </div>
      )}
      {otherProblems.length > 0 && (
        <ul className="list-disc pl-5 text-sm">
          {otherProblems.map((check) => (
            <li key={check.id}>
              {check.label}: {check.detail ?? 'niezgodne'}
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
