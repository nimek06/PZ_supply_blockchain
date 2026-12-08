#!/usr/bin/env bash
# Instaluje to, czego brakuje do lokalnego uruchomienia (REQUIREMENTS.md), i przygotowuje repo.
# Ubuntu/Debian (apt). Instaluje tylko brakujące rzeczy, więc można go odpalać wiele razy.
#
#   infrastructure/local/install-requirements.sh            # instaluje
#   infrastructure/local/install-requirements.sh --dry-run  # tylko pokazuje, co by zrobił
#
# Pakiety systemowe idą przez sudo (apt). Node, uv i Foundry trafiają do katalogu domowego, bez sudo.
set -euo pipefail
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
FOUNDRY_VERSION="v1.8.6"   # ta sama wersja co obraz deploy w compose.yaml
NVM_VERSION="v0.40.3"
DRY_RUN=0

case "${1:-}" in
  --dry-run) DRY_RUN=1 ;;
  "") ;;
  *) echo "użycie: $0 [--dry-run]" >&2; exit 2 ;;
esac

step() { echo; echo "== $*"; }
run() {
  echo "+ $*"
  if (( ! DRY_RUN )); then "$@"; fi
}
have() { command -v "$1" >/dev/null 2>&1; }

export PATH="$HOME/.local/bin:$HOME/.foundry/bin:$PATH"

if ! have apt-get; then
  echo "Ten skrypt obsługuje tylko apt (Ubuntu/Debian). Zainstaluj ręcznie według REQUIREMENTS.md." >&2
  exit 1
fi

step "pakiety systemowe (apt)"
packages=()
have git || packages+=(git)
have curl || packages+=(curl)
have jq || packages+=(jq)
have shasum || packages+=(perl)
if ! have javac || ! javac -version 2>&1 | grep -qE 'javac (2[1-9]|[3-9][0-9])'; then
  packages+=(openjdk-21-jdk-headless)
fi
have docker || packages+=(docker.io)
docker compose version >/dev/null 2>&1 || packages+=(docker-compose-v2)
if (( ${#packages[@]} )); then
  run sudo apt-get update
  run sudo apt-get install -y "${packages[@]}"
else
  echo "wszystko jest"
fi

step "Docker bez sudo"
if id -nG "$USER" | grep -qw docker; then
  echo "jesteś w grupie docker"
else
  run sudo usermod -aG docker "$USER"
  echo "Wyloguj się i zaloguj ponownie (albo: newgrp docker), żeby grupa zadziałała."
fi

step "Node.js (wersja z frontend/.nvmrc)"
node_wanted="$(cat "$REPO_ROOT/frontend/.nvmrc")"
node_ok=0
if have node; then
  IFS=. read -r major minor _ <<<"$(node -v | tr -d v)"
  if (( major > 22 || (major == 22 && minor >= 12) )); then node_ok=1; fi
fi
if (( node_ok )); then
  echo "node $(node -v) wystarczy"
else
  if [[ ! -s "$HOME/.nvm/nvm.sh" ]]; then
    run bash -c "curl -fsSL https://raw.githubusercontent.com/nvm-sh/nvm/$NVM_VERSION/install.sh | bash"
  fi
  if (( ! DRY_RUN )); then
    # shellcheck disable=SC1091
    . "$HOME/.nvm/nvm.sh"
  fi
  run nvm install "$node_wanted"
fi

step "uv (venv symulatora)"
if have uv; then
  echo "uv jest"
else
  run bash -c "curl -LsSf https://astral.sh/uv/install.sh | sh"
fi

step "Foundry $FOUNDRY_VERSION (cast, forge, anvil)"
if have cast; then
  echo "cast jest: $(command -v cast)"
else
  [[ -x "$HOME/.foundry/bin/foundryup" ]] || run bash -c "curl -fsSL https://foundry.paradigm.xyz | bash"
  # foundryup nie instaluje, gdy działa jakikolwiek proces anvil, także ten z kontenera compose
  anvil_running=0
  if docker compose -f "$REPO_ROOT/infrastructure/local/compose.yaml" ps --status running anvil 2>/dev/null | grep -q anvil; then
    anvil_running=1
    run docker compose -f "$REPO_ROOT/infrastructure/local/compose.yaml" stop anvil
  fi
  run "$HOME/.foundry/bin/foundryup" --install "$FOUNDRY_VERSION"
  if (( anvil_running )); then
    run docker compose -f "$REPO_ROOT/infrastructure/local/compose.yaml" start anvil
  fi
fi

step "przygotowanie repo"
cd "$REPO_ROOT"
if [[ -f contracts/lib/forge-std/src/Script.sol ]]; then
  echo "submoduły są"
else
  run git submodule update --init
fi
if [[ -f infrastructure/local/.env ]]; then
  echo "infrastructure/local/.env jest"
else
  run cp infrastructure/local/.env.example infrastructure/local/.env
  echo "Ustaw POSTGRES_PASSWORD w infrastructure/local/.env"
fi
if [[ -x simulator/.venv/bin/python ]]; then
  echo "simulator/.venv jest"
else
  run uv venv --python 3.12 simulator/.venv
  run uv pip install --python simulator/.venv -e "simulator[dev]"
fi
if [[ -d frontend/node_modules ]]; then
  echo "frontend/node_modules są"
else
  run npm --prefix frontend ci
fi

step "sprawdzenie"
if (( DRY_RUN )); then
  echo "tryb --dry-run, nic nie zainstalowano"
else
  infrastructure/local/check-requirements.sh
  echo
  echo "Jeśli nowy terminal nie widzi node, uv albo cast, otwórz go ponownie (PATH z ~/.bashrc)."
fi
