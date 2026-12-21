#!/bin/sh
set -eu

ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
cd "$ROOT"

if [ "$(id -u)" -ne 0 ]; then
  echo "Запустите от root: sudo sh $0" >&2
  exit 1
fi

if [ -n "${WG_CONF:-}" ]; then
  CONF=$WG_CONF
elif [ -f "$ROOT/cert/TgWg.conf" ]; then
  CONF=$ROOT/cert/TgWg.conf
elif [ -f /root/SignalBWeb/cert/TgWg.conf ]; then
  CONF=/root/SignalBWeb/cert/TgWg.conf
elif [ -f /root/cert/TgWg.conf ]; then
  CONF=/root/cert/TgWg.conf
else
  echo "Нет cert/TgWg.conf рядом с проектом, в /root/SignalBWeb/cert или в /root/cert." >&2
  exit 1
fi

if [ ! -f "$CONF" ]; then
  echo "Нет файла $CONF" >&2
  exit 1
fi

if ! grep -E '^[[:space:]]*AllowedIPs[[:space:]]*=' "$CONF" | grep -q '0.0.0.0/0'; then
  echo "В $CONF у AllowedIPs нет 0.0.0.0/0, весь трафик через этот туннель не пойдёт." >&2
  exit 1
fi

export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y wireguard

SSH_IP=$(printf '%s\n' "${SSH_CLIENT:-}" | awk '{print $1}')
GW=$(ip -4 route show default | awk '{print $3; exit}')
DEV=$(ip -4 route show default | awk '{print $5; exit}')

if [ -n "$SSH_IP" ] && [ -n "$GW" ] && [ -n "$DEV" ]; then
  ip route replace "$SSH_IP/32" via "$GW" dev "$DEV"
  echo "Маршрут SSH сохранён: $SSH_IP через $GW ($DEV)"
else
  echo "SSH-адрес не найден, маршрут для текущей сессии не добавляю."
fi

install -d -m 700 /etc/wireguard
install -m 600 "$CONF" /etc/wireguard/wg0.conf

down_tunnel() {
  wg-quick down wg0 >/dev/null 2>&1 || true
}

if ip link show wg0 >/dev/null 2>&1; then
  echo "Туннель wg0 уже поднят."
else
  wg-quick up wg0
fi

systemctl restart docker

echo "Проверка сети через туннель:"
curl -fsS -I --max-time 20 https://repo.maven.apache.org/maven2/ >/dev/null
curl -fsS -I --max-time 20 https://registry-1.docker.io/v2/ >/dev/null || true
echo "Сеть отвечает, начинаю сборку."

set +e
docker compose pull
pull_status=$?
docker compose build --progress=plain
build_status=$?
set -e

down_tunnel
systemctl restart docker

if [ "$pull_status" -ne 0 ] || [ "$build_status" -ne 0 ]; then
  echo "Сборка не завершилась. Туннель выключен." >&2
  exit 1
fi

docker compose up -d
echo "Готово. Хостовый туннель выключен, контейнеры запущены."
