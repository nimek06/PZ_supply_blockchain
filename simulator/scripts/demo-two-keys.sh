#!/usr/bin/env bash
# Pokaz "dwóch kluczy" JEDNĄ komendą (bez GUI i bez żadnych flag):
#   stos -> kontrakt+role -> backend(worker+indexer) -> stacja ST-001
#   -> klucz operatora QA (Anvil #2) -> partia (operator) -> etapy 0..3
#   (etap 2 zatwierdza operator QA) -> stan i historia API.
#
# Wszystko ustawia za Ciebie (klucz/certyfikat stacji, klucz QA, verifyingContract,
# adresy URL). Uruchom po prostu:
#
#   simulator/scripts/demo-two-keys.sh
#
# Wymaga: Docker + Compose, JDK 21, Python 3 z venv symulatora, jq, curl, cast,
# oraz raz: cp infrastructure/local/.env.example infrastructure/local/.env
# UWAGA: setup-stack RESETUJE Anvil i bazy E2E (świadomy start od zera).
# Wymaga backendu z endpointem `POST /qa/candidates/{id}/approval` (W6-04);
# bez niego skrypt kończy się na etapie kontroli z jasnym komunikatem.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
E2E_DIR="$REPO_ROOT/backend/scripts/local-e2e"
SIMULATOR_DIR="$REPO_ROOT/simulator"
export PATH="${HOME}/.foundry/bin:${PATH}"

# --- parametry ustawione za Ciebie (nie musisz nic podawać) ------------------
# Konto operatora zmiany (QA) to Anvil #2 - lokalny deploy nadaje mu QA_INSPECTOR_ROLE.
# Publiczny klucz deweloperski Anvila, wyłącznie dla chainId 31337.
QA_ADDRESS="${QA_ADDRESS:-0x3C44CdDdB6a900fa2b585dd299e03d12FA4293BC}"
QA_PRIVATE_KEY="${QA_PRIVATE_KEY:-0x5de4111afa1a4b94908f83103eb1f1706367c2e68ca870fc3fb9a804cdab365a}"
SCENARIO="${SCENARIO:-scenarios/ebike-two-keys.yaml}"
WAIT_ATTEMPTS="${WAIT_ATTEMPTS:-60}"
WAIT_INTERVAL="${WAIT_INTERVAL:-1}"
SIM_RPC_URL="${SIM_RPC_URL:-http://127.0.0.1:8545}"
SIM_CHAIN_ID="${SIM_CHAIN_ID:-31337}"

fail() { echo "error: $*" >&2; exit 1; }
step() { echo; echo "===== $* ====="; }

if [ "${1:-}" = "-h" ] || [ "${1:-}" = "--help" ]; then
  sed -n '2,20p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
  exit 0
fi

[ -f "$REPO_ROOT/infrastructure/local/.env" ] ||
  fail "brak infrastructure/local/.env - skopiuj raz: cp infrastructure/local/.env.example infrastructure/local/.env"
[ -x "$SIMULATOR_DIR/.venv/bin/python" ] ||
  fail "brak venv symulatora ($SIMULATOR_DIR/.venv) - utwórz: uv venv --python 3.12 simulator/.venv && uv pip install -e \"simulator[dev]\""
command -v jq >/dev/null || fail "brak jq"
command -v curl >/dev/null || fail "brak curl"
command -v cast >/dev/null || fail "brak cast (Foundry)"

# Zatrzymaj ewentualny backend z poprzednich uruchomień (port 8080 musi być wolny).
for pidfile in "$REPO_ROOT"/backend/scripts/tmp/*/backend.pid; do
  [ -f "$pidfile" ] || continue
  kill "$(cat "$pidfile")" 2>/dev/null || true
  rm -f "$pidfile"
done

export E2E_WORKDIR="${E2E_WORKDIR:-$REPO_ROOT/backend/scripts/tmp/demo-two-keys-$(date +%s)}"
mkdir -p "$E2E_WORKDIR"
export BACKEND_URL="${BACKEND_URL:-http://127.0.0.1:8080}"
# UWAGA: nie eksportujemy RPC_URL/CHAIN_ID - deploy (--docker) używa http://anvil:8545
# wewnątrz sieci Compose; eksport 127.0.0.1 zepsułby deploy.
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

step "5/7 operator QA: klucz (Anvil #2, rola QA_INSPECTOR_ROLE)"
QA_KEY="$E2E_WORKDIR/qa.key"
printf '{"address":"%s","privateKey":"%s"}\n' "$QA_ADDRESS" "$QA_PRIVATE_KEY" > "$QA_KEY"
chmod 600 "$QA_KEY"
echo "klucz QA: $QA_KEY (adres $QA_ADDRESS)"

step "6/7 partia jako operator (SIWE + Idempotency-Key)"
BATCH_NUMBER="$("$SIMULATOR_DIR/scripts/create-batch.sh")"
echo "PARTIA: $BATCH_NUMBER"

echo "czekam na projekcję partii (nextStage=0)..."
for _ in $(seq 1 60); do
  ns="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$BATCH_NUMBER" | jq -r '.nextStage // "nil"' 2>/dev/null || echo nil)"
  [ "$ns" = "0" ] && { echo "  projekcja gotowa (nextStage=0)"; break; }
  sleep 1
done

step "7/7 pełna partia 0..3 z approval operatora QA"
if ( cd "$SIMULATOR_DIR" && .venv/bin/python -m supply_chain_simulator \
      --scenario "$SCENARIO" --batch-number "$BATCH_NUMBER" \
      --backend-url "$BACKEND_URL" --rpc-url "$SIM_RPC_URL" --chain-id "$SIM_CHAIN_ID" \
      --verifying-contract "$VERIFYING_CONTRACT" \
      --station-key "$STATION_KEY" --certificate "$CERTIFICATE" --qa-key "$QA_KEY" \
      --wait-attempts "$WAIT_ATTEMPTS" --wait-interval "$WAIT_INTERVAL" ); then
  :
else
  echo >&2
  echo "UWAGA: przebieg nie zakończył się na etapie z approval." >&2
  echo "Jeśli błąd dotyczy endpointu /qa/candidates/.../approval (404/405)," >&2
  echo "backend nie ma jeszcze W6-04 (POST approval). Do tego czasu działa pokaz" >&2
  echo "etapów 0-1: simulator/scripts/demo-local.sh" >&2
  exit 1
fi

step "stan partii i historia"
curl -sS "$BACKEND_URL/api/v1/batch-numbers/$BATCH_NUMBER" | jq .
batch_id="$(curl -sS "$BACKEND_URL/api/v1/batch-numbers/$BATCH_NUMBER" | jq -r .batchId)"
curl -sS "$BACKEND_URL/api/v1/batches/$batch_id/history" | jq .

echo
echo "GOTOWE. Partia $BATCH_NUMBER (0..3 z dwoma kluczami). Zatrzymanie:"
echo "  kill \"\$(cat $E2E_WORKDIR/backend.pid)\" && cd infrastructure/local && docker compose down"
