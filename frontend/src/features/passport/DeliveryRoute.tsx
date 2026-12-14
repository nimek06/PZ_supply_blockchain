import { useQueries } from '@tanstack/react-query'
import { Badge } from '../../components/ui/Badge'
import { Card } from '../../components/ui/Card'
import type { BatchResponse, HistoryEntry } from '../../lib/api/types'
import { formatUnix } from '../../lib/time'
import type { DataSource } from '../batches/dataSource'
import { checkpointName, readStop, type DeliveryStop } from '../batches/delivery'
import { DELIVERY_STAGE_ID } from '../batches/stages'
import { expectedFor, reportIntegrityQuery } from './useReportIntegrity'

// Trasa dostawy (etap 4) z przystanków zapisanych w łańcuchu. Punkt trafia na mapę tylko wtedy,
// gdy raport przystanku ma zgodny hash; współrzędne pochodzą z raportu, nie od serwera.
// Mapa to prosty rzut współrzędnych w SVG, bez kafelków z internetu, więc działa offline.

interface Point {
  entry: HistoryEntry
  stop: DeliveryStop | null
  verified: boolean
}

const WIDTH = 640
const HEIGHT = 300
const PAD = 36

function project(points: { lat: number; lng: number }[]) {
  const lats = points.map((p) => p.lat)
  const lngs = points.map((p) => p.lng)
  const [minLat, maxLat, minLng, maxLng] = [Math.min(...lats), Math.max(...lats), Math.min(...lngs), Math.max(...lngs)]
  const spanLng = Math.max(maxLng - minLng, 1)
  const spanLat = Math.max(maxLat - minLat, 1)
  const scale = Math.min((WIDTH - 2 * PAD) / spanLng, (HEIGHT - 2 * PAD) / spanLat)
  const offsetX = (WIDTH - spanLng * scale) / 2
  const offsetY = (HEIGHT - spanLat * scale) / 2
  return (p: { lat: number; lng: number }) => ({ x: offsetX + (p.lng - minLng) * scale, y: offsetY + (maxLat - p.lat) * scale })
}

const MARK = 24

/** Bliskie punkty (np. Poznań i Warszawa przy trasie z Chin) rozsuwamy, żeby numery się nie pokrywały. */
function spread(points: { x: number; y: number }[]) {
  const placed: { x: number; y: number }[] = []
  for (const point of points) {
    const next = { ...point }
    while (placed.some((other) => Math.abs(other.x - next.x) < MARK + 4 && Math.abs(other.y - next.y) < MARK + 4)) next.y += MARK + 6
    placed.push(next)
  }
  return placed
}

// Numery na mapie odpowiadają numerom na liście pod nią; opisy są na liście, żeby nie nachodziły na siebie.
function RouteMap({ stops }: { stops: { lat: number; lng: number; label: string }[] }) {
  const xy = spread(stops.map(project(stops)))
  return (
    <svg viewBox={`0 0 ${WIDTH} ${HEIGHT}`} className="w-full bg-night" role="img" aria-label={`Mapa trasy: ${stops.map((s) => s.label).join(', ')}`}>
      <polyline points={xy.map((p) => `${p.x},${p.y}`).join(' ')} fill="none" stroke="var(--color-signal)" strokeWidth={3} strokeDasharray="8 6" />
      {xy.map((p, index) => (
        <g key={index}>
          <rect x={p.x - MARK / 2} y={p.y - MARK / 2} width={MARK} height={MARK} fill={index === xy.length - 1 ? 'var(--color-signal)' : '#fff'} />
          <text x={p.x} y={p.y + 5} textAnchor="middle" fontSize={14} fontWeight={700} fill="var(--color-ink)">
            {index + 1}
          </text>
        </g>
      ))}
    </svg>
  )
}

interface Props {
  source: DataSource
  batch: Pick<BatchResponse, 'batchId' | 'batchNumber'>
  entries: HistoryEntry[]
}

export function DeliveryRoute({ source, batch, entries }: Props) {
  const delivery = entries.filter((entry) => entry.stageId === DELIVERY_STAGE_ID || entry.outcome === 'IN_TRANSIT')
  const results = useQueries({ queries: delivery.map((entry) => reportIntegrityQuery(source, entry.cid, expectedFor(batch, entry))) })
  if (delivery.length === 0) return null

  const points: Point[] = delivery.map((entry, index) => {
    const result = results[index]?.data
    return { entry, stop: readStop(result?.report ?? null), verified: result?.verdict === 'match' }
  })
  const onMap = points
    .filter((point) => point.verified && point.stop?.lat != null && point.stop.lng != null)
    .map((point) => ({
      lat: point.stop!.lat!,
      lng: point.stop!.lng!,
      label: point.stop!.location?.split(',')[0] ?? checkpointName(point.stop!.checkpointType),
    }))
  const delivered = points.some((point) => point.verified && point.stop?.delivered)
  const pending = results.some((result) => result.isPending)

  return (
    <Card title="Trasa dostawy" actions={delivered ? <Badge tone="success">dostarczona</Badge> : <Badge tone="pending">w drodze</Badge>}>
      <div className="grid gap-4">
        {onMap.length >= 2 && <RouteMap stops={onMap} />}
        {pending && (
          <p className="text-sm text-muted" role="status">
            Sprawdzam raporty przystanków…
          </p>
        )}
        <ol className="grid gap-3">
          {points.map(({ entry, stop, verified }, index) => (
            <li key={`${entry.txHash}:${entry.logIndex}`} className="grid grid-cols-[2rem_minmax(0,1fr)] gap-3">
              <span className="grid size-8 place-items-center bg-ink font-bold text-white" aria-hidden>
                {index + 1}
              </span>
              <div>
                <p className="font-bold">
                  {checkpointName(stop?.checkpointType ?? null)}
                  {stop?.location ? `: ${stop.location}` : ''}
                  {stop?.countryCode ? ` (${stop.countryCode})` : ''}
                </p>
                <p className="text-sm text-muted">
                  {entry.blockTimestamp != null ? formatUnix(entry.blockTimestamp) : `blok ${entry.blockNumber}`}
                  {stop?.carrier ? `, przewoźnik ${stop.carrier}` : ''}
                  {!verified && !results[index]?.isPending ? ', raport niesprawdzony, punkt pominięty na mapie' : ''}
                </p>
              </div>
            </li>
          ))}
        </ol>
      </div>
    </Card>
  )
}
