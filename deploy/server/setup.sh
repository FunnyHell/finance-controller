#!/usr/bin/env bash
# Установка сервера Finance Controller (Debian / Ubuntu / Mint). Нужна только эта папка.
#   bash setup.sh 203.0.113.10       HTTPS по публичному IP
#   bash setup.sh sync.example.com   HTTPS по домену
#   bash setup.sh                    повторный запуск с прежним адресом или http в локальной сети
# Повторный запуск безопасен; обновления образа ставятся сами.
set -euo pipefail
cd "$(dirname "$0")"

if ! command -v docker >/dev/null || ! docker compose version >/dev/null 2>&1; then
  echo "== Установка Docker"
  sudo apt-get update
  command -v docker >/dev/null || sudo apt-get install -y docker.io
  sudo apt-get install -y docker-compose-v2
  sudo systemctl enable --now docker
  sudo usermod -aG docker "$USER"
fi
DOCKER="docker"; docker info >/dev/null 2>&1 || DOCKER="sudo docker"

[ -f .env ] || cp .env.example .env
get() { sed -n "s/^$1=//p" .env | tail -n 1; }
put() { sed -i "/^$1=/d" .env; [ -z "$(tail -c1 .env)" ] || echo >> .env; printf '%s=%s\n' "$1" "$2" >> .env; }

host="${1:-$(get PUBLIC_HOST)}"
port="$(get PORT)"; port="${port:-8080}"
https="$(get HTTPS_PORT)"; https="${https:-8444}"
mkdir -p data
put PORT "$port"
put HTTPS_PORT "$https"
put PUBLIC_HOST "$host"
# с HTTPS наружу смотрит только шлюз
if [ -n "$host" ]; then put BIND_ADDRESS 127.0.0.1; else put BIND_ADDRESS 0.0.0.0; fi
put DEPLOY_DIR "$(pwd)"

echo "== Запуск"
$DOCKER compose pull
$DOCKER compose up -d
ok=""
for _ in $(seq 45); do
  if curl -fsS "http://127.0.0.1:$port/health" >/dev/null 2>&1; then ok=1; break; fi
  sleep 2
done
[ -n "$ok" ] || { echo "Сервер не ответил:"; $DOCKER compose logs --tail 40 server; exit 1; }

if [ -n "$host" ]; then
  bash gateway.sh finance "$https" "$port" "$host"
  echo "Адрес для приложения: https://$host:$https"
  echo "На роутере и в файрволе должны быть открыты порты 80 и $https."
else
  echo "Адрес для приложения (только локальная сеть): http://$(hostname -I | awk '{print $1}'):$port"
fi
