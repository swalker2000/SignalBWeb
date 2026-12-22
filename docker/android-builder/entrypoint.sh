#!/usr/local/bin/bash
set -euo pipefail

ARTIFACT_DIR="${ARTIFACT_DIR:-/artifacts}"
ARTIFACT_PATH="${ARTIFACT_PATH:-$ARTIFACT_DIR/signalb.apk}"
SRC_DIR="${ANDROID_SRC:-/src}"
PUBLIC_URL="${SIGNALB_PUBLIC_URL:-}"
REPO="${SIGNALB_ANDROID_REPO:-}"
TOKEN="${SIGNALB_ANDROID_TOKEN:-}"
BRANCH="${SIGNALB_ANDROID_BRANCH:-main}"

mkdir -p "$ARTIFACT_DIR" /etc/wireguard
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
export GIT_TERMINAL_PROMPT=0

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

start_wireguard() {
  if ip link show wg0 >/dev/null 2>&1; then
    echo "Туннель wg0 уже поднят, повторно не стартую"
    wg show
    return 0
  fi

  local conf
  if ! conf="$(wg_conf)"; then
    echo "Нет cert/TgWg.conf — сборщик Android работает без WireGuard. Для внешнего контура положите сертификат в cert/." >&2
    return 0
  fi

  cp "$conf" /etc/wireguard/wg0.conf
  # IPv6 через туннель ломает резолв: git ждёт AAAA и пишет Could not resolve host.
  sed -i -E 's/,?[[:space:]]*::\/0//; s/AllowedIPs[[:space:]]*=[[:space:]]*,/AllowedIPs = /' /etc/wireguard/wg0.conf
  chmod 600 /etc/wireguard/wg0.conf
  if [[ -w /proc/sys/net/ipv4/conf/all/src_valid_mark ]]; then
    echo 1 > /proc/sys/net/ipv4/conf/all/src_valid_mark || true
  fi

  # userspace wireguard-go даёт handshake, но DNS и HTTPS через туннель зависают.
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
  echo "WireGuard поднят"
  wg show
}

prefer_ipv4() {
  if [[ -f /etc/gai.conf ]] && ! grep -q '^precedence ::ffff:0:0/96  100' /etc/gai.conf; then
    echo 'precedence ::ffff:0:0/96  100' >> /etc/gai.conf || true
  fi
}

github_resolves() {
  timeout 5 getent ahostsv4 github.com >/dev/null 2>&1
}

wait_handshake() {
  local i handshake
  for i in 1 2 3 4 5 6 7 8 9 10; do
    handshake="$(wg show wg0 latest-handshakes 2>/dev/null | awk '{print $2; exit}')"
    if [[ -n "${handshake}" && "${handshake}" != "0" ]]; then
      return 0
    fi
    sleep 1
  done
  echo "WireGuard handshake ещё не получен" >&2
  return 1
}

pin_github() {
  local ip
  ip="$(timeout 5 getent ahostsv4 github.com | awk '{print $1; exit}')"
  if [[ -z "${ip}" ]]; then
    return 1
  fi
  grep -vE '[[:space:]]github\.com([[:space:]]|$)' /etc/hosts > /tmp/hosts.pin || true
  echo "${ip} github.com" >> /tmp/hosts.pin
  cat /tmp/hosts.pin > /etc/hosts
  echo "hosts: github.com -> ${ip}"
}

ensure_dns() {
  prefer_ipv4
  if ip link show wg0 >/dev/null 2>&1; then
    wait_handshake || true
  fi
  echo "DNS сейчас:"
  cat /etc/resolv.conf || true
  local attempt
  for attempt in 1 2 3 4 5 6; do
    if github_resolves; then
      echo "github.com резолвится"
      pin_github || true
      return 0
    fi
    sleep 2
  done
  echo "github.com не резолвится через DNS туннеля, пробую 1.1.1.1" >&2
  printf 'nameserver 1.1.1.1\nnameserver 8.8.8.8\n' > /etc/resolv.conf || true
  for attempt in 1 2 3 4 5; do
    if github_resolves; then
      echo "github.com резолвится через 1.1.1.1"
      pin_github || true
      return 0
    fi
    sleep 2
  done
  echo "Не удалось разрешить github.com" >&2
  return 1
}

