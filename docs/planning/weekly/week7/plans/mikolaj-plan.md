# Mikołaj — tydzień 7

**Cel:** udowodniona odporność workera na restart i awarie Kubo/RPC, brak kolizji nonce w konkurencji, czystość migracji oraz pełna macierz auth/uprawnień.
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 7](../week7-plan.md), sekcja P7.2.
Wejście: [Twój tydzień 6](../../week6/plans/mikolaj-plan.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W7-04 [Plan:4.1/7.1] T017/T018/T027: testy i poprawki odporności `RelayerWorker` i `RelayerTransactionSender` na restart (po CID, po approval, po zapisie signed tx przed/po send — uzgodnienie tego samego `txHash` bez nowej transakcji) oraz na awarie Kubo i RPC (backoff, limit retry, jawny `FAILED`, brak pozornego sukcesu).
- [ ] W7-05 [Plan:7.1] T014/T018/T027: testy konkurencji i migracji na PostgreSQL: dwie stacje równolegle (jeden writer/nonce, brak kolizji nonce, `FOR UPDATE SKIP LOCKED`), wyścig idempotencji i reguły zastępowania oraz weryfikacja czystego łańcucha migracji Flyway `V1..V9+` (`FlywayMigrationIT`).
- [ ] W7-06 [Plan:2.1/7.1] T011/T027: pełna macierz testów auth i uprawnień: wygasły token, token po logout, idle timeout 30 min, replay challenge SIWE, cudzy `commandId`, brak `OPERATOR_ROLE`/`QA_INSPECTOR_ROLE`, odebranie roli QA przed wykonaniem etapu 2 oraz spójne `Problem Details`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W7-04: testy restartu po CID, approval i signed tx | brak podwójnej wysyłki |
| Wtorek | W7-04: awarie Kubo/RPC, timeout send i backoff | jawne błędy i odzysk |
| Środa | W7-05: konkurencja nonce i weryfikacja migracji `V1..V9+` | stabilna kolejka w PostgreSQL |
| Czwartek | W7-06: macierz auth/logout/idle/ról i `Problem Details` | domknięty dostęp `401`/`403` |
| Piątek | testy restartów z Robertem (W7-11), przegląd reorgu Adama | zamknięty odbiór P7.2 |

## Pliki i granice odpowiedzialności

`backend/src/main/java/pl/pz/supplyblockchain/infrastructure/queue/RelayerWorker.java`,
`infrastructure/blockchain/RelayerTransactionSender.java`, `application/`,
`infrastructure/persistence/`, `api/` oraz testy w `backend/src/test/`.
Nie modyfikować istniejących migracji `V1`–`V9`; ewentualną nową migrację uzgodnić
z Adamem, a zmiany kodów błędów z Kubą. Nie dodawać fee-bump ani drugiego indexera.

## Zależności i odbiór

W7-04 wymaga W6-04/W6-05; W7-05 wymaga `V9` (W6-01) i W6-06; W7-06 wymaga W6-04.
Przegląd: Adam dla transakcji/persistence, Kuba dla API, Robert dla scenariuszy.

Odbiór: restart między każdym krokiem zachowuje pojedyncze wykonanie, konkurencja
nie gubi ani nie koliduje nonce, czyste migracje i macierz auth przechodzą na
realnym PostgreSQL.
Kontrole według [testing](../../../../guides/testing.md).
Wymagania: REQ-002/004/005/006/007/012/013/014; mapowanie w planie wspólnym.

**Poza zakresem:** indexer, UI, fee-bump, Pinata i Amoy.
