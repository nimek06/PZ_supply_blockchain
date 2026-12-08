# Schemat scenariusza E2E: e-bike od śrubki do sklepu + Cyfrowy Paszport Produktu (EU DPP)

**Status:** specyfikacja scenariusza do implementacji w [tygodniu 8](../planning/weekly/week8/week8-plan.md)
na podstawie [DEC-18](../decisions/decisions.md) oraz [scenariusza bazowego e-bike](product-scenario.md).
Dokument służy jako:
1. wzorzec do napisania scenariusza symulatora na prezentację (`simulator/scenarios/`),
2. instrukcja do ręcznego wyklikania pełnego łańcucha w GUI operatora / API,
3. specyfikacja pól Cyfrowego Paszportu Produktu (DPP) wzorowana na wymaganiach Unii Europejskiej.

> **Ważne zastrzeżenie:** struktura paszportu odwzorowuje wymagania rozporządzeń UE
> (**ESPR (UE) 2024/1781** oraz **Rozporządzenie bateryjne (UE) 2023/1542** dla baterii LMT)
> na potrzeby projektu studenckiego i demonstracji MVP. Wartości śladu węglowego,
> identyfikatory GTIN/EORI oraz deklaracje zgodności są **danymi demonstracyjnymi**
> i nie stanowią prawnej certyfikacji wyrobu.

---

## 1. Drzewo genealogii produktu (od śrubki do e-bike'a)

System obsługuje **dowolną liczbę części i dowolną głębokość powiązań** w postaci
skierowanego grafu acyklicznego (**DAG wiele-do-wielu**). Jedna partia drobnych elementów
(np. śrubek) może być jednocześnie komponentem baterii oraz gotowego roweru.

<!-- mermaid-checked: no \n, no em-dash/en-dash, no {} in labels, subgraphs are id["label"], arrows are -->|"label"|, all subgraphs closed by end, ids unique -->
```mermaid
flowchart TD
    SCREWS["B-2026-0001 | SCREWS - Srubki M5 A2-70 (Fabryka PL)"]
    CELLS["B-2026-0002 | CELLS - Ogniwa Li-Ion 21700 (Fabryka CN)"]
    FRAME["B-2026-0003 | FRAME - Rama aluminiowa 6061 (Fabryka CN)"]
    MOTOR["B-2026-0004 | MOTOR - Silnik centralny 250W (Fabryka DE)"]

    BATTERY["B-2026-0005 | BATTERY - Pakiet LMT 48V 500Wh (CN -> PL)"]
    EBIKE["B-2026-0006 | EBIKE - Rower CityPro E1 (CN -> Port UE -> PL -> Sklep)"]

    SCREWS -->|"component"| BATTERY
    CELLS -->|"component"| BATTERY
    BATTERY -->|"component"| EBIKE
    FRAME -->|"component"| EBIKE
    MOTOR -->|"component"| EBIKE
    SCREWS -->|"linkBatchComponents"| EBIKE
```

### Tabela partii w scenariuszu demonstracyjnym

| Poziom | Numer partii | `productType` | Opis wyrobu | Komponenty wejściowe | Logistyka / trasa |
|---|---|---|---|---|---|
| 0 (drobna część) | `B-2026-0001` | `SCREWS` | Śrubki nierdzewne M5×16 A2-70 (paczka 10 000 szt.) | brak | Fabryka (Polska) → Magazyn komponentów → Zakład montażu |
| 0 (komponent) | `B-2026-0002` | `CELLS` | Ogniwa Li-Ion 21700 NMC 5000 mAh | brak | Fabryka ogniw (Shenzhen, CN) → Zakład pakietowania baterii |
| 0 (komponent) | `B-2026-0003` | `FRAME` | Rama aluminiowa 6061-T6 (rozmiar M) | brak | Odlewnia/Spawalnia (Ningbo, CN) → Montownia e-bike |
| 0 (komponent) | `B-2026-0004` | `MOTOR` | Silnik centralny 250 W / 80 Nm | brak | Zakład napędów (Monachium, DE) → Montownia e-bike |
| 1 (podzespół LMT) | `B-2026-0005` | `BATTERY` | Pakiet baterii LMT 48 V / 500 Wh (EU Battery Passport) | `B-2026-0001` (`SCREWS`), `B-2026-0002` (`CELLS`) | Etap 0 w Fabryce A (CN) → **transfer międzyfabryczny `IN_TRANSIT`** → Etapy 1..3 w Fabryce B (Wrocław, PL) → dostawa do montowni e-bike |
| 2 (produkt końcowy) | `B-2026-0006` | `EBIKE` | Rower elektryczny CityPro E1 (seria 10 szt.) | Przy tworzeniu: `B-2026-0005` (`BATTERY`), `B-2026-0003` (`FRAME`), `B-2026-0004` (`MOTOR`); **dopięte przyrostowo**: `B-2026-0001` (`SCREWS`) | Etapy 0..3 (z dwoma kluczami QA) → **4 przystanki dostawy**: Fabryka (CN) → Port UE (Rotterdam, NL) → Magazyn (Poznań, PL) → Sklep (Warszawa, PL) `DELIVERED` |

