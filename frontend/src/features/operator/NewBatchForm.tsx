import { useId, useState, type FormEvent } from 'react'
import { Button } from '../../components/ui/Button'
import type { CreateBatchRequest } from '../../lib/api/types'
import { KNOWN_PRODUCT_TYPES } from '../batches/productTypes'
import { validateBatchForm, type BatchFormErrors, MAX_COMPONENTS_PER_TX } from './batchForm'
import { DPP_TEMPLATES } from './dppTemplates'

// Pola DEC-18 nowej partii: typ produktu, części z innych partii i paszport UE (`dppMetadata`).
// Wszystkie są opcjonalne; puste dają to samo żądanie co wcześniej.

function FieldError({ id, message }: { id: string; message?: string }) {
  return message ? (
    <p id={id} className="text-sm text-bad">
      {message}
    </p>
  ) : null
}

export function NewBatchForm({ onSubmit }: { onSubmit: (request: CreateBatchRequest) => void }) {
  const [productType, setProductType] = useState('')
  const [components, setComponents] = useState('')
  const [dppMetadata, setDppMetadata] = useState('')
  const [errors, setErrors] = useState<BatchFormErrors>({})
  const id = useId()

  const submit = (event: FormEvent) => {
    event.preventDefault()
    const result = validateBatchForm({ productType, components, dppMetadata })
    setErrors(result.errors)
    if (result.request) onSubmit(result.request)
  }

  return (
    <form onSubmit={submit} className="grid gap-4" noValidate>
      <label className="grid gap-1.5 text-sm font-semibold sm:max-w-xs">
        Typ produktu
        <input
          value={productType}
          onChange={(event) => setProductType(event.target.value)}
          list={`${id}-types`}
          placeholder="EBIKE"
          autoComplete="off"
          aria-invalid={errors.productType !== undefined}
          aria-describedby={`${id}-type-error`}
          className="font-mono uppercase"
        />
        <datalist id={`${id}-types`}>
          {KNOWN_PRODUCT_TYPES.map((type) => (
            <option key={type.code} value={type.code}>
              {type.name}
            </option>
          ))}
        </datalist>
      </label>
      <FieldError id={`${id}-type-error`} message={errors.productType} />

      <label className="grid gap-1.5 text-sm font-semibold">
        Części z innych partii
        <span className="font-normal text-muted">Numery partii po przecinku albo w osobnych wierszach, najwyżej {MAX_COMPONENTS_PER_TX}.</span>
        <textarea
          value={components}
          onChange={(event) => setComponents(event.target.value)}
          rows={2}
          placeholder="B-2026-0003, B-2026-0004"
          aria-invalid={errors.components !== undefined}
          aria-describedby={`${id}-components-error`}
          className="border-2 border-ink/55 bg-panel p-3 font-mono"
        />
      </label>
      <FieldError id={`${id}-components-error`} message={errors.components} />

      <div className="grid gap-1.5">
        <label htmlFor={`${id}-dpp`} className="text-sm font-semibold">
          Paszport produktu UE (JSON)
        </label>
        <div className="flex flex-wrap gap-2">
          {Object.entries(DPP_TEMPLATES).map(([name, template]) => (
            <Button key={name} type="button" variant="ghost" size="sm" onClick={() => setDppMetadata(JSON.stringify(template, null, 2))}>
              Szablon: {name}
            </Button>
          ))}
        </div>
        <textarea
          id={`${id}-dpp`}
          value={dppMetadata}
          onChange={(event) => setDppMetadata(event.target.value)}
          rows={dppMetadata ? 12 : 3}
          spellCheck={false}
          placeholder="Puste: partia bez paszportu UE"
          aria-invalid={errors.dppMetadata !== undefined}
          aria-describedby={`${id}-dpp-error`}
          className="border-2 border-ink/55 bg-panel p-3 font-mono text-sm"
        />
        <FieldError id={`${id}-dpp-error`} message={errors.dppMetadata} />
        <p className="text-sm text-muted">Backend zapisze dokument w IPFS, a jego hash w łańcuchu. Po utworzeniu partii nie da się go zmienić.</p>
      </div>

      <div>
        <Button type="submit">Utwórz partię</Button>
      </div>
    </form>
  )
}
