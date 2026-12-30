#!/usr/bin/env bash
# Live Tamper Demo JEDNĄ komendą (tydzień 7, W7-10):
# podmienia jedną wartość w raporcie etapu i pokazuje w przeglądarce alarm
# `HASH MISMATCH` (hash z łańcucha != hash policzony z podmienionego pliku).
#
# Jak to działa: CID jest adresowany treścią, więc nie da się podmienić bajtów
# pod tym samym CID w Kubo. Skrypt uruchamia lokalną bramkę (proxy do bramki
# Kubo), która dla JEDNEGO CID zwraca podmieniony raport, a dla reszty - oryginał.
# Paszport pobiera raport przez `/ipfs/<cid>`, więc po wskazaniu frontendu na tę
# bramkę widzi raport niezgodny z hashem zapisanym w łańcuchu.
#
# Wymaga: stosu (Anvil/Kubo/PostgreSQL), backendu z ukończonym etapem oraz
# uruchomionego frontendu. Skrypt sam pobiera raport z Kubo i liczy oba hashe.
#
# Użycie:
#   ./demo-tamper.sh --batch-number B-2026-0001 [--stage 0]
#   ./demo-tamper.sh --batch-number B-2026-0001 --dry-run   # bez sieci
#
# Po starcie wskaż frontend na bramkę tamper (raz):
#   w frontend/.env ustaw IPFS_GATEWAY_URL=http://127.0.0.1:8099 i uruchom `npm run dev:https`
#   (albo VITE_IPFS_GATEWAY_URL=http://127.0.0.1:8099/ipfs) i otwórz paszport partii.
# Zatrzymanie: Ctrl-C.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SIMULATOR_DIR="$REPO_ROOT/simulator"
SIM_PYTHON="$SIMULATOR_DIR/.venv/bin/python"

BACKEND_URL="${BACKEND_URL:-http://127.0.0.1:8080}"
KUBO_API_URL="${KUBO_API_URL:-http://127.0.0.1:5001}"
KUBO_GATEWAY_URL="${KUBO_GATEWAY_URL:-http://127.0.0.1:8081}"
TAMPER_PORT="${TAMPER_PORT:-8099}"
FRONTEND_URL="${FRONTEND_URL:-https://localhost:5173}"
BATCH_NUMBER="${BATCH_NUMBER:-}"
STAGE="${STAGE:-0}"

DRY_RUN=0
while [ $# -gt 0 ]; do
  case "$1" in
    --batch-number) BATCH_NUMBER="${2:-}"; shift 2 ;;
    --stage) STAGE="${2:-}"; shift 2 ;;
    --port) TAMPER_PORT="${2:-}"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    -h | --help) sed -n '2,30p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "error: nieznana opcja: $1 (użyj --help)" >&2; exit 1 ;;
  esac
done

fail() { echo "error: $*" >&2; exit 1; }
step() { echo; echo "===== $* ====="; }

command -v curl >/dev/null 2>&1 || fail "brak curl"
command -v jq >/dev/null 2>&1 || fail "brak jq"
command -v python3 >/dev/null 2>&1 || fail "brak python3"
[ -x "$SIM_PYTHON" ] || fail "brak venv symulatora ($SIMULATOR_DIR/.venv)"

if [ "$DRY_RUN" = "1" ]; then
  echo "[dry-run] partia ${BATCH_NUMBER:-<brak>}, etap $STAGE"
  echo "[dry-run] bramka tamper: http://127.0.0.1:$TAMPER_PORT (proxy -> $KUBO_GATEWAY_URL)"
  echo "[dry-run] OK (podmiana raportu wymaga realnego stosu i Kubo)"
  exit 0
fi

[ -n "$BATCH_NUMBER" ] || fail "podaj --batch-number B-RRRR-NNNN (partia z ukończonym etapem)"

step "1/4 odczyt partii i historii"
BID="$(curl -fsS "$BACKEND_URL/api/v1/batch-numbers/$BATCH_NUMBER" | jq -r .batchId)"
[ -n "$BID" ] && [ "$BID" != "null" ] || fail "backend nie zna partii $BATCH_NUMBER"
ENTRY="$(curl -fsS "$BACKEND_URL/api/v1/batches/$BID/history" \
  | jq -c --argjson stage "$STAGE" '[.items[] | select(.stageId == $stage)] | first')"
[ "$ENTRY" != "null" ] && [ -n "$ENTRY" ] || fail "brak etapu $STAGE w historii partii $BATCH_NUMBER"
CID="$(jq -r .cid <<<"$ENTRY")"
ONCHAIN_HASH="$(jq -r .reportHash <<<"$ENTRY")"
echo "partia:   $BATCH_NUMBER ($BID)"
echo "etap:     $STAGE"
echo "CID:      $CID"
echo "hash on-chain: $ONCHAIN_HASH"

step "2/4 pobranie i podmiana raportu z Kubo"
WORKDIR="$(mktemp -d)"
TAMPER_FILE="$WORKDIR/tampered-report.json"
GATEWAY_PY="$WORKDIR/tamper_gateway.py"
curl -fsS -X POST "$KUBO_API_URL/api/v0/cat?arg=$CID" -o "$WORKDIR/original-report.json" \
  || fail "nie udało się pobrać raportu z Kubo ($CID)"
TAMPER_HASH="$("$SIM_PYTHON" - "$WORKDIR/original-report.json" "$TAMPER_FILE" <<'PY'
import json, sys
from pathlib import Path
from supply_chain_simulator.canonical import canonical_bytes, keccak256_hex