> **Skalowalność:** w ten sam sposób można dodać dowolną liczbę kolejnych części
> (`BRAKES`, `DISPLAY`, `FORK`, `TIRES`, `CABLES`, `WASHER`, `NUTS`...) — w kontrakcie
> nie ma twardego limitu łącznej liczby komponentów partii (dopinanie idzie paczkami
> przez `linkBatchComponents`), a publiczne API zwraca listę paginowaną (`/components`).

---

## 2. Zgodność paszportu z wymaganiami Unii Europejskiej (EU DPP)

Nasz scenariusz łączy dwa akty prawne UE, które dotyczą bezpośrednio roweru elektrycznego
i jego baterii:
1. **Rozporządzenie ESPR (UE) 2024/1781** — ogólny **Cyfrowy Paszport Produktu (DPP)**
   (identyfikator + nośnik QR, producent/importer, materiały, ślad węglowy, naprawialność,
   zgodność i recykling).
2. **Rozporządzenie bateryjne (UE) 2023/1542** — obowiązkowy **Paszport Baterii (Battery Passport)**
   dla baterii lekkich środków transportu (**LMT — Light Means of Transport**, w tym e-bike,
   obowiązkowy w UE od **18 lutego 2027 r.**).

### Mapowanie wymagań UE na naszą architekturę

Zgodnie z zasadą minimalnego zapisu on-chain (**DEC-01..DEC-18**), na blockchainie
zapisujemy wyłącznie identyfikatory, powiązania komponentów i skróty kryptograficzne,
a pełny dokument metadanych paszportu (JSON kanonizowany **JCS / RFC 8785**) żyje w **IPFS**
i jest weryfikowany hashem `keccak256` w przeglądarce odbiorcy.

