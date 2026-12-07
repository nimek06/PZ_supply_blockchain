# Publiczny paszport produktu

**Język:** TypeScript/TSX.

- `PassportPage.tsx`: partia i historia (`BatchHistory` z `features/batches`), bez portfela, przez numer albo QR
- `ReportIntegrity.tsx` i `useReportIntegrity.ts`: wynik sprawdzenia raportu pod każdym wpisem
- sama logika sprawdzenia jest w `lib/integrity/reportIntegrity.ts`, żeby korzystał z niej też panel QA

Wynik jest jeden z trzech: zgodny, niezgodny albo brak możliwości weryfikacji. Nic nie daje domyślnego sukcesu.
Raport to dane, nie HTML: tylko tekst i tabela pomiarów, bez linku do bramki.
Porównujemy z danymi zdarzenia z historii serwera; przeglądarka nie czyta logów z węzła sama.
Nie pokazujemy wewnętrznych poleceń, podpisów ani kandydatów `WAITING_FOR_QA`.
