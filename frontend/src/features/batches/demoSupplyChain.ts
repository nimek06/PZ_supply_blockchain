import { ApiError } from '../../lib/api/client'
import type { BatchDec18Fields, CommandAccepted, GenealogyPage, HistoryEntry, ImpactReport, RecallStatus } from '../../lib/api/types'
import type { GenealogyDirection } from '../../lib/api/genealogyApi'
import { batchIdOf } from '../../lib/blockchain/typedData'
import { DEMO_TIME_BASE, demoDocument, demoEntry, type DemoGatewayCase } from './demoReports'

// DANE DEMONSTRACYJNE łańcucha od śrubki do sklepu (docs/project/ebike-dpp-scenario.md, DEC-18).
// Sześć partii z prawdziwymi hashami raportów i `dppMetadata`, przystanki trasy z `lat`/`lng`,
// graf części i akcje serwisowe trzymane w pamięci strony, żeby dało się je pokazać bez backendu.

export const SUPPLY_BATCH_NUMBERS = {
  screws: 'B-2026-0001',
  cells: 'B-2026-0002',
  frame: 'B-2026-0003',
  motor: 'B-2026-0004',
  battery: 'B-2026-0005',
  ebike: 'B-2026-0006',
  /** Silnik z `dppMetadata` podmienionym po zapisie (pokaz Live Tamper na paszporcie UE). */
  dppTampered: 'B-2026-0016',
} as const

const freshProjection = { lastIndexedBlock: 400, requiredConfirmations: 1, stale: false }

// Dokumenty paszportu UE. Wartości są demonstracyjne i nie są certyfikacją wyrobu.
const DISCLAIMER = 'Dane demonstracyjne — nie stanowią certyfikacji prawnej.'

