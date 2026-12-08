# Kuba — tydzień 7

**Cel:** prezentacja wszystkich stanów awarii w UI, czytelny panel **Tamper Detection** (pod Live Tamper Demo), E2E `0..3`, dostępność i regeneracja `schema.gen.ts` pod tydzień 8.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 7](../week7-plan.md), sekcja P7.3.
Wejście: [Twój tydzień 6](../../week6/plans/kuba-plan.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W7-07 [Plan:5.1/7.1] T022/T023/T027: prezentacja awarii i stanów przejściowych w UI: `503 DEPENDENCY_UNAVAILABLE`, błąd sieci, `stale=true`, `FAILED` z `retryAllowedAfter`, `409 STAGE_ALREADY_PENDING`, `410 CANDIDATE_EXPIRED`, `400 CURSOR_STALE` (ponowne wczytanie historii), `401` oraz zmiana konta/sieci w portfelu — bez pozornego sukcesu.
- [ ] W7-08 [Plan:6.1/7.1] T025/T027: domknięcie testów UI/E2E paszportu `0..3` i dodanie wyraźnego widoku **Tamper Detection** w `PassportPage.tsx` (porównanie hashu oczekiwanego z blockchaina vs hashu obliczonego z podmienionego JSON z IPFS przy `HASH MISMATCH`, trzy stany weryfikacji) oraz test QR/HTTPS na telefonie (lub jawna blokada).
- [ ] W7-09 [Plan:5.1/8.2] T025/T036: przegląd dostępności (klawiatura, focus, `role="status"`/`aria-live`, kontrast) i responsywności (mobile/tablet) oraz regeneracja `frontend/src/lib/api/schema.gen.ts` z zaktualizowanego `openapi.yaml` (`W7-06`); zielone `lint`, `vitest --run` i `build`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W7-07: obsługa `503`, błędu sieci, `stale` i `CURSOR_STALE` | czytelne stany awarii |
| Wtorek | W7-07/W7-08: `401`/portfel + panel porównania hashy Tamper Detection | gotowe UI pod Live Tamper Demo |
| Środa | W7-08: testy E2E paszportu, złego JSON i awarii Kubo | pokryte wszystkie 3 stany weryfikacji |
| Czwartek | W7-09: a11y, mobile + `npm run gen:api` po W7-06 | zsynchronizowane typy TS na tydzień 8 |
| Piątek | odbiór Tamper Demo i awarii z Robertem (W7-12) | zamknięty odbiór P7.3 |

## Pliki i granice odpowiedzialności

`frontend/src/features/`, `frontend/src/components/`, `frontend/src/lib/api/schema.gen.ts`,
`frontend/tests/` oraz `frontend/README.md`.
Korzystaj wyłącznie z `shared/schemas/openapi.yaml`; nie pokazuj podpisów ani danych
prywatnych w paszporcie.

## Zależności i odbiór

W7-09 (`schema.gen.ts`) wymaga W7-06 (OpenAPI Mikołaja) i odblokowuje cały tydzień 8.
Przegląd: Robert dla UX/E2E, Mikołaj dla OpenAPI i błędów API.
Odbiór: podmiana JSON w Live Tamper Demo daje jawny alarm `HASH MISMATCH` z porównaniem
hashy, awarie nie udają sukcesu, widoki są dostępne i responsywne, a `schema.gen.ts`
zaktualizowane.
Wymagania: REQ-003/007/008/009/010/012/014.

**Poza zakresem:** mapa trasy, EU DPP i Instant Recall UI (tydzień 8), Amoy i backend.
