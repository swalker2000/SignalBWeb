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

start_wireguard() {
  if [[ -f /config/TgWg.conf ]]; then
    cp /config/TgWg.conf /etc/wireguard/wg0.conf
    chmod 600 /etc/wireguard/wg0.conf
    export WG_QUICK_USERSPACE_IMPLEMENTATION=wireguard-go
    export WG_I_PREFER_BUGGY_USERSPACE_AND_KERNEL_IMPLEMENTATION=1
    /usr/local/bin/wg-quick up wg0
  else
    echo "Нет cert/TgWg.conf — сборщик Android работает без WireGuard. Для внешнего контура положите сертификат в cert/." >&2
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

  local url
  url="$(clone_url)"
  rm -rf "$SRC_DIR"
  echo "Клонирую Android-репозиторий, ветка ${BRANCH}"
  git clone --branch "$BRANCH" --single-branch --depth 1 "$url" "$SRC_DIR" || return 1
  git -C "$SRC_DIR" remote set-url origin "$REPO" || true

  export ANDROID_SRC="$SRC_DIR"
  python3 /opt/inject_server.py || return 1

  chmod +x "$SRC_DIR/gradlew" || return 1
  (
    cd "$SRC_DIR"
    ./gradlew assembleDebug --no-daemon -PsignalbPublicUrl="$PUBLIC_URL"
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

attempt=1
until build_apk; do
  echo "Сборка Android не удалась, попытка ${attempt}. Повтор через 60 секунд." >&2
  attempt=$((attempt + 1))
  sleep 60
done

exec sleep infinity
