import { Field, Fields } from '../../components/ui/Field'

// Raport stacji pokazany jako dane: pomiary w tabeli i surowy JSON jako tekst. Nigdy jako HTML.

const LABELS: Record<string, string> = {
  checklistItemsTotal: 'Pozycje listy kontrolnej',
  checklistItemsPassed: 'Pozycje zaliczone',
  operationsTotal: 'Operacje',
  operationsCompleted: 'Operacje wykonane',
  cycleTimeMs: 'Czas cyklu [ms]',
  inspectedUnits: 'Sprawdzone sztuki',
  defectsFound: 'Wykryte wady',
  unitsPacked: 'Spakowane sztuki',
  labelsApplied: 'Naklejone etykiety',
}

function display(value: unknown): string {
  return typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean' ? String(value) : JSON.stringify(value)
}

export function ReportView({ report, text }: { report: Record<string, unknown> | null; text?: string | null }) {
  const measurements = report?.measurements
  const raw = text ?? (report ? JSON.stringify(report, null, 2) : null)
  return (
    <div className="grid gap-3">
      {report && (
        <Fields>
          {typeof report.qaPassed === 'boolean' && <Field label="Wynik stacji">{report.qaPassed ? 'pozytywny' : 'negatywny'}</Field>}
          {typeof measurements === 'object' &&
            measurements !== null &&
            Object.entries(measurements).map(([key, value]) => (
              <Field key={key} label={LABELS[key] ?? key}>
                {display(value)}
              </Field>
            ))}
        </Fields>
      )}
      {raw !== null && (
        <pre className="max-h-64 overflow-auto bg-floor p-3 font-mono text-xs whitespace-pre-wrap break-all">
          {raw}
        </pre>
      )}
    </div>
  )
}
