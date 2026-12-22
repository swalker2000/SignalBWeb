#!/bin/bash
set -euo pipefail
mkdir -p /etc/wireguard
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

wg_conf() {
  local candidate
  for candidate in /config/TgWg.conf /config/SignalB.conf; do
    if [[ -f "$candidate" ]]; then
      printf '%s\n' "$candidate"
      return 0
    fi
  done
  return 1
}

kernel_wireguard() {
  if ip link add wgprobe type wireguard >/dev/null 2>&1; then
    ip link delete wgprobe >/dev/null 2>&1 || true
    return 0
  fi
  return 1
}

conf=""
if conf="$(wg_conf)"; then
  cp "$conf" /etc/wireguard/wg0.conf
  sed -i -E 's/,?[[:space:]]*::\/0//; s/AllowedIPs[[:space:]]*=[[:space:]]*,/AllowedIPs = /' /etc/wireguard/wg0.conf
  chmod 600 /etc/wireguard/wg0.conf
  if kernel_wireguard; then
    echo "WireGuard: kernel"
    unset WG_QUICK_USERSPACE_IMPLEMENTATION || true
    unset WG_I_PREFER_BUGGY_USERSPACE_AND_KERNEL_IMPLEMENTATION || true
  else
    echo "WireGuard: userspace"
    export WG_QUICK_USERSPACE_IMPLEMENTATION=wireguard-go
    export WG_I_PREFER_BUGGY_USERSPACE_AND_KERNEL_IMPLEMENTATION=1
  fi
  /usr/local/bin/wg-quick up wg0
  # Крупные загрузки через туннель часто зависают на хвосте из-за MTU.
  ip link set dev wg0 mtu 1280 || true
  iptables -t mangle -C OUTPUT -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null \
    || iptables -t mangle -A OUTPUT -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu || true
  echo "WireGuard поднят"
  wg show
  if ! timeout 3 getent hosts api.telegram.org >/dev/null 2>&1; then
    echo "DNS туннеля не отвечает, ставлю 1.1.1.1" >&2
    printf 'nameserver 1.1.1.1\nnameserver 8.8.8.8\n' > /etc/resolv.conf || true
  fi
else
  echo "Нет cert/TgWg.conf — Telegram-шлюз работает без WireGuard. Для внешнего контура положите сертификат в cert/." >&2
fi
exec python3 -u /opt/proxy.py