const DPP: Record<string, Record<string, unknown>> = {
  [SUPPLY_BATCH_NUMBERS.screws]: {
    dppSchemaVersion: 1,
    standard: 'EU-ESPR-2024-1781-DEMO',
    product: { productType: 'SCREWS', name: 'Śrubki M5×16 A2-70', model: 'M5-16-A2', batchQuantity: 10000 },
    economicOperator: { manufacturer: 'Śrubex Bielsko-Biała (DEMO)', countryCode: 'PL' },
    sustainability: { carbonFootprintKgCo2e: 12, recycledContentPercent: 60 },
    compliance: { ceMarked: false, referenceStandards: ['ISO 3506-1 (demo)'], demoDisclaimer: DISCLAIMER },
  },
  [SUPPLY_BATCH_NUMBERS.cells]: {
    dppSchemaVersion: 1,
    standard: 'EU-ESPR-2024-1781-DEMO',
    product: { productType: 'CELLS', name: 'Ogniwa Li-Ion 21700 NMC 5000 mAh', model: 'C21700-50', batchQuantity: 1300 },
    economicOperator: { manufacturer: 'Shenzhen CellWorks (DEMO)', countryCode: 'CN' },
    sustainability: { carbonFootprintKgCo2e: 31, recycledContentPercent: 8 },
    compliance: { ceMarked: false, referenceStandards: ['IEC 62133 (demo)'], demoDisclaimer: DISCLAIMER },
  },
  [SUPPLY_BATCH_NUMBERS.frame]: {
    dppSchemaVersion: 1,
    standard: 'EU-ESPR-2024-1781-DEMO',
    product: { productType: 'FRAME', name: 'Rama aluminiowa 6061-T6 (M)', model: 'FR-6061-M', batchQuantity: 10 },
    economicOperator: { manufacturer: 'Ningbo Alloy Frames (DEMO)', countryCode: 'CN' },
    sustainability: { carbonFootprintKgCo2e: 64, recycledContentPercent: 45 },
    compliance: { ceMarked: false, referenceStandards: ['EN ISO 4210 (demo)'], demoDisclaimer: DISCLAIMER },
  },
  [SUPPLY_BATCH_NUMBERS.motor]: {
    dppSchemaVersion: 1,
    standard: 'EU-ESPR-2024-1781-DEMO',
    product: { productType: 'MOTOR', name: 'Silnik centralny 250 W / 80 Nm', model: 'MD-250-80', batchQuantity: 10 },
    economicOperator: { manufacturer: 'Antrieb München (DEMO)', countryCode: 'DE' },
    sustainability: { carbonFootprintKgCo2e: 38, recycledContentPercent: 22 },
    compliance: { ceMarked: true, referenceStandards: ['EN 15194 (demo)'], demoDisclaimer: DISCLAIMER },
  },
  [SUPPLY_BATCH_NUMBERS.battery]: {
    dppSchemaVersion: 1,
    standard: 'EU-BATTERY-2023-1542-LMT-DEMO',
    product: { productType: 'BATTERY', name: 'VeloPack LMT 48V 500Wh', model: 'VP-LMT-48-500', gtin: '05901234567814', batchQuantity: 10 },
    economicOperator: { manufacturer: 'EuroCell Pack Assembly Sp. z o.o. (DEMO)', countryCode: 'PL', eori: 'PL987654321000000' },
    sustainability: { carbonFootprintKgCo2e: 42, carbonFootprintScope: '84 kg CO2e/kWh (demo)', recycledContentPercent: 18 },
    batteryPassport: {
      batteryCategory: 'LMT',
      chemistry: 'NMC-811',
      nominalVoltageMv: 48000,
      ratedCapacityWh: 500,
      ratedCapacityAh: 10,
      expectedLifetimeCycles: 1000,
      carbonFootprintPerformanceClass: 'B',
      recycledMaterialsPercent: { cobalt: 16, lithium: 6, nickel: 6, lead: 0 },
      extinguishingAgent: 'Water mist / Class D / dry sand (demo)',
      safeDisassemblyNote: 'Rozładuj poniżej 30% SOC przed demontażem obudowy i śrub M5.',
    },
    compliance: { ceMarked: true, referenceStandards: ['EU 2023/1542 (demo)', 'UN 38.3 (demo)'], demoDisclaimer: DISCLAIMER },
  },
  [SUPPLY_BATCH_NUMBERS.ebike]: {
    dppSchemaVersion: 1,
    standard: 'EU-ESPR-2024-1781-DEMO',
    product: {
      productType: 'EBIKE',
      name: 'CityPro E1 Electric Bicycle',
      model: 'CP-E1-2026-M',
      gtin: '05901234567890',
      serialRange: 'CPE1-2026-0001..0010',
      batchQuantity: 10,
    },
    economicOperator: {
      manufacturer: 'VeloTech Mobility Sp. z o.o. (DEMO)',
      countryCode: 'PL',
      eori: 'PL123456789000000',
      contactEmail: 'dpp-demo@velotech.example',
    },
    sustainability: {
      carbonFootprintKgCo2e: 168,
      carbonFootprintScope: 'cradle-to-gate-demo',
      recycledContentPercent: 38,
      materials: [
        { name: 'Aluminium 6061-T6', sharePercent: 54, recycledPercent: 45 },
        { name: 'Lithium-Ion Battery Pack (LMT)', sharePercent: 16, recycledPercent: 18 },
        { name: 'Steel & Fasteners (A2-70)', sharePercent: 18, recycledPercent: 60 },
        { name: 'Rubber, Copper & Electronics', sharePercent: 12, recycledPercent: 10 },
      ],
    },
    circularity: {
      warrantyMonths: 24,
      sparePartsAvailableYears: 7,
      repairabilityScore: 82,
      disassemblyGuideUrl: 'https://velotech.example/guides/cp-e1-disassembly',
      recyclingInstructions: 'Oddaj baterię LMT do punktu zbiórki baterii; ramę i śruby przekaż do recyklingu metali.',
    },
    compliance: { ceMarked: true, referenceStandards: ['EN 15194 (demo)', 'EU 2024/1781 (demo)'], demoDisclaimer: DISCLAIMER },
  },
}
DPP[SUPPLY_BATCH_NUMBERS.dppTampered] = {
  ...DPP[SUPPLY_BATCH_NUMBERS.motor]!,
  product: { productType: 'MOTOR', name: 'Silnik 250 W (partia testowa)', batchQuantity: 5 },
}