| Wymaganie UE | Akt prawny | Sekcja w paszporcie GUI | Gdzie zapisane | Jak weryfikowane |
|---|---|---|---|---|
| **Nośnik danych (kod QR) i unikalny ID produktu/partii** | ESPR art. 9–10, Batt. Reg. art. 77 | Nagłówek paszportu + generator/skaner QR (`/passport/{batchNumber}`) | On-chain (`batchId = keccak256(batchNumber)`) + URL w QR | Przeglądarka przelicza `keccak256(batchNumber)` i porównuje z `batchId` |
| **Identyfikacja producenta, importera i zakładu** | ESPR Zał. III, Batt. Reg. Zał. XIII | Sekcja „Podmiot odpowiedzialny” (nazwa, kraj, EORI/GLN demo, kontakt) | Dokument `dppMetadata` w IPFS (hash on-chain) | Weryfikacja `keccak256(JCS(dppMetadata)) == dppMetadataHash` |
| **Skład, komponenty i pełna identyfikowalność (traceability)** | ESPR Zał. III, Batt. Reg. Zał. XIII | Sekcja „Powiązane komponenty” (paginowana, klikalna rekurencyjnie + breadcrumbs) i „Użyta w partiach” | On-chain (`BatchComponentLinked`) + projekcja `batch_components` | Zdarzenia z kanonicznego logu kontraktu (odporne na reorg) |
| **Historia wytwarzania i niezależna kontrola jakości** | ESPR Zał. III (zgodność), wymagania projektu | Oś czasu etapów `0..3` z dwoma kluczami QA na etapie 2 | On-chain (`StageCompleted` / `StageRejected`) + raporty JCS w IPFS | Weryfikacja `reportHash` każdego raportu z IPFS + adres stacji i inspektora QA |
| **Ślad logistyczny i droga do klienta (łańcuch dostaw)** | ESPR Zał. III + DEC-18 | Oś czasu transportu międzyfabrycznego (`IN_TRANSIT`) i trasy dostawy (`Chiny → Port UE → Polska → Sklep`) | On-chain (`TransitCheckpointRecorded`, etap 4 `DELIVERED`) + raporty `profileDeliveryV1` w IPFS | Weryfikacja `reportHash` każdego przystanku + `blockTimestamp` |
| **Ślad węglowy i materiały z recyklingu** | ESPR Zał. III, Batt. Reg. art. 7–8, Zał. XIII | Karta „Zrównoważony rozwój” (CO₂e, klasa śladu, % materiałów z recyklingu: Al, stal, Co/Li/Ni/Pb) | `dppMetadata.sustainability` w IPFS | Weryfikacja hashu `dppMetadata` |
| **Trwałość, naprawialność i części zamienne** | ESPR Zał. III | Karta „Naprawa i cykl życia” (gwarancja, dostępność części zamiennych, link do instrukcji serwisowej) | `dppMetadata.circularity` w IPFS | Weryfikacja hashu `dppMetadata` |
| **Dane specyficzne dla baterii LMT** | Batt. Reg. (UE) 2023/1542 Zał. XIII | Karta **„EU Battery Passport (LMT)”** wyświetlana dla `productType == BATTERY`: kategoria `LMT`, pojemność Wh/Ah, napięcie, chemia ogniw, żywotność w cyklach, % recyklingu Co/Li/Ni/Pb, instrukcja bezpiecznego demontażu i utylizacji | `dppMetadata.batteryPassport` w IPFS | Weryfikacja hashu `dppMetadata` + klikalne ogniwa `CELLS` |
| **Kontrola dostępu wg ról (publiczne vs uprawnione)** | ESPR art. 10, Batt. Reg. Zał. XIII | Paszport publiczny otwierany **bez portfela** (dla konsumenta i recyklera); kandydaci QA, operacje stacji i rejestracja partii **wyłącznie po SIWE + RBAC** | Backend (SIWE Bearer + role) + brak danych wewnętrznych w publicznym API | Testy prywatności API (brak `commands`, podpisów roboczych i danych prywatnych w `/passport`) |

---

## 3. Format danych (100% zgodny z obecnym systemem)

### 3.1. Raporty etapów produkcji `0..3` — BEZ ZMIAN

Wszystkie partie (`SCREWS`, `CELLS`, `FRAME`, `MOTOR`, `BATTERY`, `EBIKE`) korzystają
z istniejących, zamrożonych profili `profilePreparationV1`, `profileAssemblyV1`,
`profileQualityControlV1` i `profilePackagingV1` w [telemetry.schema.json](../../shared/schemas/telemetry.schema.json).
Nie łamiemy żadnego istniejącego testu ani wspólnego wektora podpisów `shared/fixtures/signature-vector.json`.

### 3.2. Profil checkpointu transportu i dostawy (`profileDeliveryV1` — DEC-18)

Używany zarówno dla **transferu międzyfabrycznego** (`IN_TRANSIT` w trakcie etapów `0..3`),
jak i dla **przystanków etapu 4 `DELIVERY`** (`IN_TRANSIT` × N → finalne `DELIVERED`):

```json
{
  "schemaVersion": 1,
  "batchId": "0x...",
  "stageId": 4,
  "stationAddress": "0x...",
  "timestamp": 1796745600,
  "measurements": {
    "checkpointType": "PORT_ARRIVAL",
    "location": "Port of Rotterdam, Terminal Maasvlakte II",
    "countryCode": "NL",
    "lat": 51.949,
    "lng": 4.025,
    "carrier": "Maersk Line",
    "shipmentRef": "MSKU-2026-88421",
    "sealIntact": true,
    "delivered": false
  },
  "qaPassed": true
}
```

Dozwolone wartości `checkpointType`:
`FACTORY_DISPATCH` | `INTER_FACTORY_TRANSFER` | `PORT_ARRIVAL` | `CUSTOMS_CLEARED` | `WAREHOUSE_ARRIVAL` | `SHOP_DELIVERY`.
- Gdy `delivered == false` → kontrakt emituje `TransitCheckpointRecorded` (`outcome = IN_TRANSIT`, partia pozostaje otwarta).
- Gdy `stageId == 4` i `delivered == true` → kontrakt emituje `StageCompleted` (`outcome = COMPLETED`, `completed = true`).

