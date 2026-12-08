# Kuba — tydzień 7

**Cel:** jawna i czytelna prezentacja wszystkich awarii w UI, domknięte testy E2E/paszportu oraz przegląd dostępności i responsywności.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 7](../week7-plan.md), sekcja P7.3.
Wejście: [Twój tydzień 6](../../week6/plans/kuba-plan.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W7-07 [Plan:5.1/7.1] T022/T023/T027: prezentacja awarii i stanów przejściowych w UI: `503 DEPENDENCY_UNAVAILABLE`, błąd sieci, `stale=true`, `FAILED` z `retryAllowedAfter`, `409 STAGE_ALREADY_PENDING`, `410 CANDIDATE_EXPIRED`, `400 CURSOR_STALE` (ponowne wczytanie historii), `401` (wygaśnięcie/wylogowanie sesji) oraz zmiana konta/sieci w portfelu — bez pozornego sukcesu.
- [ ] W7-08 [Plan:6.1/7.1] T025/T027: domknięcie testów UI i E2E paszportu oraz panelu operatora/QA: pełna partia `0..3`, odrzucenie, trzy stany weryfikacji raportu (zgodny, niezgodny po podstawieniu złego JSON, brak możliwości weryfikacji przy awarii Kubo) oraz test QR/HTTPS na telefonie (lub jawnie opisana blokada).
- [ ] W7-09 [Plan:5.1/6.1] T022/T023/T025: przegląd dostępności (klawiatura, focus, etykiety formularzy, `role="status"`/`aria-live`, kontrast) i responsywności (mobile/tablet) na wszystkich ekranach; zielone `lint`, `vitest --run` i `build`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W7-07: obsługa `503`, błędu sieci, `stale` i `CURSOR_STALE` | czytelne stany awarii |
| Wtorek | W7-07: `401`, zmiana konta/sieci, `FAILED`/`409`/`410` | spójne komunikaty operatora i QA |
| Środa | W7-08: testy E2E paszportu, złego JSON i awarii Kubo | pokryte wszystkie stany weryfikacji |
| Czwartek | W7-09: przegląd accessibility, mobile i test QR/HTTPS | dostępne i responsywne widoki |
| Piątek | poprawki po odbiorze macierzy z Robertem (W7-11) | zamknięty odbiór P7.3 |

## Pliki i granice odpowiedzialności

`frontend/src/features/`, `frontend/src/components/`, `frontend/src/app/`,
`frontend/src/lib/api/`, `frontend/tests/` oraz `frontend/README.md`.
Korzystaj z `shared/schemas/openapi.yaml` i wygenerowanego `schema.gen.ts`.
Nie ujawniaj podpisów ani danych prywatnych; nie przedstawiaj fixture'ów ani
braku weryfikacji jako potwierdzonego raportu.

## Zależności i odbiór

W7-07 i W7-08 wymagają gotowych widoków W6-07..W6-09 oraz kodów błędów z W6-06;
W7-09 domyka całość przed odbiorem W7-11. Przegląd: Robert dla UX/E2E, Mikołaj
dla kontraktu błędów API.

Odbiór: podstawienie złego JSON w paszporcie daje jawny błąd integralności,
awaria Kubo/API nie udaje sukcesu, `CURSOR_STALE` pozwala przeładować historię,
widoki działają z klawiatury i na mobile, a `lint`/`test`/`build` przechodzą.
Kontrole według [testing](../../../../guides/testing.md).
Wymagania: REQ-008/009/010/012/014; mapowanie w planie wspólnym.

**Poza zakresem:** PWA, panel zarządzania certyfikatami, Amoy i backend.
