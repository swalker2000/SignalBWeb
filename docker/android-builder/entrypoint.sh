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
    ip link set dev wg0 mtu 1280 || true
    iptables -t mangle -C OUTPUT -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null \
      || iptables -t mangle -A OUTPUT -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu || true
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
  ip link set dev wg0 mtu 1280 || true
  iptables -t mangle -C OUTPUT -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null \
    || iptables -t mangle -A OUTPUT -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu || true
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

pin_host() {
  local host="$1"
  local ip=""
  local attempt
  for attempt in 1 2 3; do
    ip="$(timeout 8 getent ahostsv4 "$host" | awk '{print $1; exit}')"
    if [[ -n "${ip}" ]]; then
      break
    fi
    sleep 1
  done
  if [[ -z "${ip}" ]]; then
    echo "Не удалось закрепить ${host}" >&2
    return 1
  fi
  grep -vE "[[:space:]]${host}([[:space:]]|$)" /etc/hosts > /tmp/hosts.pin || true
  echo "${ip} ${host}" >> /tmp/hosts.pin
  cat /tmp/hosts.pin > /etc/hosts
  echo "hosts: ${host} -> ${ip}"
}

pin_build_hosts() {
  local host
  for host in \
    github.com \
    services.gradle.org \
    downloads.gradle.org \
    objects.githubusercontent.com \
    release-assets.githubusercontent.com \
    dl.google.com \
    maven.google.com \
    repo.maven.apache.org \
    repo1.maven.org \
    maven-central.storage-download.googleapis.com \
    plugins.gradle.org \
    plugins-artifacts.gradle.org
  do
    pin_host "$host" || true
  done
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
      pin_build_hosts || true
      return 0
    fi
    sleep 2
  done
  echo "github.com не резолвится через DNS туннеля, пробую 1.1.1.1" >&2
  printf 'nameserver 1.1.1.1\nnameserver 8.8.8.8\n' > /etc/resolv.conf || true
  for attempt in 1 2 3 4 5; do
    if github_resolves; then
      echo "github.com резолвится через 1.1.1.1"
      pin_build_hosts || true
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

fetch_gradle() {
  local props="$1"
  local dist_url zip_name zip total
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
    total="$(curl -4 -sIL --max-time 30 "$dist_url" | awk 'BEGIN{IGNORECASE=1} /^content-length:/ {print $2}' | tr -d '\r' | tail -n 1)"
    local attempt=1
    local downloaded=0
    while (( attempt <= 8 )); do
      local before=0
      if [[ -f "${zip}.part" ]]; then
        before="$(wc -c < "${zip}.part" | tr -d ' ')"
      fi
      if (( before > 0 )); then
        echo "Продолжаю загрузку Gradle с $(( before / 1048576 )) МиБ, попытка ${attempt}"
      fi
      curl -4 -sS --http1.1 -L --fail -C - \
        --connect-timeout 30 --speed-time 20 --speed-limit 1024 \
        -o "${zip}.part" "$dist_url" &
      local curl_pid=$!
      local last="$before"
      local stalled=0
      while kill -0 "$curl_pid" 2>/dev/null; do
        sleep 5
        local now=0
        if [[ -f "${zip}.part" ]]; then
          now="$(wc -c < "${zip}.part" | tr -d ' ')"
        fi
        if [[ -n "${total}" && "${total}" =~ ^[0-9]+$ && "${total}" -gt 0 ]]; then
          echo "Gradle: $(( now / 1048576 ))/$(( total / 1048576 )) МиБ ($(( now * 100 / total ))%)"
        else
          echo "Gradle: скачано $(( now / 1048576 )) МиБ"
        fi
        if (( now > last )); then
          last="$now"
          stalled=0
        else
          stalled=$((stalled + 5))
        fi
        if (( stalled >= 20 )); then
          echo "Загрузка Gradle остановилась на $(( now / 1048576 )) МиБ, переподключаюсь" >&2
          kill "$curl_pid" 2>/dev/null || true
          break
        fi
      done
      wait "$curl_pid" 2>/dev/null || true
      if [[ -f "${zip}.part" ]] && unzip -tqq "${zip}.part" >/dev/null 2>&1; then
        downloaded=1
        break
      fi
      echo "Gradle ещё не скачан целиком, попытка ${attempt}" >&2
      attempt=$((attempt + 1))
      sleep 2
    done
    if (( downloaded != 1 )); then
      echo "Не удалось скачать Gradle" >&2
      return 1
    fi
    mv "${zip}.part" "$zip"
    echo "Gradle скачан: $(wc -c < "$zip" | tr -d ' ') байт"
  else
    echo "Gradle уже скачан: ${zip}"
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
  if [[ ! -d /opt/android-sdk/build-tools/34.0.0 ]]; then
    echo "В образе нет Android SDK Build-Tools 34, ставлю пакет"
    yes | sdkmanager --install "build-tools;34.0.0" || return 1
  fi
  if [[ ! -d /opt/android-sdk/build-tools/35.0.0 ]]; then
    echo "В образе нет Android SDK Build-Tools 35, ставлю пакет"
    yes | sdkmanager --install "build-tools;35.0.0" || return 1
  fi
  local wrapper="$SRC_DIR/gradle/wrapper/gradle-wrapper.properties"
  fetch_gradle "$wrapper" || return 1
  echo "Запускаю сборку APK. После старта Gradle качает зависимости, это может занять несколько минут."
  cat > /tmp/maven-mirrors.init.gradle <<'EOF'
def addMirror(handler) {
    handler.maven { url "https://maven-central.storage-download.googleapis.com/maven2/" }
    handler.maven { url "https://repo1.maven.org/maven2/" }
}
settingsEvaluated { settings ->
    settings.pluginManagement.repositories { addMirror(it) }
    settings.dependencyResolutionManagement.repositories { addMirror(it) }
}
EOF
  # Через туннель Maven Central иногда зависает на отдельных файлах.
  # Короткий socketTimeout даёт Gradle шанс повторить запрос или взять зеркало.
  (
    cd "$SRC_DIR"
    ./gradlew assembleDebug --no-daemon --console=plain --info --max-workers=2 \
      --init-script /tmp/maven-mirrors.init.gradle \
      -Dorg.gradle.internal.http.connectionTimeout=30000 \
      -Dorg.gradle.internal.http.socketTimeout=45000 \
      -Dhttp.keepAlive=false \
      -Dhttp.maxConnections=2 \
      -PsignalbPublicUrl="$PUBLIC_URL" \
      -PsignalbBranch="$BRANCH"
  ) &
  local gradle_pid=$!
  local started
  started="$(date +%s)"
  while kill -0 "$gradle_pid" 2>/dev/null; do
    sleep 10
    local cache_kb=0 tmp_count=0 tmp_kb=0
    if [[ -d /root/.gradle ]]; then
      cache_kb="$(du -sk /root/.gradle 2>/dev/null | awk '{print $1}')"
    fi
    if [[ -d /root/.gradle/.tmp ]]; then
      tmp_count="$(find /root/.gradle/.tmp -type f 2>/dev/null | wc -l | tr -d ' ')"
      tmp_kb="$(du -sk /root/.gradle/.tmp 2>/dev/null | awk '{print $1}')"
    fi
    echo "Gradle ещё работает: $(( $(date +%s) - started )) с, кэш ${cache_kb:-0} КиБ, временных загрузок ${tmp_count} (${tmp_kb:-0} КиБ)"
    if [[ -d /root/.gradle/.tmp ]]; then
      find /root/.gradle/.tmp -type f -printf '  tmp %s %p\n' 2>/dev/null | head -n 8 || true
    fi
    if [[ -d /opt/android-sdk/.temp ]]; then
      find /opt/android-sdk/.temp -type f -printf '  sdk %s %p\n' 2>/dev/null | head -n 8 || true
    fi
  done
  if ! wait "$gradle_pid"; then
    return 1
  fi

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