### 3.3. Dokument metadanych paszportu UE (`dppMetadata`, JCS w IPFS)

Przekazywany opcjonalnie w `POST /api/v1/batches` (backend kanonizuje JCS, przypina w Kubo
i zapisuje `dppMetadataHash` + `dppIpfsCid` — dla starych partii bez `dppMetadata` pole jest `null`,
co zachowuje 100% wstecznej kompatybilności).

#### Przykład A — gotowy produkt (`EBIKE`, `B-2026-0006`)

```json
{
  "dppSchemaVersion": 1,
  "standard": "EU-ESPR-2024-1781-DEMO",
  "product": {
    "productType": "EBIKE",
    "name": "CityPro E1 Electric Bicycle",
    "model": "CP-E1-2026-M",
    "gtin": "05901234567890",
    "serialRange": "CPE1-2026-0001..0010",
    "batchQuantity": 10
  },
  "economicOperator": {
    "manufacturer": "VeloTech Mobility Sp. z o.o. (DEMO)",
    "countryCode": "PL",
    "eori": "PL123456789000000",
    "contactEmail": "dpp-demo@velotech.example"
  },
  "sustainability": {
    "carbonFootprintKgCo2e": 168,
    "carbonFootprintScope": "cradle-to-gate-demo",
    "recycledContentPercent": 38,
    "materials": [
      { "name": "Aluminium 6061-T6", "sharePercent": 54, "recycledPercent": 45 },
      { "name": "Lithium-Ion Battery Pack (LMT)", "sharePercent": 16, "recycledPercent": 18 },
      { "name": "Steel & Fasteners (A2-70)", "sharePercent": 18, "recycledPercent": 60 },
      { "name": "Rubber, Copper & Electronics", "sharePercent": 12, "recycledPercent": 10 }
    ]
  },
  "circularity": {
    "warrantyMonths": 24,
    "sparePartsAvailableYears": 7,
    "repairabilityScore": 82,
    "disassemblyGuideUrl": "https://velotech.example/guides/cp-e1-disassembly",
    "recyclingInstructions": "Oddaj baterię LMT do punktu zbiórki baterii; ramę i śruby przekaż do recyklingu metali."
  },
  "compliance": {
    "ceMarked": true,
    "referenceStandards": ["EN 15194 (demo)", "EU 2024/1781 (demo)"],
    "demoDisclaimer": "Dane demonstracyjne — nie stanowią certyfikacji prawnej."
  }
}
```

#### Przykład B — bateria LMT (`BATTERY`, `B-2026-0005`, z sekcją EU Battery Passport 2023/1542)

```json
{
  "dppSchemaVersion": 1,
  "standard": "EU-BATTERY-2023-1542-LMT-DEMO",
  "product": {
    "productType": "BATTERY",
    "name": "VeloPack LMT 48V 500Wh",
    "model": "VP-LMT-48-500",
    "gtin": "05901234567814",
    "batchQuantity": 10
  },
  "economicOperator": {
    "manufacturer": "EuroCell Pack Assembly Sp. z o.o. (DEMO)",
    "countryCode": "PL",
    "eori": "PL987654321000000"
  },
  "sustainability": {
    "carbonFootprintKgCo2e": 42,
    "carbonFootprintScope": "84 kg CO2e/kWh (demo)",
    "recycledContentPercent": 18
  },
  "batteryPassport": {
    "batteryCategory": "LMT",
    "chemistry": "NMC-811",
    "nominalVoltageMv": 48000,
    "ratedCapacityWh": 500,
    "ratedCapacityAh": 10,
    "expectedLifetimeCycles": 1000,
    "carbonFootprintPerformanceClass": "B",
    "recycledMaterialsPercent": {
      "cobalt": 16,
      "lithium": 6,
      "nickel": 6,
      "lead": 0
    },
    "extinguishingAgent": "Water mist / Class D / dry sand (demo)",
    "safeDisassemblyNote": "Rozładuj poniżej 30% SOC przed demontażem obudowy i śrub M5."
  },
  "compliance": {
    "ceMarked": true,
    "referenceStandards": ["EU 2023/1542 (demo)", "UN 38.3 (demo)"],
    "demoDisclaimer": "Dane demonstracyjne — nie stanowią certyfikacji prawnej."
  }
}
```

