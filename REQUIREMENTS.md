# Co trzeba mieć, żeby odpalić projekt lokalnie

Najprościej: `infrastructure/local/install-requirements.sh` instaluje to, czego brakuje (Ubuntu/Debian, pyta o sudo przy apt)
i przygotowuje repo. Z `--dry-run` tylko pokazuje, co by zrobił.
Samo sprawdzenie bez instalacji: `infrastructure/local/check-requirements.sh`.

- Docker z Compose v2, użytkownik w grupie `docker` (bez `sudo`)
- JDK 21 z kompilatorem `javac`, sam JRE nie wystarczy (Maven nie zbuduje backendu)
- Node.js 22.12+ i npm
- Python 3.11+ i `uv` do venv symulatora
- `jq`, `curl`, `shasum`, `git`
- Foundry, a dokładnie `cast` (skrypty pokazu sprawdzają nim sieć i podpisują logowanie operatora)
- przeglądarka z MetaMaskiem, tylko do logowania i podpisu QA w GUI

Ręcznie na Ubuntu:

```bash
sudo apt install -y openjdk-21-jdk-headless jq curl git
curl -LsSf https://astral.sh/uv/install.sh | sh
curl -L https://foundry.paradigm.xyz | bash && foundryup
# Node 22.12+ np. przez nvm: nvm install 22
```

Jeśli nie chcesz instalować Foundry, wystarczy nakładka na `cast` z obrazu Dockera, który i tak pobiera deploy:

```bash
mkdir -p ~/.local/bin
printf '#!/usr/bin/env bash\nexec docker run --rm -i --network host --entrypoint cast ghcr.io/foundry-rs/foundry:v1.8.6 "$@"\n' > ~/.local/bin/cast
chmod +x ~/.local/bin/cast
```

Raz po sklonowaniu repo:

```bash
git submodule update --init
cp infrastructure/local/.env.example infrastructure/local/.env   # ustaw POSTGRES_PASSWORD
uv venv --python 3.12 simulator/.venv && uv pip install --python simulator/.venv -e "simulator[dev]"
cd frontend && npm ci
```

Nie trzeba konta Pinaty, publicznego RPC ani tokenów, wszystko chodzi na Anvilu i Kubo.