interface Stop {
  checkpointType: string
  location: string
  countryCode: string
  lat: number
  lng: number
  carrier?: string
  shipmentRef?: string
  delivered: boolean
}

function stopMeasurements(stop: Stop): Record<string, unknown> {
  return { ...stop, sealIntact: true }
}

const SHENZHEN = { lat: 22.543, lng: 114.058 }
const ROTTERDAM = { lat: 51.949, lng: 4.025 }
const POZNAN = { lat: 52.406, lng: 16.925 }
const WARSAW = { lat: 52.229, lng: 21.012 }
const WROCLAW = { lat: 51.107, lng: 17.038 }

const EBIKE_ROUTE: Stop[] = [
  {
    checkpointType: 'FACTORY_DISPATCH',
    location: 'Fabryka montażowa, Shenzhen',
    countryCode: 'CN',
    ...SHENZHEN,
    carrier: 'Maersk Line',
    shipmentRef: 'MSKU-2026-88421',
    delivered: false,
  },
  {
    checkpointType: 'PORT_ARRIVAL',
    location: 'Port of Rotterdam, Terminal Maasvlakte II',
    countryCode: 'NL',
    ...ROTTERDAM,
    carrier: 'Maersk Line',
    shipmentRef: 'MSKU-2026-88421',
    delivered: false,
  },
  {
    checkpointType: 'WAREHOUSE_ARRIVAL',
    location: 'Magazyn centralny, Poznań',
    countryCode: 'PL',
    ...POZNAN,
    carrier: 'PL Cargo',
    shipmentRef: 'PLC-55120',
    delivered: false,
  },
  {
    checkpointType: 'SHOP_DELIVERY',
    location: 'Sklep rowerowy, Warszawa',
    countryCode: 'PL',
    ...WARSAW,
    carrier: 'PL Cargo',
    shipmentRef: 'PLC-55120',
    delivered: true,
  },
]

function partHistory(
  batchNumber: string,
  firstBlock: number,
  from: { lat: number; lng: number; location: string; countryCode: string },
  to: Stop,
): HistoryEntry[] {
  return [
    ...[0, 1, 2, 3].map((stageId) => demoEntry(batchNumber, stageId, 'COMPLETED', firstBlock + stageId)),
    demoEntry(batchNumber, 4, 'IN_TRANSIT', firstBlock + 4, {
      measurements: stopMeasurements({ checkpointType: 'FACTORY_DISPATCH', delivered: false, ...from }),
    }),
    demoEntry(batchNumber, 4, 'COMPLETED', firstBlock + 5, { measurements: stopMeasurements(to) }),
  ]
}

const ASSEMBLY_PLANT: Stop = {
  checkpointType: 'WAREHOUSE_ARRIVAL',
  location: 'Montownia e-bike, Shenzhen',
  countryCode: 'CN',
  ...SHENZHEN,
  delivered: true,
}