---

## 4. Scenariusz krok po kroku (do symulatora i do ręcznego wykonania)

Ten sam przepływ można uruchomić **jedną komendą** skryptem symulatora
(`simulator/scripts/demo-full-supply-chain.sh`) albo **wyklikać ręcznie** w GUI
(logowanie SIWE jako `OPERATOR_ROLE` + `QA_INSPECTOR_ROLE`, raporty stacji przez symulator/CLI):

### Faza 1 — Części podstawowe (poziom 0)
1. **Śrubki (`B-2026-0001`, `SCREWS`):**
   - `POST /api/v1/batches` (`productType = "SCREWS"`, `dppMetadata` dla śrubek M5 A2-70).
   - Przejście etapów `0..3` (z zatwierdzeniem QA dwoma kluczami na etapie 2) + etap 4 `DELIVERY`:
     `Fabryka śrub (Bielsko-Biała, PL)` (`IN_TRANSIT`) → `Magazyn komponentów (Wrocław, PL)` (`DELIVERED`).
2. **Ogniwa (`B-2026-0002`, `CELLS`), Rama (`B-2026-0003`, `FRAME`), Silnik (`B-2026-0004`, `MOTOR`):**
   - Analogicznie: utworzenie partii z odpowiednim `productType` i `dppMetadata`, etapy `0..3` + `DELIVERED` do zakładów odbiorczych.

### Faza 2 — Bateria LMT z transferem międzyfabrycznym (poziom 1)
3. **Bateria (`B-2026-0005`, `BATTERY`):**
   - `POST /api/v1/batches` z `productType = "BATTERY"`, `componentBatchIds = [batchId(B-2026-0001), batchId(B-2026-0002)]` oraz `dppMetadata` z sekcją `batteryPassport` (EU 2023/1542).
   - **Etap 0 (`PREPARATION`)** w Fabryce A (Shenzhen, CN — przygotowanie modułu ogniw).
   - **Transfer międzyfabryczny (`IN_TRANSIT`):** checkpoint `INTER_FACTORY_TRANSFER` (`Shenzhen, CN → Wrocław, PL`) — nie zamyka partii i pozwala przejść na etap 1 w drugiej fabryce.
   - **Etapy 1..3** (`ASSEMBLY`, `QUALITY_CONTROL` z dwoma kluczami QA, `PACKAGING`) w Fabryce B (Wrocław, PL).
   - **Etap 4 (`DELIVERY`):** dostawa do montowni e-bike'ów (`DELIVERED`, `completed = true`).

### Faza 3 — Gotowy e-bike i dostawa międzynarodowa (poziom 2)
4. **E-bike (`B-2026-0006`, `EBIKE`):**
   - `POST /api/v1/batches` z `productType = "EBIKE"`, `componentBatchIds = [batchId(B-2026-0005), batchId(B-2026-0003), batchId(B-2026-0004)]` i `dppMetadata` (ESPR).
   - **Przyrostowe dopięcie części (`POST /api/v1/batches/{batchId}/components`):** dopięcie partii śrubek `B-2026-0001` do otwartej partii e-bike'a (demonstracja braku twardego limitu liczby części oraz relacji wiele-do-wielu: te same śrubki są w baterii i w rowerze).
   - **Etapy 0..3:** produkcja e-bike'a (w tym obowiązkowe zatwierdzenie etapu 2 przez `QA_INSPECTOR_ROLE` w GUI lub skrypcie).
   - **Etap 4 (`DELIVERY`) — 4 podpisane przystanki:**
     1. `FACTORY_DISPATCH` — Fabryka montażowa (Shenzhen, CN) — `IN_TRANSIT`
     2. `PORT_ARRIVAL` — Port w UE (Rotterdam, NL) — `IN_TRANSIT`
     3. `WAREHOUSE_ARRIVAL` — Magazyn centralny (Poznań, PL) — `IN_TRANSIT`
     4. `SHOP_DELIVERY` — Sklep rowerowy (Warszawa, PL) — **`DELIVERED`** (`completed = true`).

---

## 5. Scenariusz prezentacji w przeglądarce (bez portfela)

