# Oś czasu produkcji

**Język:** TypeScript/TSX.

Pliki: `BatchTimeline.tsx`, `StageTimelineItem.tsx`, `attempts.ts` (numer próby etapu); testy są przy `features/batches/BatchHistory` i w paszporcie.
Dodatkowa treść pod wpisem (np. wynik weryfikacji raportu) przychodzi przez `renderEntryExtra`, oś czasu sama nic nie pobiera.
Przyjmij typowaną historię i osobny status oczekującego polecenia.
Pokazuj etap, stację, czas, rezultat, CID, reportHash i odnośnik do transakcji
w zakresie przewidzianym dla publicznego użytkownika.

Sortowanie jest stabilne według pozycji logu, nie lokalnego czasu przeglądarki.
Nie oznaczaj pending jako completed. Obsłuż brak historii, błąd odczytu,
nieaktualną projekcję oraz błąd integralności raportu.
Nie pobieraj historii bezpośrednio z komponentu; query hook należy do batches.
