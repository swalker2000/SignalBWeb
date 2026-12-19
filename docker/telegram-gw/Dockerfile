FROM alpine:3.22
# Ubuntu 25+ вешает AppArmor на /usr/bin/wg и /usr/bin/wg-quick. В контейнере
# из-за этого musl не может загрузить библиотеки (RELRO protection failed).
RUN apk add --no-cache wireguard-tools wireguard-go iptables bash openresolv python3 \
 && mv /usr/bin/wg /usr/local/bin/wg \
 && mv /usr/bin/wg-quick /usr/local/bin/wg-quick
COPY docker/telegram-gw/proxy.py /opt/proxy.py
COPY docker/telegram-gw/entrypoint.sh /entrypoint.sh
RUN chmod +x /entrypoint.sh
EXPOSE 8080
ENTRYPOINT ["/entrypoint.sh"]
