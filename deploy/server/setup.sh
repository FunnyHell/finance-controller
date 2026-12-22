#!/usr/bin/env bash
# Разовая установка на сервер (Debian/Ubuntu/Mint). Запускать из папки со скриптом: bash setup.sh
# Нужна только эта папка (docker-compose.yml, setup.sh, .env.example); обновления ставятся сами.
set -euo pipefail
cd "$(dirname "$0")"

if ! command -v docker >/dev/null; then
  echo "== Установка Docker"
  sudo apt-get update
  sudo apt-get install -y docker.io docker-compose-v2
  sudo systemctl enable --now docker
  sudo usermod -aG docker "$USER"
fi
DOCKER="docker"; docker info >/dev/null 2>&1 || DOCKER="sudo docker"

[ -f .env ] || cp .env.example .env
mkdir -p data
sed -i '/^DEPLOY_DIR=/d' .env
printf 'DEPLOY_DIR=%s\n' "$(pwd)" >> .env

echo "== Запуск"
$DOCKER compose pull
$DOCKER compose up -d
$DOCKER compose ps
echo "Готово. Проверка: curl http://localhost:$(grep '^PORT=' .env | cut -d= -f2)/health"
echo "Логи: docker compose logs -f server (новые версии ставятся автоматически раз в ~5 минут)."
echo "Если образ приватный: docker login ghcr.io (токен с read:packages) и повторить."
