FROM eclipse-temurin:17-jdk-jammy

ENV ANDROID_HOME=/opt/android-sdk
ENV ANDROID_SDK_ROOT=/opt/android-sdk
ENV PATH="/opt/android-sdk/cmdline-tools/latest/bin:/opt/android-sdk/platform-tools:${PATH}"

RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      bash \
      ca-certificates \
      curl \
      git \
      iproute2 \
      iptables \
      openresolv \
      python3 \
      unzip \
      wget \
      wireguard-go \
      wireguard-tools \
 && rm -rf /var/lib/apt/lists/* /usr/share/doc /usr/share/man /usr/share/locale /tmp/* \
 && mkdir -p "${ANDROID_HOME}/cmdline-tools" \
 && wget -q https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip -O /tmp/cmdline-tools.zip \
 && unzip -q /tmp/cmdline-tools.zip -d "${ANDROID_HOME}/cmdline-tools" \
 && mv "${ANDROID_HOME}/cmdline-tools/cmdline-tools" "${ANDROID_HOME}/cmdline-tools/latest" \
 && rm /tmp/cmdline-tools.zip \
 && yes | sdkmanager --licenses >/dev/null \
 && sdkmanager --install "build-tools;35.0.0" \
 && rm -rf \
      "${ANDROID_HOME}/build-tools/35.0.0/renderscript" \
      "${ANDROID_HOME}/build-tools/35.0.0/lld-bin" \
      "${ANDROID_HOME}/.temp" \
      /root/.android \
      /tmp/* \
 && sdkmanager --install "platforms;android-35" \
 && rm -rf \
      "${ANDROID_HOME}/platforms/android-35/skins" \
      "${ANDROID_HOME}/platforms/android-35/templates" \
      "${ANDROID_HOME}/cmdline-tools" \
      "${ANDROID_HOME}/.temp" \
      /root/.android \
      /tmp/*

# Ubuntu 25+ вешает AppArmor на /usr/bin/wg и /bin/bash. Копии вне этих путей
# не попадают под хостовые профили.
RUN cp /bin/bash /usr/local/bin/bash \
 && cp /usr/bin/wg /usr/local/bin/wg \
 && cp /usr/bin/wg-quick /usr/local/bin/wg-quick \
 && cp /usr/bin/wireguard /usr/local/bin/wireguard-go \
 && sed -i '1s|^#!.*|#!/usr/local/bin/bash|' /usr/local/bin/wg-quick

COPY docker/android-builder/inject_server.py /opt/inject_server.py
COPY docker/android-builder/entrypoint.sh /entrypoint.sh
RUN chmod +x /entrypoint.sh

VOLUME ["/artifacts"]
ENTRYPOINT ["/entrypoint.sh"]
