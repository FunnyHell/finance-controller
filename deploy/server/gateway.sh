#!/usr/bin/env bash
# Общий TLS-шлюз для нескольких серверов на одной машине (Finance Controller, Daymark и другие).
# Один nginx и один сертификат Let's Encrypt на IP или домен; у каждого приложения свой HTTPS-порт.
# Порт 80 нужен только для проверки Let's Encrypt. Файл одинаков во всех репозиториях.
#   bash gateway.sh <имя> <HTTPS-порт> <локальный порт приложения> <публичный IP или домен>
set -euo pipefail

[ $# -eq 4 ] || { echo "Запуск: bash gateway.sh <имя> <HTTPS-порт> <локальный порт> <IP или домен>"; exit 1; }
name=$1 https=$2 upstream=$3 host=$4
[[ $host =~ ^[A-Za-z0-9.-]+$ ]] || { echo "Неверный адрес: $host"; exit 1; }
dir="${EDGE_DIR:-$HOME/edge-gateway}"
DOCKER="docker"; docker info >/dev/null 2>&1 || DOCKER="sudo docker"
mkdir -p "$dir/sites"

if [ -f "$dir/host" ] && [ "$(cat "$dir/host")" != "$host" ]; then
  echo "Шлюз уже настроен на адрес $(cat "$dir/host"), а передан $host."
  echo "Используйте тот же адрес или удалите шлюз: (cd $dir && docker compose down -v); rm -rf $dir"
  exit 1
fi
if [ -z "$($DOCKER ps -q -f name='^edge-nginx$')" ] && ss -ltnH 2>/dev/null | awk '{print $4}' | grep -q ':80$'; then
  echo "Порт 80 уже занят другой программой (например, nginx или caddy от Yearbook)."
  echo "Посмотреть: sudo ss -ltnp | grep ':80 '"
  echo "Для Yearbook: в его .env задайте COMPOSE_PROFILES= и YEARBOOK_BIND=127.0.0.1, выполните"
  echo "  docker compose --profile tls --profile ip-tls down && docker compose up -d"
  echo "затем подключите его к шлюзу:  bash gateway.sh yearbook 443 8090 $host"
  exit 1
fi

echo "$host" > "$dir/host"
echo "$https $upstream" > "$dir/sites/$name"

cat > "$dir/nginx.sh" <<'EOF'
#!/bin/sh
# Собирает конфиг nginx из sites/* и перечитывает его при изменении сайтов или сертификата.
CONF=${CONF:-/etc/nginx/conf.d/default.conf}
EDGE=${EDGE:-/etc/edge}
CERT_DIR=${CERT_DIR:-/etc/letsencrypt/live/edge}
ACME=${ACME:-/var/www/acme}
HTTP_PORT=${HTTP_PORT:-80}

write_config() {
  cat > "$CONF" <<CFG
server {
    listen $HTTP_PORT default_server;
    server_name _;
    location /.well-known/acme-challenge/ { root $ACME; }
    location / { return 404; }
}
CFG
  # Пока сертификата нет, HTTPS-блоки не добавляются: nginx с ними не запустится.
  [ -f "$CERT_DIR/fullchain.pem" ] || return 0
  for site in "$EDGE"/sites/*; do
    read -r https upstream < "$site" || continue
    cat >> "$CONF" <<CFG
server {
    listen $https ssl;
    server_name _;
    ssl_certificate     $CERT_DIR/fullchain.pem;
    ssl_certificate_key $CERT_DIR/privkey.pem;
    ssl_protocols TLSv1.2 TLSv1.3;
    client_max_body_size 100m;
    location / {
        proxy_pass http://127.0.0.1:$upstream;
        proxy_http_version 1.1;
        proxy_set_header Host \$http_host;
        proxy_set_header X-Real-IP \$remote_addr;
        proxy_set_header X-Forwarded-For \$remote_addr;
        proxy_set_header X-Forwarded-Proto https;
        proxy_read_timeout 180s;
        proxy_send_timeout 180s;
    }
}
CFG
  done
}

state() { cat "$CERT_DIR/fullchain.pem" "$EDGE"/sites/* 2>/dev/null | md5sum; }

[ "${1:-}" = once ] && { write_config; exit 0; }
LAST=$(state)
write_config
while sleep 10; do
  NOW=$(state)
  [ "$NOW" = "$LAST" ] && continue
  write_config
  nginx -t && nginx -s reload && LAST=$NOW
done &
exec nginx -g 'daemon off;'
EOF

cat > "$dir/certbot.sh" <<'EOF'
#!/bin/sh
# Первый выпуск и продление: пока срок не подошёл, certbot ничего не делает.
trap 'exit 0' TERM INT
HOST=$(cat /etc/edge/host)
if echo "$HOST" | grep -Eq '^([0-9]{1,3}\.){3}[0-9]{1,3}$'; then
  set -- --ip-address "$HOST" --required-profile shortlived
else
  set -- -d "$HOST"
fi
sleep 10
while true; do
  if certbot certonly --non-interactive --agree-tos --register-unsafely-without-email \
      --webroot -w /var/www/acme "$@" --cert-name edge --keep-until-expiring; then
    PAUSE=21600
  else
    PAUSE=3600 # чаще нельзя: лимиты Let's Encrypt
  fi
  sleep $PAUSE & wait $!
done
EOF

cat > "$dir/docker-compose.yml" <<'EOF'
# Создан gateway.sh, вручную не править: при следующем запуске перезапишется.
name: edge
services:
  nginx:
    image: nginx:stable-alpine
    container_name: edge-nginx
    restart: unless-stopped
    network_mode: host
    entrypoint: ["sh", "/etc/edge/nginx.sh"]
    volumes:
      - .:/etc/edge:ro
      - letsencrypt:/etc/letsencrypt:ro
      - acme:/var/www/acme:ro
  certbot:
    image: certbot/certbot:latest # для сертификата на IP нужен certbot 5.4+
    container_name: edge-certbot
    restart: unless-stopped
    entrypoint: ["sh", "/etc/edge/certbot.sh"]
    volumes:
      - .:/etc/edge:ro
      - letsencrypt:/etc/letsencrypt
      - acme:/var/www/acme
volumes:
  letsencrypt:
  acme:
EOF

(cd "$dir" && $DOCKER compose up -d)
echo "Шлюз: https://$host:$https -> $name. Сертификат: docker logs edge-certbot"
