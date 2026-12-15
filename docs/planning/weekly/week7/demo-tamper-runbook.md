# Runbook — Live Tamper Demo (tydzień 7, W7-10)

**Cel:** w ~1 minucie pokazać, że podmiana wartości w raporcie po zapisie jest wykrywana —
paszport w przeglądarce pokazuje czerwony alarm **`HASH MISMATCH`** z porównaniem hasha
z łańcucha i hasha policzonego z pliku. Skrypt: `simulator/scripts/demo-tamper.sh`.

**Wymagania:** działający stos (Anvil/Kubo/PostgreSQL) i backend z **ukończonym** etapem
partii (np. po `simulator/scripts/demo-local.sh` albo `demo-two-keys.sh`), venv symulatora,
`curl`, `jq`, `python3`, oraz uruchomiony frontend (Vite).

## Jak działa (dlaczego bramka tamper)

CID w IPFS jest adresowany **treścią**, więc nie da się podmienić bajtów pod tym samym CID
w Kubo. Skrypt:

1. pobiera oryginalny raport etapu z Kubo (`POST /api/v0/cat?arg=<cid>`),
2. podmienia **jedną** wartość pomiaru i liczy nowy hash (JCS + Keccak-256),
3. uruchamia lokalną **bramkę tamper** (proxy do bramki Kubo): dla **jednego** CID zwraca
   podmieniony raport, dla reszty — oryginał,
4. wypisuje oba hashe i instrukcję wskazania frontendu na bramkę.

Paszport pobiera raport przez `/ipfs/<cid>`, więc widzi raport niezgodny z `reportHash`
zdarzenia z łańcucha.

## Kroki

1. Uruchom (partia musi mieć ukończony etap; domyślnie etap `0`):
   ```bash
   simulator/scripts/demo-tamper.sh --batch-number B-2026-0001
   # opcje: --stage N, --port PORT, --dry-run
   ```
2. W drugim terminalu wskaż **raz** frontend na bramkę tamper i uruchom dev-serwer:
   ```bash
   echo 'IPFS_GATEWAY_URL=http://127.0.0.1:8099' >> frontend/.env
   cd frontend && npm run dev:https
   # alternatywa: VITE_IPFS_GATEWAY_URL=http://127.0.0.1:8099/ipfs
   ```
3. Otwórz paszport partii w przeglądarce:
   ```
   https://localhost:5173/passport/B-2026-0001
   ```
4. Oczekiwany wynik: czerwony panel **`HASH MISMATCH`** dla podmienionego etapu, z dwoma
   hashami (z łańcucha vs z pliku), różniące się znaki zaznaczone.
5. Zatrzymanie: `Ctrl-C` (skrypt sam gasi bramkę tamper). Po pokazie usuń linię
   `IPFS_GATEWAY_URL` z `frontend/.env`, aby paszport wrócił do prawdziwej bramki Kubo.

## Oczekiwany wynik (przykład)

```
hash w łańcuchu:  0x…   (reportHash zdarzenia)
hash z pliku:     0x…   (hash podmienionego raportu, inny)
paszport:         raport niezgodny -> HASH MISMATCH
```

## Uwagi i ograniczenia

- `--dry-run` sprawdza tylko zmienne i plan, **bez** sieci — nie jest dowodem demo.
- Bramka tamper słucha tylko na `127.0.0.1`; nie wystawiaj jej do sieci.
- Mechanizm wskazania frontendu na bramkę (env + restart Vite) to uzgodnienie z Kubą
  (właściciel frontendu). Alternatywa: tryb demo frontendu (`?demo=1`, `B-2026-0011`,
  `gatewayCase: 'tampered'`) — ale to nie jest podmiana realnego raportu.
- Nie edytujemy bazy ani plików backendu; podmiana dotyczy wyłącznie odpowiedzi bramki
  IPFS dla jednego CID.