const HISTORY: Record<string, HistoryEntry[]> = {
  [SUPPLY_BATCH_NUMBERS.screws]: partHistory(
    SUPPLY_BATCH_NUMBERS.screws,
    100,
    { location: 'Fabryka śrub, Bielsko-Biała', countryCode: 'PL', lat: 49.822, lng: 19.044 },
    {
      checkpointType: 'WAREHOUSE_ARRIVAL',
      location: 'Magazyn komponentów, Wrocław',
      countryCode: 'PL',
      ...WROCLAW,
      delivered: true,
    },
  ),
  [SUPPLY_BATCH_NUMBERS.cells]: partHistory(
    SUPPLY_BATCH_NUMBERS.cells,
    110,
    { location: 'Fabryka ogniw, Shenzhen', countryCode: 'CN', ...SHENZHEN },
    {
      checkpointType: 'WAREHOUSE_ARRIVAL',
      location: 'Zakład pakietowania baterii, Shenzhen',
      countryCode: 'CN',
      lat: 22.6,
      lng: 114.1,
      delivered: true,
    },
  ),
  [SUPPLY_BATCH_NUMBERS.frame]: partHistory(
    SUPPLY_BATCH_NUMBERS.frame,
    120,
    { location: 'Spawalnia ram, Ningbo', countryCode: 'CN', lat: 29.868, lng: 121.544 },
    ASSEMBLY_PLANT,
  ),
  [SUPPLY_BATCH_NUMBERS.motor]: partHistory(
    SUPPLY_BATCH_NUMBERS.motor,
    130,
    { location: 'Zakład napędów, Monachium', countryCode: 'DE', lat: 48.137, lng: 11.575 },
    ASSEMBLY_PLANT,
  ),
  [SUPPLY_BATCH_NUMBERS.battery]: [
    demoEntry(SUPPLY_BATCH_NUMBERS.battery, 0, 'COMPLETED', 140),
    // Transfer międzyfabryczny między etapem 0 (Chiny) a etapem 1 (Polska). Partia zostaje otwarta.
    demoEntry(SUPPLY_BATCH_NUMBERS.battery, 1, 'IN_TRANSIT', 150, {
      measurements: stopMeasurements({
        checkpointType: 'INTER_FACTORY_TRANSFER',
        location: 'Transfer Shenzhen → Wrocław',
        countryCode: 'PL',
        ...WROCLAW,
        carrier: 'DB Schenker',
        shipmentRef: 'DBS-2026-1142',
        delivered: false,
      }),
    }),
    demoEntry(SUPPLY_BATCH_NUMBERS.battery, 1, 'COMPLETED', 151),
    demoEntry(SUPPLY_BATCH_NUMBERS.battery, 2, 'COMPLETED', 152),
    demoEntry(SUPPLY_BATCH_NUMBERS.battery, 3, 'COMPLETED', 153),
    demoEntry(SUPPLY_BATCH_NUMBERS.battery, 4, 'COMPLETED', 160, { measurements: stopMeasurements(ASSEMBLY_PLANT) }),
  ],
  [SUPPLY_BATCH_NUMBERS.ebike]: [
    ...[0, 1, 2, 3].map((stageId) => demoEntry(SUPPLY_BATCH_NUMBERS.ebike, stageId, 'COMPLETED', 200 + stageId)),
    ...EBIKE_ROUTE.map((stop, index) =>
      demoEntry(SUPPLY_BATCH_NUMBERS.ebike, 4, stop.delivered ? 'COMPLETED' : 'IN_TRANSIT', 250 + index * 20, {
        measurements: stopMeasurements(stop),
      }),
    ),
  ],
  [SUPPLY_BATCH_NUMBERS.dppTampered]: [0, 1].map((stageId) =>
    demoEntry(SUPPLY_BATCH_NUMBERS.dppTampered, stageId, 'COMPLETED', 300 + stageId),
  ),
}

const PRODUCT_TYPES: Record<string, string> = {
  [SUPPLY_BATCH_NUMBERS.screws]: 'SCREWS',
  [SUPPLY_BATCH_NUMBERS.cells]: 'CELLS',
  [SUPPLY_BATCH_NUMBERS.frame]: 'FRAME',
  [SUPPLY_BATCH_NUMBERS.motor]: 'MOTOR',
  [SUPPLY_BATCH_NUMBERS.battery]: 'BATTERY',
  [SUPPLY_BATCH_NUMBERS.ebike]: 'EBIKE',
  [SUPPLY_BATCH_NUMBERS.dppTampered]: 'MOTOR',
}

