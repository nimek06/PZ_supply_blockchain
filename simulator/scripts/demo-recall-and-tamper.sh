#!/usr/bin/env bash
# Instant Recall + Live Tamper JEDNĄ komendą (tydzień 8, W8-11):
#   1) ogłasza akcję serwisową (RECALLED) na partii ogniw (domyślnie B-2026-0002),
#   2) weryfikuje propagację w górę drzewa (Ogniwa -> Bateria -> E-Bike) przez
#      GET .../impact i GET .../recall-status,
#   3) wypisuje instrukcję pokazu Live Tamper (HASH MISMATCH) na raporcie / EU DPP.
#
# Zakłada, że stos (Anvil/Kubo/PostgreSQL) i backend z workerem/indexerem już
# działają, a drzewo partii powstało (np. przez demo-full-supply-chain.sh).
#
# Użycie:
#   simulator/scripts/demo-recall-and-tamper.sh
#   CELLS_NUMBER=B-2026-0002 EBIKE_NUMBER=B-2026-0006 simulator/scripts/demo-recall-and-tamper.sh
#   simulator/scripts/demo-recall-and-tamper.sh --dry-run
#
# Wymaga: jq, curl, cast (Foundry) i venv symulatora. KUBO_API_URL (domyślnie
# http://127.0.0.1:5001) służy do przypięcia dokumentu powodu recallu.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SIMULATOR_DIR="$REPO_ROOT/simulator"
export PATH="${HOME}/.foundry/bin:${PATH}"

OPERATOR_ADDRESS="${OPERATOR_ADDRESS:-0x90F79bf6EB2c4f870365E785982E1f101E93b906}"
OPERATOR_PRIVATE_KEY="${OPERATOR_PRIVATE_KEY:-0x7c852118294e51e653712a81e05800f419141751be58f605c371e15141b007a6}"
BACKEND_URL="${BACKEND_URL:-http://127.0.0.1:8080}"
KUBO_API_URL="${KUBO_API_URL:-http://127.0.0.1:5001}"
CELLS_NUMBER="${CELLS_NUMBER:-B-2026-0002}"
EBIKE_NUMBER="${EBIKE_NUMBER:-B-2026-0006}"
BATTERY_NUMBER="${BATTERY_NUMBER:-B-2026-0005}"
RECALL_REASON="${RECALL_REASON:-Wadliwe ogniwa Li-Ion 21700 - akcja serwisowa (DEMO).}"
FRONTEND_URL="${FRONTEND_URL:-https://localhost:5173}"
WAIT_ATTEMPTS="${WAIT_ATTEMPTS:-60}"
WAIT_INTERVAL="${WAIT_INTERVAL:-1}"

DRY_RUN=0
while [ $# -gt 0 ]; do
  case "$1" in
    --dry-run) DRY_RUN=1; shift ;;
    -h | --help) sed -n '2,18p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "error: nieznana opcja: $1 (użyj --help)" >&2; exit 1 ;;
  esac
done

fail() { echo "error: $*" >&2; exit 1; }
step() { echo; echo "===== $* ====="; }

command -v jq >/dev/null || fail "brak jq"
command -v curl >/dev/null || fail "brak curl"
command -v cast >/dev/null || fail "brak cast (Foundry)"
[ -x "$SIMULATOR_DIR/.venv/bin/python" ] || fail "brak venv symulatora ($SIMULATOR_DIR/.venv)"

if [ "$DRY_RUN" = "1" ]; then
  echo "[dry-run] recall na ogniwach $CELLS_NUMBER (Kubo $KUBO_API_URL, backend $BACKEND_URL)"
  echo "[dry-run] propagacja: $CELLS_NUMBER -> $BATTERY_NUMBER -> $EBIKE_NUMBER"
  echo "[dry-run] OK (recall i propagacja wymagają realnego stosu i drzewa partii)"
  exit 0
fi

WORKDIR="${E2E_WORKDIR:-$(mktemp -d)}"
mkdir -p "$WORKDIR"
OPERATOR_KEY="$WORKDIR/operator.key"
printf '{"address":"%s","privateKey":"%s"}\n' "$OPERATOR_ADDRESS" "$OPERATOR_PRIVATE_KEY" > "$OPERATOR_KEY"
chmod 600 "$OPERATOR_KEY"

step "1/4 akcja serwisowa na ogniwach $CELLS_NUMBER"
if ( cd "$SIMULATOR_DIR" && .venv/bin/python -m supply_chain_simulator \
      --recall-batch "$CELLS_NUMBER" --recall-reason "$RECALL_REASON" \
      --backend-url "$BACKEND_URL" --kubo-url "$KUBO_API_URL" \
      --operator-key "$OPERATOR_KEY" \
      --wait-attempts "$WAIT_ATTEMPTS" --wait-interval "$WAIT_INTERVAL" | tee "$WORKDIR/recall.log" ); then
  :
else
  fail "recall nie powiódł się - zobacz komunikat powyżej"
fi

step "2/4 propagacja w górę drzewa (/impact ogniw)"
CELLS_ID="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$CELLS_NUMBER" | jq -r .batchId)"
curl -sS "$BACKEND_URL/api/v1/batches/$CELLS_ID/impact" \
  | jq '.impactedBatches[] | {depth, batchNumber, productType, recalled}'

step "3/4 status wycofania e-bike'a (/recall-status)"
EBIKE_ID="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$EBIKE_NUMBER" | jq -r .batchId)"
curl -sS "$BACKEND_URL/api/v1/batches/$EBIKE_ID/recall-status" \
  | jq '{batchNumber, directlyRecalled, anyComponentRecalled, recalledComponents: [.recalledComponents[] | .batchNumber]}'

step "4/4 Live Tamper (HASH MISMATCH) - pokaz w przeglądarce"
echo "1) Podmień raport/EU DPP jednego przystanku i uruchom lokalną bramkę tamper:"
echo "     simulator/scripts/demo-tamper.sh --batch-number $EBIKE_NUMBER --stage 4"
echo "2) Wskaż frontend na bramkę tamper (raz) i otwórz paszport:"
echo "     $FRONTEND_URL/passport/$EBIKE_NUMBER"
echo "3) Oczekiwany wynik: czerwony baner Instant Recall oraz panel HASH MISMATCH."
echo
echo "GOTOWE. Baner Recall w paszporcie e-bike'a linkuje do wadliwych ogniw $CELLS_NUMBER."
