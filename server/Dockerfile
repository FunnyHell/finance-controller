# Образ собирается в CI из готового дистрибутива (./gradlew :server:installDist), компиляции внутри образа нет.
FROM eclipse-temurin:17-jre
LABEL org.opencontainers.image.source="https://github.com/FunnyHell/finance-controller" \
      org.opencontainers.image.description="Finance Controller cloud sync server"

COPY build/install/finance-sync-server /app
# uid 1000 — первый пользователь на большинстве Linux-десктопов: файлы в ./data остаются вашими
RUN mkdir -p /data && chown 1000:1000 /data

ARG APP_VERSION=dev
ENV APP_VERSION=$APP_VERSION DATA_DIR=/data PORT=8080 JAVA_OPTS="-Xmx256m -XX:+ExitOnOutOfMemoryError"
USER 1000:1000
VOLUME ["/data"]
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/${PORT}; printf "GET /health HTTP/1.0\r\n\r\n" >&3; grep -q "200 OK" <&3'
ENTRYPOINT ["/app/bin/finance-sync-server"]