const DPP_ANCHORS = new Map<string, { hash: string; cid: string }>()
for (const [batchNumber, doc] of Object.entries(DPP)) {
  const gatewayCase: DemoGatewayCase = batchNumber === SUPPLY_BATCH_NUMBERS.dppTampered ? 'tampered' : 'ok'
  DPP_ANCHORS.set(
    batchNumber,
    demoDocument(doc, { gatewayCase, tamper: (d) => ({ ...d, sustainability: { carbonFootprintKgCo2e: 1, recycledContentPercent: 99 } }) }),
  )
}

/** Numery partii łańcucha DEC-18 z historią i stanem: otwarta (`nextStage`) albo zamknięta. */
export const SUPPLY_BATCHES: Record<string, { nextStage: number | null; history: HistoryEntry[] }> = Object.fromEntries(
  Object.entries(HISTORY).map(([batchNumber, history]) => [
    batchNumber,
    { nextStage: batchNumber === SUPPLY_BATCH_NUMBERS.dppTampered ? 2 : null, history },
  ]),
)

// Graf części: rodzic → komponenty, w kolejności dopinania. Dopinanie w demo dopisuje tu kolejne krawędzie.
interface Link {
  component: string
  blockNumber: number
}
const LINKS = new Map<string, Link[]>([
  [
    SUPPLY_BATCH_NUMBERS.battery,
    [
      { component: SUPPLY_BATCH_NUMBERS.screws, blockNumber: 139 },
      { component: SUPPLY_BATCH_NUMBERS.cells, blockNumber: 139 },
    ],
  ],
  [
    SUPPLY_BATCH_NUMBERS.ebike,
    [
      { component: SUPPLY_BATCH_NUMBERS.battery, blockNumber: 199 },
      { component: SUPPLY_BATCH_NUMBERS.frame, blockNumber: 199 },
      { component: SUPPLY_BATCH_NUMBERS.motor, blockNumber: 199 },
      // Dopięte przyrostowo do otwartej partii: te same śrubki są w baterii i w rowerze.
      { component: SUPPLY_BATCH_NUMBERS.screws, blockNumber: 201 },
    ],
  ],
])

interface RecallRecord {
  reasonHash: string
  reasonCid: string
  blockNumber: number
  blockTimestamp: number
  txHash: string
}
const RECALLS = new Map<string, RecallRecord>()
let demoBlock = 500

function rememberId(batchNumber: string): string {
  return batchIdOf(batchNumber).toLowerCase()
}

function productTypeOf(batchNumber: string): string {
  return PRODUCT_TYPES[batchNumber] ?? 'EBIKE'
}

function parentsOf(batchNumber: string): string[] {
  return [...LINKS.entries()].filter(([, links]) => links.some((link) => link.component === batchNumber)).map(([parent]) => parent)
}

/** Pola DEC-18 partii demo. Partie spoza łańcucha mają domyślny `EBIKE` jak w migracji V11. */
export function demoDec18Fields(batchNumber: string): BatchDec18Fields {
  const anchor = DPP_ANCHORS.get(batchNumber)
  const recall = RECALLS.get(batchNumber)
  return {
    productType: productTypeOf(batchNumber),
    dppMetadataHash: anchor?.hash ?? null,
    dppIpfsCid: anchor?.cid ?? null,
    componentCount: LINKS.get(batchNumber)?.length ?? 0,
    usedInCount: parentsOf(batchNumber).length,
    recalled: recall !== undefined,
    recallReasonHash: recall?.reasonHash ?? null,
    recallReasonCid: recall?.reasonCid ?? null,
  }
}

const GENEALOGY_PAGE = 3

