#!/bin/bash
set -euo pipefail
mkdir -p /etc/wireguard
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
if [[ -f /config/TgWg.conf ]]; then
  cp /config/TgWg.conf /etc/wireguard/wg0.conf
  chmod 600 /etc/wireguard/wg0.conf
  export WG_QUICK_USERSPACE_IMPLEMENTATION=wireguard-go
  export WG_I_PREFER_BUGGY_USERSPACE_AND_KERNEL_IMPLEMENTATION=1
  /usr/local/bin/wg-quick up wg0
else
  echo "Нет cert/TgWg.conf — Telegram-шлюз работает без WireGuard. Для внешнего контура положите сертификат в cert/." >&2
fi
exec python3 -u /opt/proxy.py