source, target = Path(sys.argv[1]), Path(sys.argv[2])
report = json.loads(source.read_text(encoding="utf-8"))
measurements = report.get("measurements") or {}


def _tamper(value):
    """Zmienia jedną wartość tak, by zmienił się hash (JCS), a typ pozostał sensowny."""
    if isinstance(value, bool):
        return not value
    if isinstance(value, (int, float)):
        return value + 1
    if isinstance(value, str):
        return value + "-tampered"
    return None


# Preferuj pole liczbowe (np. lat/lng przystanku), potem tekstowe, na końcu bool.
changed = False
for candidate in ("lat", "lng"):
    if isinstance(measurements.get(candidate), (int, float)) and not isinstance(
        measurements.get(candidate), bool
    ):
        measurements[candidate] = measurements[candidate] + 1
        changed = True
        break
if not changed:
    for key, value in measurements.items():
        replacement = _tamper(value)
        if replacement is not None:
            measurements[key] = replacement
            changed = True
            break
if not changed:
    raise SystemExit("nie znaleziono pola do podmiany w raporcie")

report["measurements"] = measurements
target.write_text(canonical_bytes(report).decode("utf-8"), encoding="utf-8")
print(keccak256_hex(canonical_bytes(report)))
PY
)"
echo "hash podmienionego pliku: $TAMPER_HASH"
[ "$TAMPER_HASH" != "$ONCHAIN_HASH" ] || fail "podmiana nie zmieniła hasha - wybierz inny etap"
echo "OK: hashe się różnią -> paszport pokaże HASH MISMATCH"

step "3/4 start bramki tamper na porcie $TAMPER_PORT"
cat > "$GATEWAY_PY" <<'PY'
import http.server
import os
import urllib.error
import urllib.request

TARGET_CID = os.environ["TAMPER_CID"]
TAMPER_FILE = os.environ["TAMPER_FILE"]
UPSTREAM = os.environ["TAMPER_UPSTREAM"].rstrip("/")
PORT = int(os.environ["TAMPER_PORT"])
PREFIX = "/ipfs/"


class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):  # noqa: N802 (API http.server)
        if not self.path.startswith(PREFIX):
            self.send_error(404, "tylko /ipfs/<cid>")
            return
        cid = self.path[len(PREFIX):].split("/", 1)[0]
        if cid == TARGET_CID:
            body = open(TAMPER_FILE, "rb").read()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        try:
            with urllib.request.urlopen(f"{UPSTREAM}{self.path}", timeout=10) as upstream:
                body = upstream.read()
                self.send_response(upstream.status)
                self.send_header(
                    "Content-Type", upstream.headers.get("Content-Type", "application/octet-stream")
                )
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
        except urllib.error.HTTPError as error:
            self.send_error(error.code, "bramka Kubo")
        except urllib.error.URLError:
            self.send_error(502, "bramka Kubo niedostępna")

    def log_message(self, *args):  # cisza: bez logu każdego żądania
        pass


http.server.ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
PY

TAMPER_CID="$CID" TAMPER_FILE="$TAMPER_FILE" TAMPER_UPSTREAM="$KUBO_GATEWAY_URL" \
  TAMPER_PORT="$TAMPER_PORT" python3 "$GATEWAY_PY" &
GATEWAY_PID=$!
cleanup() { kill "$GATEWAY_PID" 2>/dev/null || true; rm -rf "$WORKDIR"; }
trap cleanup EXIT INT TERM
sleep 1
kill -0 "$GATEWAY_PID" 2>/dev/null || fail "bramka tamper nie wystartowała (port $TAMPER_PORT zajęty?)"

served_hash="$("$SIM_PYTHON" - "$TAMPER_PORT" "$CID" <<'PY'
import json, sys, urllib.request
from supply_chain_simulator.canonical import canonical_bytes, keccak256_hex
port, cid = sys.argv[1], sys.argv[2]
with urllib.request.urlopen(f"http://127.0.0.1:{port}/ipfs/{cid}", timeout=5) as response:
    report = json.loads(response.read().decode("utf-8"))
print(keccak256_hex(canonical_bytes(report)))
PY
)"
[ "$served_hash" = "$TAMPER_HASH" ] || fail "bramka tamper zwraca inny hash niż podmieniony plik"
echo "OK: bramka tamper zwraca podmieniony raport (hash $served_hash)"

step "4/4 pokaz w przeglądarce"
echo "1) Wskaż frontend na bramkę tamper (raz, potem restart dev-serwera):"
echo "     echo 'IPFS_GATEWAY_URL=http://127.0.0.1:$TAMPER_PORT' >> $REPO_ROOT/frontend/.env"
echo "     (albo VITE_IPFS_GATEWAY_URL=http://127.0.0.1:$TAMPER_PORT/ipfs)"
echo "2) Otwórz paszport partii:"
echo "     $FRONTEND_URL/passport/$BATCH_NUMBER"
echo "3) Oczekiwany wynik etapu $STAGE: czerwony panel HASH MISMATCH"
echo "     hash w łańcuchu:  $ONCHAIN_HASH"
echo "     hash z pliku:     $TAMPER_HASH"
echo
echo "Bramka tamper działa na 127.0.0.1:$TAMPER_PORT (Ctrl-C, aby zatrzymać)."
wait "$GATEWAY_PID"
