# Kuba — tydzień 6

**Cel:** operator QA podpisuje approval w GUI, a publiczny paszport jawnie weryfikuje raporty.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 6](../week6-plan.md), sekcja P6.3.
Wejście: [Twój tydzień 5](../../week5/plans/kuba-plan.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W6-07 [Plan:5.1] T023: zaimplementować `QaPage.tsx`: chronioną listę i szczegóły kandydatów (loading, pusto, błąd, stale), raport z CID/hash/deadline, `signTypedData` `StageApproval` (`typedData.ts`, `lib/blockchain/contract.ts`), `POST approval` i polling do `CONFIRMED`. Sprawdzać sieć 31337 i adres kontraktu, różny adres operatora i stacji, odrzucenie przez portfel, zgodność z sesją, wygaśnięcie oraz `409/410/403`. Nie pokazywać podpisów stacji. Testy z podstawionym portfelem i wektora zgodnego z `signatureVector.test.ts`.
- [ ] W6-08 [Plan:6.1] T025: w `PassportPage` pobrać raport po CID z bramki `/ipfs`, policzyć JCS + Keccak-256 (`reportIntegrity.ts`) i porównać z `reportHash` z łańcucha; sprawdzić `batchId = keccak256(numer)`. Jawne wyniki: **zgodny**, **niezgodny**, **brak możliwości weryfikacji** (timeout, błąd bramki, nie-JSON, zbyt duży raport). Raport jako tekst/JSON, bez linku do bramki i bez HTML. Testy: zgodny, zmieniony bajt, timeout, zły JSON, CID v0/v1.
- [ ] W6-09 [Plan:6.1] T025: domknąć paszport: oś czasu `COMPLETED`/`REJECTED` (także kilka prób), czas bloku (W6-01), stacja i operator QA (W6-02), `stale`/pusto/404, QR (`BatchQrCode`, skaner) i układ mobilny. Sprawdzić QR i HTTPS na telefonie, zapisać wynik albo blokadę. W operatorze pokazać `FAILED` z `retryAllowedAfter` i komunikat `STAGE_ALREADY_PENDING`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W6-07: lista, szczegóły i podpis na fixture'ach | ekran QA z podpisem |
| Wtorek | W6-07: API Mikołaja, błędy portfela i wygasanie | prawdziwy approval |
| Środa | W6-08: pobieranie raportu, JCS/Keccak | trzy wyniki weryfikacji |
| Czwartek | W6-08/W6-09: oś czasu i dane Adama | pełna historia z czasem |
| Piątek | W6-09: QR, mobile, telefon; integracja z Robertem | pokaz etapu 2 i paszportu |

## Pliki i granice odpowiedzialności

`frontend/src/features/qa/`, `frontend/src/features/passport/`,
`frontend/src/features/operator/`, `frontend/src/features/batches/`,
`frontend/src/components/timeline/`, `frontend/src/components/qr/`,
`frontend/src/lib/api/`, `frontend/src/lib/blockchain/`, `frontend/tests/`.
Korzystaj z `shared/schemas/openapi.yaml`; kontrakt approval uzgodnij z Mikołajem,
odczyt historii z Adamem. Nie wymyślaj formatów i nie używaj fixture'ów jako wyniku E2E.
Nie ujawniaj prywatnych danych. Aktualizuj `frontend/README.md` (portfel, QR, weryfikacja).

## Zależności i odbiór

W6-07 odbieraj na API po W6-04. W6-08 korzysta z danych z W6-02, W6-09
z czasu z W6-01 i statusów z W6-06. Przegląd: Robert dla UX, Mikołaj dla API,
Adam dla odczytu.

Odbiór: operator QA podpisuje i widzi `CONFIRMED`; bez portfela paszport pokazuje
wszystkie wpisy, a każdy raport jawny wynik weryfikacji; mobile działa lub
ma udokumentowaną blokadę. Testy komponentów oraz build/type-check według
[testing](../../../../guides/testing.md).
Wymagania: REQ-003/005/007/008/009/010/012/014.

**Poza zakresem:** panel zarządzania certyfikatami, link do bramki IPFS, Amoy i weryfikacja na łańcuchu z poziomu przeglądarki.
