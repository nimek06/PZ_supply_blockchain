import { useId, useState, type FormEvent } from 'react'
import { ScanButton } from '../../components/qr/ScanButton'
import { Button } from '../../components/ui/Button'
import { normalizeBatchNumber } from './stages'

interface Props {
  submitLabel: string
  /** Podpis pola, gdy na stronie są dwa takie formularze. */
  label?: string
  onBatch: (batchNumber: string) => void
  /** dark: duża wersja na ciemny pas strony głównej. */
  tone?: 'light' | 'dark'
}

// Numer partii wpisany ręcznie albo zeskanowany z QR. Do rodzica trafia tylko poprawny numer.
export function BatchNumberForm({ submitLabel, label = 'Numer partii', onBatch, tone = 'light' }: Props) {
  const id = useId()
  const [value, setValue] = useState('')
  const [invalid, setInvalid] = useState(false)
  const dark = tone === 'dark'

  const submit = (event: FormEvent) => {
    event.preventDefault()
    const batchNumber = normalizeBatchNumber(value)
    setInvalid(batchNumber === null)
    if (batchNumber) onBatch(batchNumber)
  }

  return (
    <div className="grid gap-3">
      <form onSubmit={submit} className="flex flex-col gap-2 sm:flex-row sm:items-end">
        <label htmlFor={id} className={`flex grow flex-col gap-1.5 text-sm font-semibold ${dark ? 'text-panel' : ''}`}>
          {label}
          <input
            id={id}
            value={value}
            onChange={(event) => {
              setValue(event.target.value)
              setInvalid(false)
            }}
            placeholder="B-2026-0001"
            autoComplete="off"
            aria-invalid={invalid}
            aria-describedby={`${id}-hint`}
            className={`font-mono ${dark ? '!h-14 !border-panel text-lg text-ink' : ''}`}
          />
        </label>
        <Button type="submit" className={dark ? '!h-14 sm:min-w-40' : ''}>
          {submitLabel}
        </Button>
      </form>
      <p id={`${id}-hint`} className={`text-sm ${invalid ? (dark ? 'font-semibold text-[#ff8a7a]' : 'text-bad') : dark ? 'text-panel/60' : 'text-muted'}`}>
        {invalid ? 'Numer partii ma format B-RRRR-NNNN.' : 'Format B-RRRR-NNNN, np. B-2026-0001.'}
      </p>
      <ScanButton
        variant={dark ? 'inverse' : 'secondary'}
        onBatch={(batchNumber) => {
          setValue(batchNumber)
          setInvalid(false)
          onBatch(batchNumber)
        }}
      />
    </div>
  )
}
