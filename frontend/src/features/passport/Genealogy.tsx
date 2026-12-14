import { useId, useState } from 'react'
import { Link } from 'react-router'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import type { GenealogyDirection } from '../../lib/api/genealogyApi'
import type { BatchResponse } from '../../lib/api/types'
import { formatUnix } from '../../lib/time'
import type { DataSource } from '../batches/dataSource'
import { useGenealogy } from '../batches/dec18Queries'
import { KNOWN_PRODUCT_TYPES, productTypeName } from '../batches/productTypes'
import { QueryError } from '../batches/QueryError'
import { passportHref, type TrailStep } from './trail'

const TITLES: Record<GenealogyDirection, string> = { components: 'Z czego zrobiono', 'used-in': 'Gdzie użyto' }
const EMPTY: Record<GenealogyDirection, string> = {
  components: 'Brak dopiętych części.',
  'used-in': 'Partii nie użyto jeszcze w innym produkcie.',
}

interface Props {
  source: DataSource
  batch: BatchResponse
  direction: GenealogyDirection
  trail: TrailStep[]
}

// Jeden kierunek drzewa części: komponenty partii albo partie, w których ją użyto. Strona po stronie, z filtrem typu.
export function Genealogy({ source, batch, direction, trail }: Props) {
  const [productType, setProductType] = useState<string | null>(null)
  const filterId = useId()
  const query = useGenealogy(source, batch.batchId, direction, productType)
  const count = direction === 'components' ? batch.componentCount : batch.usedInCount
  if (count === undefined || (count === 0 && productType === null)) return null

  // Schodząc do komponentu dopisujemy bieżącą partię do ścieżki; idąc w górę zaczynamy ścieżkę od nowa.
  const childTrail =
    direction === 'components' ? [...trail, { batchNumber: batch.batchNumber, productType: batch.productType ?? null }] : []
  const items = query.data?.pages.flatMap((page) => page.items) ?? []

  const filter = (
    <label htmlFor={filterId} className="flex items-center gap-2 text-sm">
      <span className="text-muted">Typ</span>
      <select
        id={filterId}
        className="h-9 border-2 border-ink/55 bg-panel px-2"
        value={productType ?? ''}
        onChange={(e) => setProductType(e.target.value || null)}
      >
        <option value="">wszystkie</option>
        {KNOWN_PRODUCT_TYPES.map((type) => (
          <option key={type.code} value={type.code}>
            {type.name}
          </option>
        ))}
      </select>
    </label>
  )

  return (
    <Card title={`${TITLES[direction]} (${count})`} actions={filter}>
      {query.isPending ? (
        <p className="text-sm text-muted" role="status">
          Wczytuję…
        </p>
      ) : query.isError ? (
        <QueryError error={query.error} what="listy części" />
      ) : items.length === 0 ? (
        <p className="text-sm text-muted">{productType ? 'Brak części tego typu.' : EMPTY[direction]}</p>
      ) : (
        <div className="grid gap-3">
          <ul className="grid gap-2 sm:grid-cols-2">
            {items.map((item) => (
              <li key={item.batchId}>
                <Link
                  to={passportHref(item.batchNumber, { trail: childTrail, demo: source === 'demo' })}
                  className="grid gap-1 border-2 border-line bg-panel p-3 hover:border-ink"
                >
                  <span className="flex flex-wrap items-center gap-2">
                    <span className="text-lg font-bold">{productTypeName(item.productType)}</span>
                    {item.recalled ? (
                      <Badge tone="danger">wycofana</Badge>
                    ) : item.completed ? (
                      <Badge tone="success">ukończona</Badge>
                    ) : (
                      <Badge tone="pending">w produkcji</Badge>
                    )}
                  </span>
                  <span className="font-mono text-sm">{item.batchNumber}</span>
                  <span className="text-sm text-muted">dopięta {formatUnix(item.blockTimestamp)}</span>
                </Link>
              </li>
            ))}
          </ul>
          {query.hasNextPage && (
            <Button variant="secondary" size="sm" disabled={query.isFetchingNextPage} onClick={() => void query.fetchNextPage()}>
              {query.isFetchingNextPage ? 'Wczytuję…' : 'Wczytaj więcej'}
            </Button>
          )}
        </div>
      )}
    </Card>
  )
}
