#!/usr/bin/env bash
# Sprawdza, czy komputer ma wszystko do lokalnego uruchomienia (REQUIREMENTS.md).
# Niczego nie instaluje i nie zmienia, tylko wypisuje ok/brak.
set -uo pipefail
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
missing=0
# Foundry i uv instalują się do katalogu domowego; nowy PATH działa dopiero w nowym terminalu
export PATH="$HOME/.local/bin:$HOME/.foundry/bin:$PATH"

ok() { echo "ok    $1"; }
bad() { echo "brak  $1"; missing=1; }
check() { command -v "$1" >/dev/null 2>&1 && ok "$1" || bad "$1${2:+ ($2)}"; }

check git
check docker
docker compose version >/dev/null 2>&1 && ok "docker compose" || bad "docker compose (plugin Compose v2)"
docker info >/dev/null 2>&1 && ok "docker bez sudo" || bad "dostęp do Dockera bez sudo (grupa docker)"

# Sam JRE nie wystarczy, Maven potrzebuje kompilatora.
if command -v javac >/dev/null 2>&1 && javac -version 2>&1 | grep -qE 'javac (2[1-9]|[3-9][0-9])'; then
  ok "JDK 21+ ($(javac -version 2>&1))"
else
  bad "JDK 21 z javac (np. openjdk-21-jdk-headless)"
fi

if command -v node >/dev/null 2>&1; then
  node_version="$(node -v | tr -d v)"
  IFS=. read -r major minor _ <<<"$node_version"
  if (( major > 22 || (major == 22 && minor >= 12) )); then ok "node $node_version"; else bad "node 22.12+ (jest $node_version)"; fi
else
  bad "node 22.12+"
fi
check npm

if command -v python3 >/dev/null 2>&1 && python3 -c 'import sys; sys.exit(sys.version_info < (3, 11))'; then
  ok "python $(python3 -c 'import platform; print(platform.python_version())')"
else
  bad "python 3.11+"
fi
check uv "do venv symulatora"
check jq
check curl
check shasum
check cast "Foundry: foundryup albo nakładka z REQUIREMENTS.md"

[[ -f "$REPO_ROOT/contracts/lib/forge-std/src/Script.sol" ]] && ok "submoduły kontraktów" || bad "submoduły: git submodule update --init"
[[ -f "$REPO_ROOT/infrastructure/local/.env" ]] && ok "infrastructure/local/.env" || bad "infrastructure/local/.env: cp infrastructure/local/.env.example infrastructure/local/.env"
[[ -x "$REPO_ROOT/simulator/.venv/bin/python" ]] && ok "simulator/.venv" || bad "simulator/.venv: uv venv --python 3.12 simulator/.venv && uv pip install --python simulator/.venv -e \"simulator[dev]\""
[[ -d "$REPO_ROOT/frontend/node_modules" ]] && ok "frontend/node_modules" || bad "frontend/node_modules: cd frontend && npm ci"

echo
if (( missing )); then
  echo "Czegoś brakuje, szczegóły w REQUIREMENTS.md"
  exit 1
fi
echo "Wszystko jest, można odpalać"
