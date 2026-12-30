#!/usr/bin/env bash
# Pełny łańcuch od śrubki do sklepu JEDNĄ komendą (tydzień 8, W8-10):
#   stos -> kontrakt+role -> backend(worker+indexer) -> stacja ST-001
#   -> klucz operatora (Anvil #3) -> klucz QA (Anvil #2)
#   -> drzewo 6 partii: SCREWS/CELLS/FRAME/MOTOR -> BATTERY (LMT + transfer CN->PL)
#      -> EBIKE (ESPR + dopięte śrubki + 4 przystanki dostawy) -> stan i historia API.
#
# Wszystko ustawia za Ciebie. Uruchom po prostu:
#
#   simulator/scripts/demo-full-supply-chain.sh
#
# Wymaga: Docker + Compose, JDK 21, Python 3 z venv symulatora, jq, curl, cast,
# oraz raz: cp infrastructure/local/.env.example infrastructure/local/.env
# UWAGA: setup-stack RESETUJE Anvil i bazy E2E (świadomy start od zera).
# Scenariusz: simulator/scenarios/ebike-full-genealogy-delivery.yaml.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
E2E_DIR="$REPO_ROOT/backend/scripts/local-e2e"
SIMULATOR_DIR="$REPO_ROOT/simulator"
export PATH="${HOME}/.foundry/bin:${PATH}"

# --- parametry ustawione za Ciebie (nie musisz nic podawać) ------------------
# Konto operatora (OPERATOR_ROLE) to Anvil #3, operator QA (QA_INSPECTOR_ROLE) to Anvil #2.
# Publiczne klucze deweloperskie Anvila, wyłącznie dla chainId 31337.
OPERATOR_ADDRESS="${OPERATOR_ADDRESS:-0x90F79bf6EB2c4f870365E785982E1f101E93b906}"
OPERATOR_PRIVATE_KEY="${OPERATOR_PRIVATE_KEY:-0x7c852118294e51e653712a81e05800f419141751be58f605c371e15141b007a6}"
QA_ADDRESS="${QA_ADDRESS:-0x3C44CdDdB6a900fa2b585dd299e03d12FA4293BC}"
QA_PRIVATE_KEY="${QA_PRIVATE_KEY:-0x5de4111afa1a4b94908f83103eb1f1706367c2e68ca870fc3fb9a804cdab365a}"
SCENARIO="${SCENARIO:-scenarios/ebike-full-genealogy-delivery.yaml}"
WAIT_ATTEMPTS="${WAIT_ATTEMPTS:-60}"
WAIT_INTERVAL="${WAIT_INTERVAL:-1}"
SIM_RPC_URL="${SIM_RPC_URL:-http://127.0.0.1:8545}"
SIM_CHAIN_ID="${SIM_CHAIN_ID:-31337}"

fail() { echo "error: $*" >&2; exit 1; }
step() { echo; echo "===== $* ====="; }

if [ "${1:-}" = "-h" ] || [ "${1:-}" = "--help" ]; then
  sed -n '2,17p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
  exit 0
fi

[ -f "$REPO_ROOT/infrastructure/local/.env" ] ||
  fail "brak infrastructure/local/.env - skopiuj raz: cp infrastructure/local/.env.example infrastructure/local/.env"
[ -x "$SIMULATOR_DIR/.venv/bin/python" ] ||
  fail "brak venv symulatora ($SIMULATOR_DIR/.venv) - utwórz: uv venv --python 3.12 simulator/.venv && uv pip install -e \"simulator[dev]\""
command -v jq >/dev/null || fail "brak jq"
command -v curl >/dev/null || fail "brak curl"
command -v cast >/dev/null || fail "brak cast (Foundry)"