1. Otwieramy (lub skanujemy kod QR) paszport e-bike'a: `/passport/B-2026-0006`.
2. Pokazujemy kartę **EU Digital Product Passport (ESPR)**: dane producenta, skład materiałowy, ślad węglowy, naprawialność, instrukcje recyklingu oraz zielony badge **zweryfikowanego hashu IPFS**.
3. Przewijamy **oś czasu**: etapy produkcji `0..3` (w tym podwójny podpis stacji + inspektora QA na etapie 2) oraz **4 przystanki trasy dostawy** `Chiny → Port Rotterdam (UE) → Poznań (PL) → Sklep Warszawa (PL)` z czasem bloku i weryfikacją IPFS dla każdego przystanku.
4. W paginowanej sekcji **„Powiązane komponenty”** (widoczne: Bateria, Rama, Silnik, Śrubki) klikamy **Baterię (`B-2026-0005`)**:
   - otwiera się paszport baterii z dedykowaną kartą **EU Battery Passport (LMT — 2023/1542)** (chemia NMC-811, 48 V / 500 Wh, klasa śladu węglowego B, % recyklingu Co/Li/Ni),
   - na osi czasu widać **transfer międzyfabryczny** między Fabryką A w Chinach a Fabryką B w Polsce,
   - u góry widoczne są **breadcrumbs**: `E-Bike B-2026-0006 › Bateria B-2026-0005`.
5. Z poziomu baterii klikamy **Śrubki (`B-2026-0001`)**:
   - breadcrumbs: `E-Bike B-2026-0006 › Bateria B-2026-0005 › Śrubki B-2026-0001`,
   - pełna historia produkcji i dostawy śrubek,
   - w sekcji **„Użyta w partiach”** widać jednocześnie `B-2026-0005` (Bateria) oraz `B-2026-0006` (E-Bike).
6. **Pokaz Instant Recall (akcja serwisowa):** uruchamiamy `demo-recall-and-tamper.sh` (lub klikamy „Ogłoś akcję serwisową” w panelu QA) na ogniwach `B-2026-0002`. System natychmiast wyznacza w górę drzewa dotknięte partie (`Ogniwa → Bateria B-2026-0005 → E-Bike B-2026-0006`), a po odświeżeniu paszportu e-bike'a na samej górze pojawia się czerwony alert z bezpośrednim linkiem do wadliwych ogniw.
7. **Pokaz Live Tamper Demo (odporność na fałszerstwo):** skrypt podmienia jedną wartość w raporcie/EU DPP, a przeglądarka natychmiast wyświetla alarm **`HASH MISMATCH`** z porównaniem hashu z blockchaina vs hashu obliczonego z podmienionego pliku.

---

## 6. Współpraca z obecnymi funkcjonalnościami projektu

| Funkcjonalność | Status przed tyg. 8 | Co się zmienia w tyg. 8 (DEC-18) |
|---|---|---|
| Etapy produkcji `0..3` i profile `profile*V1` | Zaimplementowane i przetestowane | **Bez zmian** — działają dla każdego `productType` |
| Dwa klucze QA na etapie 2 (`StageApproval`) | Zaimplementowane | **Bez zmian** — egzekwowane dla każdej partii (baterii, e-bike'a, śrubek) |
| Rejestr stacji (`stageMask`, `expiresAt`) | Zaimplementowane (`stageMask` 4-bitowy) | Rozszerzenie maski o bit 4 (`ALL_STAGES = 31`) dla stacji logistycznych |
| SIWE + RBAC (`OPERATOR`, `QA_INSPECTOR`) | Zaimplementowane | Bez zmian; `OPERATOR_ROLE` zyskuje dodatkowo `POST /batches/{batchId}/components` |
| Kubo IPFS + JCS + Keccak-256 w przeglądarce | Zaimplementowane | Reużyte 1:1 do weryfikacji `profileDeliveryV1` oraz `dppMetadata` |
| Indexer + `rewind` po reorgu | Zaimplementowane | Rozszerzenie o `TransitCheckpointRecorded`, `BatchComponentLinked` i `dppMetadataHash/Cid` |
| Paszport publiczny + skaner QR | Zaimplementowane | Dodanie kart EU DPP / Battery Passport LMT, przystanków dostawy i rekurencyjnej nawigacji po komponentach |
