import type { ReactNode } from 'react'
import { Badge } from '../../components/ui/Badge'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { Field, Fields } from '../../components/ui/Field'
import { Mono } from '../../components/ui/Mono'
import type { BatchResponse } from '../../lib/api/types'
import type { DataSource } from '../batches/dataSource'
import { TamperPanel } from './TamperPanel'
import { useDocument } from './documentQuery'

// Cyfrowy paszport produktu UE (ESPR 2024/1781, a dla baterii LMT także 2023/1542).
// Dokument `dppMetadata` jest w IPFS, a jego hash w łańcuchu. Dane pokazujemy dopiero po zgodnym hashu.

type Doc = Record<string, unknown>

const obj = (value: unknown): Doc | null => (typeof value === 'object' && value !== null && !Array.isArray(value) ? (value as Doc) : null)
const str = (value: unknown): string | null => (typeof value === 'string' && value.length > 0 ? value : null)
const num = (value: unknown): number | null => (typeof value === 'number' && Number.isFinite(value) ? value : null)

function Row({ label, value, wide }: { label: string; value: string | number | null; wide?: boolean }) {
  return value === null ? null : (
    <Field label={label} wide={wide}>
      {value}
    </Field>
  )
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="grid gap-3 border-t border-line pt-4">
      <h3 className="text-lg">{title}</h3>
      {children}
    </section>
  )
}