export function demoGenealogyPage(
  batchNumber: string,
  direction: GenealogyDirection,
  {
    cursor,
    limit,
    productType,
    completedOf,
  }: { cursor: string | null; limit: number; productType?: string | null; completedOf: (n: string) => boolean },
): GenealogyPage {
  const links: Link[] =
    direction === 'components'
      ? (LINKS.get(batchNumber) ?? [])
      : parentsOf(batchNumber).map((parent) => ({
          component: parent,
          blockNumber: LINKS.get(parent)!.find((link) => link.component === batchNumber)!.blockNumber,
        }))
  const all = links
    .map((link) => ({ batchNumber: link.component, blockNumber: link.blockNumber }))
    .filter((item) => !productType || productTypeOf(item.batchNumber) === productType)
  const offset = cursor === null ? 0 : Number(cursor)
  if (!Number.isSafeInteger(offset) || offset < 0 || offset > all.length)
    throw new ApiError('Kursor jest nieaktualny', 400, 'CURSOR_STALE', 'demo')
  const end = offset + Math.min(limit, GENEALOGY_PAGE)
  return {
    items: all.slice(offset, end).map((item) => ({
      batchId: rememberId(item.batchNumber),
      batchNumber: item.batchNumber,
      productType: productTypeOf(item.batchNumber),
      completed: completedOf(item.batchNumber),
      recalled: RECALLS.has(item.batchNumber),
      txHash: `0x${item.blockNumber.toString(16).padStart(64, '0')}`,
      blockNumber: item.blockNumber,
      blockTimestamp: DEMO_TIME_BASE + item.blockNumber * 12,
    })),
    nextCursor: end < all.length ? String(end) : null,
    projection: freshProjection,
  }
}

/** Wszystkie komponenty w dół drzewa z głębokością (1 = bezpośredni). */
function descendants(batchNumber: string): { batchNumber: string; depth: number }[] {
  const result: { batchNumber: string; depth: number }[] = []
  const seen = new Set<string>()
  const queue = [{ batchNumber, depth: 0 }]
  while (queue.length > 0) {
    const current = queue.shift()!
    for (const link of LINKS.get(current.batchNumber) ?? []) {
      if (seen.has(link.component)) continue
      seen.add(link.component)
      result.push({ batchNumber: link.component, depth: current.depth + 1 })
      queue.push({ batchNumber: link.component, depth: current.depth + 1 })
    }
  }
  return result
}

/** Wszystkie partie w górę drzewa (gdzie ta partia została użyta), z głębokością. */
function ancestors(batchNumber: string): { batchNumber: string; depth: number }[] {
  const result: { batchNumber: string; depth: number }[] = []
  const seen = new Set<string>()
  const queue = [{ batchNumber, depth: 0 }]
  while (queue.length > 0) {
    const current = queue.shift()!
    for (const parent of parentsOf(current.batchNumber)) {
      if (seen.has(parent)) continue
      seen.add(parent)
      result.push({ batchNumber: parent, depth: current.depth + 1 })
      queue.push({ batchNumber: parent, depth: current.depth + 1 })
    }
  }
  return result
}

export function demoRecallStatusOf(batchNumber: string): RecallStatus {
  const own = RECALLS.get(batchNumber)
  const recalledComponents = descendants(batchNumber)
    .filter((item) => RECALLS.has(item.batchNumber))
    .map((item) => {
      const record = RECALLS.get(item.batchNumber)!
      return {
        depth: item.depth,
        batchId: rememberId(item.batchNumber),
        batchNumber: item.batchNumber,
        productType: productTypeOf(item.batchNumber),
        recallReasonHash: record.reasonHash,
        recallReasonCid: record.reasonCid,
        recallBlockNumber: record.blockNumber,
        recallBlockTimestamp: record.blockTimestamp,
        recallTxHash: record.txHash,
      }
    })
  return {
    batchId: rememberId(batchNumber),
    batchNumber,
    directlyRecalled: own !== undefined,
    anyComponentRecalled: recalledComponents.length > 0,
    recallReasonHash: own?.reasonHash ?? null,
    recallReasonCid: own?.reasonCid ?? null,
    recallBlockNumber: own?.blockNumber ?? null,
    recallBlockTimestamp: own?.blockTimestamp ?? null,
    recallTxHash: own?.txHash ?? null,
    recalledComponents,
    projection: freshProjection,
  }
}

