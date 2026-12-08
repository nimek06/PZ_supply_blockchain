# Kuba — tydzień 8

**Cel:** oś czasu wieloprzystankowej dostawy (`Chiny → Port UE → Polska → Sklep`) i rekurencyjna, paginowana genealogia **dowolnej liczby części** (np. e-bike → bateria → śrubki) w publicznym paszporcie GUI.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 8](../week8-plan.md), sekcja P8.3.
Wejście: [Twój tydzień 7](../../week7/plans/kuba-plan.md) i [DEC-18](../../../../decisions/decisions.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W8-07 [Plan:8.2] T036: zregenerować `frontend/src/lib/api/schema.gen.ts` z zaktualizowanego `openapi.yaml` i rozszerzyć `CreateBatchPanel.tsx` o pole `productType` z podpowiedziami (`EBIKE`, `BATTERY`, `FRAME`, `MOTOR`, `SCREWS`) i dowolnym własnym kodem części, dynamiczną listę dowolnej liczby powiązanych partii komponentów oraz dopinanie kolejnych części do otwartej partii.
- [ ] W8-08 [Plan:8.2] T036: rozbudować `PassportPage.tsx`, `BatchTimeline.tsx` i `StageTimelineItem.tsx` o checkpointy transportu (`IN_TRANSIT`, w tym transfery międzyfabryczne między etapami produkcji) i etap 4 (`DELIVERY` → `DELIVERED`): wyświetlanie kolejnych przystanków trasy z lokalizacją, krajem, fabryką docelową/przewoźnikiem odczytanymi ze zweryfikowanego raportu IPFS (z jawnym wynikiem weryfikacji hashu i czasem bloku).
- [ ] W8-09 [Plan:8.2] T036: dodać w `PassportPage.tsx` paginowaną i filtrowalną (po `productType` / numerze) sekcję **„Powiązane komponenty”** z **rekurencyjnym przejściem** na dowolną głębokość (np. `E-Bike → Bateria → Śrubki`), ścieżką nawigacji (**breadcrumbs**) oraz sekcją **„Użyta w partiach”** (`/used-in`, wiele-do-wielu), bez portfela, z testami komponentów i zielonym `lint`/`test`/`build`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W8-07: uzgodnienie DTO z Mikołajem i projekt widoku trasy/komponentów | spójny UX paszportu |
| Wtorek | W8-07/W8-08: `npm run gen:api`, formularz tworzenia i oś czasu `DELIVERY` | obsługa etapu 4 w UI |
| Środa | W8-08/W8-09: wyświetlanie przystanków z IPFS i klikalne linki e-bike ↔ bateria | pełna nawigacja paszportu |
| Czwartek | W8-09: testy komponentów (w tym błędny hash checkpointu) i `lint`/`test`/`build` | zielony frontend w CI |
| Piątek | integracja z realnym API i odbiór w przeglądarce z Robertem | działające demo e-bike → bateria |

## Pliki i granice odpowiedzialności

`frontend/src/lib/api/schema.gen.ts`, `frontend/src/features/operator/`,
`frontend/src/features/passport/`, `frontend/src/features/batches/`,
`frontend/src/components/timeline/` oraz testy w `frontend/`.
Korzystaj wyłącznie z `shared/schemas/openapi.yaml`; raporty checkpointów traktuj
jako dane JSON (nigdy HTML) i zawsze pokazuj jawny wynik weryfikacji hashu.

## Zależności i odbiór

W8-07 wymaga W8-04 (OpenAPI); W8-08 i W8-09 wymagają W8-03 (publiczne API Adama)
do odbioru na realnych danych. Przegląd: Robert dla UX, Mikołaj dla OpenAPI,
Adam dla odczytu historii.

Odbiór: w przeglądarce bez portfela paszport e-bike'a pokazuje wszystkie przystanki
trasy z weryfikacją IPFS, a paginowana lista komponentów pozwala rekurencyjnie
przejść przez dowolną liczbę części (np. `E-Bike → Bateria → Śrubki`) z pełną
historią produkcji i transportu każdej z nich.
Kontrole według [testing](../../../../guides/testing.md).
Wymagania: REQ-003/007/008/009/010/012; mapowanie w planie wspólnym.

**Poza zakresem:** mapa GPS w czasie rzeczywistym, Amoy i backend.