function Materials({ value }: { value: unknown }) {
  const rows = Array.isArray(value) ? value.map(obj).filter((row): row is Doc => row !== null) : []
  if (rows.length === 0) return null
  return (
    <table className="w-full text-left text-sm">
      <caption className="sr-only">Skład materiałowy</caption>
      <thead>
        <tr className="border-b border-line text-muted">
          <th className="py-1 font-semibold">Materiał</th>
          <th className="py-1 text-right font-semibold">Udział</th>
          <th className="py-1 text-right font-semibold">Z recyklingu</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((row, index) => (
          <tr key={index} className="border-b border-line/60">
            <td className="py-1">{str(row.name) ?? '—'}</td>
            <td className="py-1 text-right">{num(row.sharePercent) ?? '—'}%</td>
            <td className="py-1 text-right">{num(row.recycledPercent) ?? '—'}%</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function DppDetails({ doc }: { doc: Doc }) {
  const product = obj(doc.product) ?? {}
  const operator = obj(doc.economicOperator) ?? {}
  const sustainability = obj(doc.sustainability)
  const circularity = obj(doc.circularity)
  const compliance = obj(doc.compliance)
  const battery = obj(doc.batteryPassport)
  const standards = Array.isArray(compliance?.referenceStandards) ? compliance.referenceStandards.filter((s) => typeof s === 'string') : []
  const recycled = obj(battery?.recycledMaterialsPercent)
  const voltage = num(battery?.nominalVoltageMv)

  return (
    <div className="grid gap-4">
      <Fields>
        <Row label="Produkt" value={str(product.name)} wide />
        <Row label="Model" value={str(product.model)} />
        <Row label="GTIN" value={str(product.gtin)} />
        <Row label="Numery seryjne" value={str(product.serialRange)} />
        <Row label="Sztuk w partii" value={num(product.batchQuantity)} />
        <Row label="Producent" value={str(operator.manufacturer)} wide />
        <Row label="Kraj" value={str(operator.countryCode)} />
        <Row label="EORI" value={str(operator.eori)} />
      </Fields>
      {sustainability && (
        <Section title="Środowisko">
          <Fields>
            <Row label="Ślad węglowy [kg CO2e]" value={num(sustainability.carbonFootprintKgCo2e)} />
            <Row label="Zakres" value={str(sustainability.carbonFootprintScope)} />
            <Row
              label="Materiały z recyklingu"
              value={num(sustainability.recycledContentPercent) !== null ? `${num(sustainability.recycledContentPercent)}%` : null}
            />
          </Fields>
          <Materials value={sustainability.materials} />
        </Section>
      )}
      {circularity && (
        <Section title="Naprawa i recykling">
          <Fields>
            <Row label="Gwarancja [mies.]" value={num(circularity.warrantyMonths)} />
            <Row label="Części zamienne [lata]" value={num(circularity.sparePartsAvailableYears)} />
            <Row label="Ocena naprawialności" value={num(circularity.repairabilityScore)} />
            <Row label="Instrukcja demontażu" value={str(circularity.disassemblyGuideUrl)} wide />
            <Row label="Recykling" value={str(circularity.recyclingInstructions)} wide />
          </Fields>
        </Section>
      )}
      {battery && (
        <Section title="Paszport baterii LMT (2023/1542)">
          <Fields>
            <Row label="Kategoria" value={str(battery.batteryCategory)} />
            <Row label="Chemia" value={str(battery.chemistry)} />
            <Row label="Napięcie nominalne" value={voltage !== null ? `${voltage / 1000} V` : null} />
            <Row label="Pojemność [Wh]" value={num(battery.ratedCapacityWh)} />
            <Row label="Pojemność [Ah]" value={num(battery.ratedCapacityAh)} />
            <Row label="Żywotność [cykle]" value={num(battery.expectedLifetimeCycles)} />
            <Row label="Klasa śladu węglowego" value={str(battery.carbonFootprintPerformanceClass)} />
            <Row
              label="Odzysk: kobalt, lit, nikiel, ołów"
              value={recycled ? ['cobalt', 'lithium', 'nickel', 'lead'].map((key) => `${num(recycled[key]) ?? '—'}%`).join(', ') : null}
            />
            <Row label="Gaśnica" value={str(battery.extinguishingAgent)} wide />
            <Row label="Bezpieczny demontaż" value={str(battery.safeDisassemblyNote)} wide />
          </Fields>
        </Section>
      )}
      {compliance && (
        <Section title="Zgodność">
          <Fields>
            <Row label="Oznakowanie CE" value={compliance.ceMarked === true ? 'tak' : compliance.ceMarked === false ? 'nie' : null} />
            <Row label="Normy" value={standards.length > 0 ? standards.join(', ') : null} wide />
          </Fields>
          {str(compliance.demoDisclaimer) && <p className="text-sm text-muted">{str(compliance.demoDisclaimer)}</p>}
        </Section>
      )}
    </div>
  )
}

export function DppCard({ source, batch }: { source: DataSource; batch: BatchResponse }) {
  const query = useDocument(source, batch.dppIpfsCid, batch.dppMetadataHash)
  if (!batch.dppIpfsCid || !batch.dppMetadataHash) return null
  const result = query.data
  const battery = obj(result?.doc?.batteryPassport) !== null

  const badge = query.isPending ? (
    <Badge tone="pending">sprawdzam</Badge>
  ) : result?.verdict === 'match' ? (
    <Badge tone="success">paszport zgodny</Badge>
  ) : result?.verdict === 'mismatch' ? (
    <Badge tone="danger">paszport niezgodny</Badge>
  ) : (
    <Badge tone="warning">brak możliwości weryfikacji</Badge>
  )

  return (
    <Card title={battery ? 'Paszport produktu UE i baterii' : 'Paszport produktu UE'} actions={badge}>
      <div className="grid gap-4">
        {query.isPending && (
          <p className="text-sm text-muted" role="status">
            Pobieram paszport z IPFS i liczę hash…
          </p>
        )}
        {result?.verdict === 'match' && result.doc && <DppDetails doc={result.doc} />}
        {result?.verdict === 'mismatch' && result.actual && (
          <TamperPanel
            description="Paszport w IPFS różni się od dokumentu, którego hash zapisano w łańcuchu przy tworzeniu partii. Danych z pliku nie pokazujemy."
            result={{
              checks: [{ id: 'hash', label: 'Hash paszportu', verdict: 'mismatch', expected: result.expected, actual: result.actual }],
            }}
          />
        )}
        {result?.verdict === 'unverifiable' && (
          <div className="flex flex-wrap items-center gap-3 text-sm">
            <p>{result.detail ?? 'Nie udało się pobrać paszportu.'} To nie jest ani potwierdzenie, ani dowód zmiany.</p>
            <Button variant="secondary" size="sm" onClick={() => void query.refetch()}>
              Sprawdź ponownie
            </Button>
          </div>
        )}
        <details className="fold border-b">
          <summary>Zapis w łańcuchu</summary>
          <div className="grid gap-3 pb-4">
            <Fields>
              <Field label="Hash paszportu" wide>
                <Mono>{batch.dppMetadataHash}</Mono>
              </Field>
              <Field label="CID w IPFS" wide>
                <Mono>{batch.dppIpfsCid}</Mono>
              </Field>
            </Fields>
            {result?.text && <pre className="max-h-80 overflow-auto bg-floor p-3 font-mono text-xs whitespace-pre-wrap">{result.text}</pre>}
          </div>
        </details>
      </div>
    </Card>
  )
}
