# Kuba — tydzień 8

**Cel:** karty **EU DPP (ESPR + Battery Passport LMT)**, **interaktywna mapa trasy dostawy**, rekurencyjna nawigacja po dowolnej liczbie części (`E-Bike → Bateria → Śrubki`) oraz **baner Instant Recall** w GUI.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 8](../week8-plan.md), sekcja P8.3.
Wejście: [Twój tydzień 7](../../week7/plans/kuba-plan.md) (gotowe `schema.gen.ts` z `W7-09`) i [schemat EU DPP](../../../../project/ebike-dpp-scenario.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W8-07 [Plan:8.2] T036: rozbudować panel operatora (`CreateBatchPanel.tsx` + akcje na partii): pole `productType` z podpowiedziami (`EBIKE`, `BATTERY`, `FRAME`, `MOTOR`, `CELLS`, `SCREWS`) i dowolnym własnym kodem, dynamiczna lista części + dopinanie kolejnych do otwartej partii, opcjonalny szablon `dppMetadata` oraz dialog **akcji serwisowej (`Recall`)** z podglądem dotkniętych partii (`/impact`).
- [ ] W8-08 [Plan:8.2] T036: rozbudować `PassportPage.tsx` i `BatchTimeline.tsx` o **karty EU DPP (ESPR 2024/1781) i EU Battery Passport LMT (2023/1542)** (ze zweryfikowanym hashem `dppMetadata` z IPFS) oraz **interaktywną mapę trasy dostawy** (np. lekka mapa Leaflet/SVG rysująca trasę `Chiny → Port Rotterdam → Poznań → Warszawa` i transfery międzyfabryczne na podstawie `lat`/`lng` ze zweryfikowanych raportów IPFS).
- [ ] W8-09 [Plan:8.2] T036: dodać w `PassportPage.tsx` paginowaną i filtrowalną sekcję **„Powiązane komponenty”** z rekurencyjnym przejściem (`E-Bike → Bateria → Śrubki`) i **breadcrumbs**, sekcję **„Użyta w partiach”** (`/used-in`) oraz czerwony **baner Instant Recall** (gdy partia lub którykolwiek jej komponent jest `RECALLED`); testy komponentów + zielone `lint`/`test`/`build`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W8-07: formularz dowolnych części/EU DPP i dialog `Recall` | kompletny panel operatora |
| Wtorek | W8-08: karty EU DPP (ESPR) i Battery Passport LMT z weryfikacją IPFS | paszport zgodny ze wzorcem UE |
| Środa | W8-08: interaktywna mapa trasy dostawy i transferów międzyfabrycznych | wizualna trasa na mapie |
| Czwartek | W8-09: rekurencyjna genealogia, breadcrumbs, baner Recall i testy | zielony frontend w CI |
| Piątek | integracja z realnym API i odbiór w przeglądarce z Robertem | gotowe demo prezentacyjne |

## Pliki i granice odpowiedzialności

`frontend/src/features/operator/`, `frontend/src/features/passport/`,
`frontend/src/features/batches/`, `frontend/src/components/timeline/`,
komponent mapy oraz testy w `frontend/`.
Raporty IPFS i `dppMetadata` traktuj wyłącznie jako dane JSON (nigdy HTML) i zawsze
pokazuj jawny wynik weryfikacji hashu.

## Zależności i odbiór

Bazuje na `schema.gen.ts` z `W7-09`; integracja na żywo korzysta z `W8-02`/`W8-03`/`W8-06`.
Odbiór: bez portfela paszport e-bike'a pokazuje EU DPP, mapę 4 przystanków, rekurencyjne
przejście `E-Bike → Bateria (LMT) → Śrubki` oraz czerwony baner akcji serwisowej po
wywołaniu `Recall` na ogniwach.
Wymagania: REQ-003/007/008/009/010/012.

**Poza zakresem:** GPS w czasie rzeczywistym, Amoy i backend.