log_access() {
  if [[ -n "${TOKEN}" ]]; then
    echo "Токен репозитория задан, ветка ${BRANCH}"
  else
    echo "SIGNALB_ANDROID_TOKEN пуст, клонирование идёт без токена" >&2
  fi
  if ip link show wg0 >/dev/null 2>&1; then
    echo "Туннель wg0 активен"
  else
    echo "Туннель wg0 не поднят" >&2
  fi
}

clone_url() {
  python3 - "$REPO" "$TOKEN" <<'PY'
import sys
import urllib.parse

repo = sys.argv[1].strip()
token = sys.argv[2].strip()
if not repo:
    raise SystemExit("SIGNALB_ANDROID_REPO не задан")
if not token:
    print(repo)
    raise SystemExit(0)
parts = urllib.parse.urlsplit(repo)
if parts.scheme not in {"http", "https"} or not parts.hostname:
    print(repo)
    raise SystemExit(0)
netloc = parts.hostname
if parts.port:
    netloc += f":{parts.port}"
userinfo = "x-access-token:" + urllib.parse.quote(token, safe="")
print(urllib.parse.urlunsplit((parts.scheme, f"{userinfo}@{netloc}", parts.path, parts.query, parts.fragment)))
PY
}

build_apk() {
  if [[ -z "$REPO" ]]; then
    echo "SIGNALB_ANDROID_REPO не задан" >&2
    return 1
  fi
  if [[ -z "$PUBLIC_URL" ]]; then
    echo "SIGNALB_PUBLIC_URL не задан" >&2
    return 1
  fi

  ensure_dns || return 1

  local url
  url="$(clone_url)"
  rm -rf "$SRC_DIR"
  echo "Клонирую Android-репозиторий, ветка ${BRANCH}"
  git -c http.version=HTTP/1.1 clone --branch "$BRANCH" --single-branch --depth 1 "$url" "$SRC_DIR" || return 1
  git -C "$SRC_DIR" remote set-url origin "$REPO" || true

  export ANDROID_SRC="$SRC_DIR"
  python3 /opt/inject_server.py || return 1

  chmod +x "$SRC_DIR/gradlew" || return 1
  local wrapper="$SRC_DIR/gradle/wrapper/gradle-wrapper.properties"
  if [[ -f "$wrapper" ]]; then
    if grep -q '^networkTimeout=' "$wrapper"; then
      sed -i 's/^networkTimeout=.*/networkTimeout=600000/' "$wrapper"
    else
      printf '\nnetworkTimeout=600000\n' >> "$wrapper"
    fi
  fi
  (
    cd "$SRC_DIR"
    ./gradlew assembleDebug --no-daemon \
      -Dorg.gradle.internal.http.connectionTimeout=120000 \
      -Dorg.gradle.internal.http.socketTimeout=600000 \
      -PsignalbPublicUrl="$PUBLIC_URL"
  ) || return 1

  local built
  built="$(find "$SRC_DIR/app/build/outputs/apk" -name '*.apk' | head -n 1)"
  if [[ -z "$built" || ! -f "$built" ]]; then
    echo "Gradle не собрал APK" >&2
    return 1
  fi

  local tmp="$ARTIFACT_PATH.tmp"
  cp "$built" "$tmp"
  mv "$tmp" "$ARTIFACT_PATH"
  echo "APK готов: $ARTIFACT_PATH"
}

start_wireguard
ensure_dns || true
log_access

attempt=1
until build_apk; do
  echo "Сборка Android не удалась, попытка ${attempt}. Повтор через 60 секунд." >&2
  attempt=$((attempt + 1))
  sleep 60
done

exec sleep infinity
