# Mikołaj — tydzień 7

**Cel:** odporność workera na restart/awarie, konkurencja, migracje `V1..V9`, macierz auth oraz publikacja pełnego OpenAPI i schematów `DEC-18` (w tym `profileDeliveryV1` i Instant Recall).
**Status:** plan, nie raport wykonania.
Plan nadrzędny: [tydzień 7](../week7-plan.md), sekcja P7.2.
Wejście: [Twój tydzień 6](../../week6/plans/mikolaj-plan.md) i [DEC-18](../../../../decisions/decisions.md).
Zakres: [wariant 1 / DEC-17](../../../../decisions/local-blockchain-scope.md).

## Zadania

- [ ] W7-04 [Plan:4.1/7.1] T017/T018/T027: testy i poprawki odporności `RelayerWorker` i `RelayerTransactionSender` na restart (po CID, po approval, po zapisie signed tx przed/po send — ten sam `txHash`, bez duplikatów) oraz awarie Kubo/RPC (backoff, limit retry, jawny `FAILED`).
- [ ] W7-05 [Plan:7.1] T011/T014/T027: testy konkurencji (dwie stacje równolegle, brak kolizji nonce, `FOR UPDATE SKIP LOCKED`), czystych migracji Flyway `V1..V9` (`FlywayMigrationIT`) oraz pełnej macierzy auth/uprawnień (`401`/`403`, wygasły token, logout, idle timeout 30 min, replay SIWE, cudzy `commandId`, odebranie roli QA).
- [ ] W7-06 [Plan:8.2] T035: zaktualizować `shared/schemas/openapi.yaml` (oraz `telemetry.schema.json` / `eip712.json` z Robertem) pod pełny `DEC-18` + Instant Recall: `CreateBatchRequest` (`productType` `^[A-Z0-9_-]{2,32}$`, `componentBatchIds`, opcjonalne `dppMetadata`), `POST /batches/{batchId}/components`, `POST /batches/{batchId}/recall`, paginowane `GET /batches/{batchId}/components`, `/used-in`, `/recall-status`, `/impact`, `StageId` `0..4`, `DELIVERY`, `IN_TRANSIT`, oraz profil `profileDeliveryV1` (z opcjonalnymi `lat`/`lng` pod mapę) w `ebike-v1.json` i `ProfileValidator`.

## Plan dni

| Dzień | Co robisz | Wynik |
|---|---|---|
| Poniedziałek | W7-04: testy restartu po CID, approval i signed tx | brak podwójnej wysyłki |
| Wtorek | W7-04/W7-05: awarie Kubo/RPC i konkurencja nonce + `FlywayMigrationIT` | stabilna kolejka w PostgreSQL |
| Środa | W7-05/W7-06: macierz auth (`401`/`403`) + uzgodnienie OpenAPI z Adamem/Kubą | zamknięty dostęp + spójne DTO |
| Czwartek | W7-06: finalizacja `openapi.yaml`, `profileDeliveryV1` (`lat`/`lng`) i `ProfileValidator` | zamrożone API na tydzień 8 |
| Piątek | testy restartów z Robertem (W7-12), przegląd kontraktu Adama | zamknięty odbiór P7.2 |

## Pliki i granice odpowiedzialności

`shared/schemas/openapi.yaml`, `backend/src/main/resources/profiles/`,
`ProfileValidator.java`, `RelayerWorker.java`, `RelayerTransactionSender.java`,
`application/`, `api/` oraz testy w `backend/src/test/`.
Nie modyfikować `V1`–`V9`; migracja `V10` i implementacja usług `DEC-18` wchodzą w tyg. 8.

## Zależności i odbiór

W7-06 odblokowuje Kubę (`W7-09` `schema.gen.ts` i cały tydzień 8) oraz Roberta (`W7-11`).
Przegląd: Adam dla kontraktu/SQL, Kuba dla OpenAPI, Robert dla schematów.
Odbiór: restarty, konkurencja i auth przechodzą na realnym PostgreSQL, a OpenAPI i
`profileDeliveryV1` są opublikowane i zwalidowane.
Wymagania: REQ-002/003/004/005/006/007/012/013/014.

**Poza zakresem:** implementacja workera `DEC-18` (tydzień 8), indexer, UI, Amoy i Pinata.
