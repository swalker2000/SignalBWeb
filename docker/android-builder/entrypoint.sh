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
    # В контейнере IPv6 через туннель часто ломает резолв: getent берёт A,
    # а git ждёт AAAA и пишет Could not resolve host.
    sed -i -E 's/,?[[:space:]]*::\/0//; s/AllowedIPs[[:space:]]*=[[:space:]]*,/AllowedIPs = /' /etc/wireguard/wg0.conf
    chmod 600 /etc/wireguard/wg0.conf
    if [[ -w /proc/sys/net/ipv4/conf/all/src_valid_mark ]]; then
      echo 1 > /proc/sys/net/ipv4/conf/all/src_valid_mark || true
    fi
    echo "src_valid_mark=$(cat /proc/sys/net/ipv4/conf/all/src_valid_mark 2>/dev/null || echo недоступен)"
    export WG_QUICK_USERSPACE_IMPLEMENTATION=wireguard-go
    export WG_I_PREFER_BUGGY_USERSPACE_AND_KERNEL_IMPLEMENTATION=1
    /usr/local/bin/wg-quick up wg0
    # На WireGuard крупные загрузки зависают, если TCP не ужимает MSS под MTU туннеля.
    ip link set dev wg0 mtu 1280 || true
    iptables -t mangle -C OUTPUT -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null \
      || iptables -t mangle -A OUTPUT -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu || true
    echo "WireGuard поднят"
    wg show
  else
    echo "Нет cert/TgWg.conf — сборщик Android работает без WireGuard. Для внешнего контура положите сертификат в cert/." >&2
  fi
}

prefer_ipv4() {
  if [[ -f /etc/gai.conf ]] && ! grep -q '^precedence ::ffff:0:0/96  100' /etc/gai.conf; then
    echo 'precedence ::ffff:0:0/96  100' >> /etc/gai.conf || true
  fi
}

resolve_ipv4() {
  local host="$1"
  getent ahostsv4 "$host" | awk '{print $1; exit}'
}

pin_hosts() {
  local host ip
  for host in \
    github.com \
    codeload.github.com \
    objects.githubusercontent.com \
    release-assets.githubusercontent.com \
    services.gradle.org \
    downloads.gradle.org \
    repo.maven.apache.org \
    repo1.maven.org \
    dl.google.com \
    maven.google.com \
    plugins.gradle.org \
    plugins-artifacts.gradle.org
  do
    ip="$(resolve_ipv4 "$host" || true)"
    if [[ -n "${ip}" ]]; then
      grep -vE "[[:space:]]${host}([[:space:]]|$)" /etc/hosts > /tmp/hosts.pin || true
      echo "${ip} ${host}" >> /tmp/hosts.pin
      cat /tmp/hosts.pin > /etc/hosts
      echo "hosts: ${host} -> ${ip}"
    else
      echo "Не удалось получить IPv4 для ${host}" >&2
    fi
  done
}

github_resolves() {
  [[ -n "$(resolve_ipv4 github.com || true)" ]]
}

ensure_dns() {
  prefer_ipv4
  echo "DNS сейчас:"
  cat /etc/resolv.conf || true
  if github_resolves; then
    echo "github.com резолвится"
    pin_hosts
    return 0
  fi
  echo "github.com не резолвится, подставляю DNS" >&2
  local dns
  for dns in 1.1.1.1 8.8.8.8 9.9.9.9 10.66.66.1; do
    printf 'nameserver %s\n' "$dns" > /etc/resolv.conf || true
    if github_resolves; then
      echo "github.com резолвится через ${dns}"
      pin_hosts
      return 0
    fi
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

fetch_gradle() {
  local props="$1"
  local dist_url zip_name zip
  dist_url="$(python3 - "$props" <<'PY'
import pathlib, sys
text = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
for line in text.splitlines():
    if line.startswith("distributionUrl="):
        print(line.split("=", 1)[1].replace("\\:", ":").replace("\\/", "/"))
        break
PY
)"
  if [[ -z "$dist_url" ]]; then
    echo "В gradle-wrapper.properties нет distributionUrl" >&2
    return 1
  fi
  zip_name="$(basename "${dist_url%%\?*}")"
  zip="/opt/${zip_name}"
  if [[ ! -s "$zip" ]] || ! unzip -tqq "$zip" >/dev/null 2>&1; then
    echo "Скачиваю Gradle: ${dist_url}"
    curl -4 --http1.1 -L --fail --retry 8 --retry-all-errors --retry-delay 3 \
      --connect-timeout 30 --speed-time 60 --speed-limit 1024 \
      -o "${zip}.part" "$dist_url" || return 1
    unzip -tqq "${zip}.part" >/dev/null || return 1
    mv "${zip}.part" "$zip"
  fi
  python3 - "$props" "$zip" <<'PY'
import pathlib, sys
path = pathlib.Path(sys.argv[1])
zip_path = sys.argv[2]
lines = []
for line in path.read_text(encoding="utf-8").splitlines():
    if line.startswith("distributionUrl="):
        lines.append("distributionUrl=file\\://" + zip_path)
    elif line.startswith("networkTimeout="):
        lines.append("networkTimeout=600000")
    else:
        lines.append(line)
path.write_text("\n".join(lines) + "\n", encoding="utf-8")
PY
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
  fetch_gradle "$wrapper" || return 1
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