for pidfile in "$REPO_ROOT"/backend/scripts/tmp/*/backend.pid; do
  [ -f "$pidfile" ] || continue
  kill "$(cat "$pidfile")" 2>/dev/null || true
  rm -f "$pidfile"
done

export E2E_WORKDIR="${E2E_WORKDIR:-$REPO_ROOT/backend/scripts/tmp/demo-full-chain-$(date +%s)}"
mkdir -p "$E2E_WORKDIR"
export BACKEND_URL="${BACKEND_URL:-http://127.0.0.1:8080}"
echo "E2E_WORKDIR=$E2E_WORKDIR"

step "1/7 stos: Postgres, Anvil, Kubo (reset Anvila i baz E2E)"
"$E2E_DIR/setup-stack.sh"

step "2/7 kontrakt SupplyChain, role (REL/OPERATOR/QA) i stacja ST-001"
"$E2E_DIR/deploy-contracts.sh"

step "3/7 backend z workerem/relayerem i indexerem"
"$E2E_DIR/start-backend.sh"

step "4/7 stacja: klucz i certyfikat z bieżącym issuedAt"
"$E2E_DIR/prepare-station.sh"

STATION_KEY="$E2E_WORKDIR/station.key"
CERTIFICATE="$E2E_WORKDIR/station-certificate.json"
VERIFYING_CONTRACT="$(jq -r .address "$REPO_ROOT/shared/deployments/local.json")"
echo "VERIFYING_CONTRACT=$VERIFYING_CONTRACT"

# prepare-station.sh wystawia certyfikat z etapami 0..3 (stageMask 15), a pełny
# łańcuch wymaga etapu 4 (DELIVERY). Wystawiamy więc certyfikat wszystkich etapów
# (0..4) i rejestrujemy stację z maską 31 (REQ-013). Nie edytujemy harnessu.
step "4b/7 stacja logistyczna: certyfikat 0..4 i stageMask 31"
# shellcheck source=/dev/null
source "$E2E_DIR/common.sh"
ADMIN_PRIVATE_KEY="$ANVIL_ADMIN_KEY" "$SIMULATOR_DIR/.venv/bin/python" -m supply_chain_simulator \
  --issue-certificate \
  --station-address "$STATION_ADDRESS" \
  --station-id "$STATION_REFERENCE" \
  --certificate-id "full-chain-$(date +%s)" \
  --verifying-contract "$VERIFYING_CONTRACT" \
  --issuer-key-env ADMIN_PRIVATE_KEY \
  --allowed-stage-ids 0,1,2,3,4 \
  --valid-days 365 \
  --certificate-out "$CERTIFICATE" >/dev/null
STATION_ID="$(jq -er '.payload.stationId' "$CERTIFICATE")"
EXPIRES_AT="$(jq -er '.payload.expiresAt' "$CERTIFICATE")"
cast send "$VERIFYING_CONTRACT" "registerStation(address,bytes32,uint64,uint32)" \
  "$STATION_ADDRESS" "$STATION_ID" "$EXPIRES_AT" 31 \
  --private-key "$ANVIL_ADMIN_KEY" --rpc-url "$RPC_URL" >/dev/null
CERT_ID="$(jq -er '.payload.certificateId' "$CERTIFICATE")"
python3 - "$CERTIFICATE" "$STATION_ADDRESS" "$E2E_WORKDIR/insert_cert.sql" <<'PY'
import json, sys
cert_path, station_address, sql_path = sys.argv[1:4]
cert = json.load(open(cert_path))
cert_json = json.dumps(cert).replace("'", "''")
cert_id = cert["payload"]["certificateId"]
with open(sql_path, "w", encoding="utf-8") as handle:
    handle.write(
        "INSERT INTO station_certificates (certificate_id, station_address, certificate_json, created_at)\n"
        f"VALUES ('{cert_id}', '{station_address}', '{cert_json}', NOW())\n"
        "ON CONFLICT (certificate_id) DO UPDATE SET\n"
        "  station_address = EXCLUDED.station_address,\n"
        "  certificate_json = EXCLUDED.certificate_json,\n"
        "  created_at = EXCLUDED.created_at;\n"
    )
PY
postgres_psql < "$E2E_WORKDIR/insert_cert.sql"
echo "stacja $STATION_ADDRESS: certyfikat $CERT_ID (0..4), maska 31"

step "5/7 klucze: operator (Anvil #3) i operator QA (Anvil #2)"
OPERATOR_KEY="$E2E_WORKDIR/operator.key"
QA_KEY="$E2E_WORKDIR/qa.key"
printf '{"address":"%s","privateKey":"%s"}\n' "$OPERATOR_ADDRESS" "$OPERATOR_PRIVATE_KEY" > "$OPERATOR_KEY"
printf '{"address":"%s","privateKey":"%s"}\n' "$QA_ADDRESS" "$QA_PRIVATE_KEY" > "$QA_KEY"
chmod 600 "$OPERATOR_KEY" "$QA_KEY"
echo "operator: $OPERATOR_ADDRESS, QA: $QA_ADDRESS"

step "6/7 drzewo 6 partii od śrubki do e-bike'a (worker + indexer)"
if ( cd "$SIMULATOR_DIR" && .venv/bin/python -m supply_chain_simulator \
      --supply-chain-scenario "$SCENARIO" \
      --backend-url "$BACKEND_URL" --rpc-url "$SIM_RPC_URL" --chain-id "$SIM_CHAIN_ID" \
      --verifying-contract "$VERIFYING_CONTRACT" \
      --station-key "$STATION_KEY" --certificate "$CERTIFICATE" \
      --operator-key "$OPERATOR_KEY" --qa-key "$QA_KEY" \
      --wait-attempts "$WAIT_ATTEMPTS" --wait-interval "$WAIT_INTERVAL" | tee "$E2E_WORKDIR/run.log" ); then
  :
else
  echo >&2
  echo "UWAGA: przebieg nie zakończył się sukcesem - zobacz komunikat powyżej." >&2
  exit 1
fi

step "7/7 paszporty i genealogia (API)"
EBIKE_NUMBER="$(grep -oE 'EBIKE B-[0-9]{4}-[0-9]{4}' "$E2E_WORKDIR/run.log" | head -1 | awk '{print $2}')"
BATTERY_NUMBER="$(grep -oE 'BATTERY B-[0-9]{4}-[0-9]{4}' "$E2E_WORKDIR/run.log" | head -1 | awk '{print $2}')"
EBIKE_ID="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$EBIKE_NUMBER" | jq -r .batchId)"
BATTERY_ID="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$BATTERY_NUMBER" | jq -r .batchId)"
echo "E-Bike:  $EBIKE_NUMBER ($EBIKE_ID)"
curl -sS "$BACKEND_URL/api/v1/batches/$EBIKE_ID/components" | jq '.items[] | {batchNumber, productType}'
echo "Bateria: $BATTERY_NUMBER ($BATTERY_ID) - użyta w:"
curl -sS "$BACKEND_URL/api/v1/batches/$BATTERY_ID/used-in" | jq '.items[] | {batchNumber, productType}'

echo
echo "GOTOWE. Paszport w przeglądarce: \$FRONTEND/passport/$EBIKE_NUMBER"
echo "Kolejny krok (Instant Recall + Live Tamper): simulator/scripts/demo-recall-and-tamper.sh"
echo "Zatrzymanie: kill \"\$(cat $E2E_WORKDIR/backend.pid)\" && cd infrastructure/local && docker compose down"