export function demoImpactOf(
  batchNumber: string,
  completedOf: (n: string) => boolean,
  historyOf: (n: string) => HistoryEntry[],
): ImpactReport {
  return {
    sourceBatchId: rememberId(batchNumber),
    sourceBatchNumber: batchNumber,
    sourceProductType: productTypeOf(batchNumber),
    sourceRecalled: RECALLS.has(batchNumber),
    impactedBatches: ancestors(batchNumber).map((item) => {
      const last = historyOf(item.batchNumber).at(-1)
      return {
        depth: item.depth,
        batchId: rememberId(item.batchNumber),
        batchNumber: item.batchNumber,
        productType: productTypeOf(item.batchNumber),
        completed: completedOf(item.batchNumber),
        recalled: RECALLS.has(item.batchNumber),
        lastStageId: last?.stageId ?? null,
        lastStageCode: last?.stageCode ?? null,
        lastOutcome: last?.outcome ?? null,
        lastCid: last?.cid ?? null,
        lastBlockTimestamp: last?.blockTimestamp ?? null,
      }
    }),
    projection: freshProjection,
  }
}

function accepted(type: string, batchNumber: string): CommandAccepted {
  return {
    commandId: crypto.randomUUID(),
    type: 'STAGE',
    status: 'ACCEPTED',
    statusUrl: `/api/v1/commands/demo-${type}`,
    batchId: batchIdOf(batchNumber),
    batchNumber,
  }
}

/** Akcja serwisowa w demo: od razu "w łańcuchu", z powodem zapisanym w bramce demo. */
export function demoRecall(batchNumber: string, reason: string): CommandAccepted {
  if (RECALLS.has(batchNumber)) throw new ApiError('Partia jest już wycofana', 409, 'ALREADY_RECALLED', 'demo')
  const { hash, cid } = demoDocument({ schemaVersion: 1, batchId: batchIdOf(batchNumber), reason })
  demoBlock += 1
  RECALLS.set(batchNumber, {
    reasonHash: hash,
    reasonCid: cid,
    blockNumber: demoBlock,
    blockTimestamp: Math.floor(Date.now() / 1000),
    txHash: `0x${demoBlock.toString(16).padStart(64, 'a')}`,
  })
  return accepted('recall', batchNumber)
}

/** Dopięcie części w demo. Te same zasady co kontrakt: bez cykli, bez samej siebie, tylko do otwartej partii. */
export function demoLinkComponents(batchNumber: string, components: string[], isOpen: boolean): CommandAccepted {
  if (!isOpen) throw new ApiError('Partia jest zamknięta', 409, 'BATCH_COMPLETED', 'demo')
  const current = LINKS.get(batchNumber) ?? []
  for (const component of components) {
    if (component === batchNumber || descendants(component).some((item) => item.batchNumber === batchNumber)) {
      throw new ApiError(`Dopięcie ${component} utworzyłoby cykl`, 409, 'COMPONENT_CYCLE', 'demo')
    }
  }
  demoBlock += 1
  const added = components.filter((component) => !current.some((link) => link.component === component))
  LINKS.set(batchNumber, [...current, ...added.map((component) => ({ component, blockNumber: demoBlock }))])
  return accepted('components', batchNumber)
}

/** Tylko do testów: przywraca stan sprzed akcji serwisowych i dopinania. */
export function resetDemoSupplyChain(): void {
  RECALLS.clear()
  for (const [parent, links] of LINKS)
    LINKS.set(
      parent,
      links.filter((link) => link.blockNumber < 500),
    )
  demoBlock = 500
}
