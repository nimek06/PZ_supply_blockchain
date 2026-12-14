// Szablony dokumentu `dppMetadata` do formularza nowej partii. Pola jak w docs/project/ebike-dpp-scenario.md.
// Wartości trzeba uzupełnić; dane demonstracyjne nie są certyfikacją.

const compliance = { ceMarked: false, referenceStandards: [], demoDisclaimer: 'Dane demonstracyjne — nie stanowią certyfikacji prawnej.' }

export const DPP_TEMPLATES: Record<string, Record<string, unknown>> = {
  'Produkt (ESPR)': {
    dppSchemaVersion: 1,
    standard: 'EU-ESPR-2024-1781-DEMO',
    product: { productType: '', name: '', model: '', gtin: '', batchQuantity: 0 },
    economicOperator: { manufacturer: '', countryCode: 'PL' },
    sustainability: { carbonFootprintKgCo2e: 0, recycledContentPercent: 0, materials: [] },
    circularity: { warrantyMonths: 24, sparePartsAvailableYears: 0, repairabilityScore: 0, recyclingInstructions: '' },
    compliance,
  },
  'Bateria LMT': {
    dppSchemaVersion: 1,
    standard: 'EU-BATTERY-2023-1542-LMT-DEMO',
    product: { productType: 'BATTERY', name: '', model: '', batchQuantity: 0 },
    economicOperator: { manufacturer: '', countryCode: 'PL' },
    sustainability: { carbonFootprintKgCo2e: 0, recycledContentPercent: 0 },
    batteryPassport: {
      batteryCategory: 'LMT',
      chemistry: '',
      nominalVoltageMv: 0,
      ratedCapacityWh: 0,
      expectedLifetimeCycles: 0,
      carbonFootprintPerformanceClass: '',
      recycledMaterialsPercent: { cobalt: 0, lithium: 0, nickel: 0, lead: 0 },
      extinguishingAgent: '',
      safeDisassemblyNote: '',
    },
    compliance,
  },
}
