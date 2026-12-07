#!/usr/bin/env bash
# Komenda operatora QA: zatwierdzenie kandydata (etap 2) podpisem `StageApproval`.
# Operator NIE płaci gazu - transakcję `completeStage` (z dwoma podpisami) wysyła
# relayer. Ten skrypt tylko loguje operatora (SIWE), odczytuje kandydata i wysyła
# `POST /api/v1/qa/candidates/{commandId}/approval`; nic nie zmienia w bazie ręcznie.
#
# Wymaga backendu z zaimplementowanym `POST .../approval` (W6-04) oraz workera/relayera
# i indexera, żeby polecenie przeszło dalej do CONFIRMED.
#
# Użycie:
#   BACKEND_URL=... VERIFYING_CONTRACT=0x... QA_KEY=<plik> ./run-approve.sh \
#     --command-id <uuid>
#   ... ./run-approve.sh --command-id <uuid> --dry-run
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SIMULATOR_DIR="$REPO_ROOT/simulator"

BACKEND_URL="${BACKEND_URL:-http://127.0.0.1:8080}"
CHAIN_ID="${CHAIN_ID:-31337}"
VERIFYING_CONTRACT="${VERIFYING_CONTRACT:-}"
QA_KEY="${QA_KEY:-}"

COMMAND_ID=""
DRY_RUN=0

fail() { echo "error: $*" >&2; exit 1; }

usage() {
  cat <<'HELP'
Zatwierdza kandydata QA (etap kontroli) podpisem StageApproval operatora zmiany.
Operator nie płaci gazu; transakcję wysyła relayer.

Użycie:
  BACKEND_URL=... VERIFYING_CONTRACT=0x... QA_KEY=<plik> \
    ./run-approve.sh --command-id <uuid> [--dry-run]

Opcje:
  --command-id <uuid>   identyfikator polecenia kandydata (WAITING_FOR_QA) (wymagane)
  --dry-run             sprawdzenie konfiguracji, bez sieci
  -h, --help            ta pomoc

Zmienne: BACKEND_URL, CHAIN_ID, VERIFYING_CONTRACT, QA_KEY. Klucz QA zostaje
poza repozytorium; skrypt nie wypisuje klucza, tylko adres operatora.
HELP
}

while [ $# -gt 0 ]; do
  case "$1" in
    --command-id) COMMAND_ID="${2:-}"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    -h | --help) usage; exit 0 ;;
    *) fail "nieznana opcja: $1 (użyj --help)" ;;
  esac
done

[ -n "$COMMAND_ID" ] || { usage >&2; fail "podaj --command-id (uuid kandydata)"; }
[ -n "$VERIFYING_CONTRACT" ] || fail "ustaw VERIFYING_CONTRACT (adres z shared/deployments/)"
[ -n "$QA_KEY" ] || fail "ustaw QA_KEY (plik klucza operatora QA, 0600)"
[ -f "$QA_KEY" ] || fail "brak pliku klucza QA: $QA_KEY"
[ -x "$SIMULATOR_DIR/.venv/bin/python" ] || fail "brak venv symulatora ($SIMULATOR_DIR/.venv)"

QA_KEY="$(realpath "$QA_KEY")"

if [ "$DRY_RUN" = "1" ]; then
  echo "dry-run: approve kandydata $COMMAND_ID, backend $BACKEND_URL, chainId $CHAIN_ID" >&2
  echo "dry-run: klucz QA $QA_KEY, verifyingContract $VERIFYING_CONTRACT" >&2
  echo "dry-run: OK (plan approve bez sieci)"
  exit 0
fi

echo "== health backendu =="
curl -fsS "$BACKEND_URL/actuator/health" >/dev/null || fail "backend nie odpowiada na $BACKEND_URL/actuator/health"

echo "== approve kandydata $COMMAND_ID (operator QA) ==" >&2
( cd "$SIMULATOR_DIR" && .venv/bin/python -m supply_chain_simulator \
    --approve-candidate "$COMMAND_ID" \
    --backend-url "$BACKEND_URL" --chain-id "$CHAIN_ID" \
    --verifying-contract "$VERIFYING_CONTRACT" --qa-key "$QA_KEY" )

echo "== stan partii (ręcznie) =="
echo "curl -sS $BACKEND_URL/api/v1/qa/candidates/$COMMAND_ID | jq ."
