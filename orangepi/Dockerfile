FROM eclipse-temurin:21-jre-jammy
ARG WEBVIEW=false
RUN apt-get update && apt-get install -y --no-install-recommends curl fontconfig fonts-dejavu-core \
    && if [ "$WEBVIEW" = true ]; then apt-get install -y --no-install-recommends util-linux xvfb xauth libgtk-3-0 libnss3 libasound2 libgbm1 libxtst6 libxss1 libxi6 libxrender1 libxext6 libxrandr2 libxcomposite1 libxdamage1 libxkbcommon0 libgl1 libglu1-mesa libxkbfile1 libx11-xcb1 libxfixes3; fi \
    && rm -rf /var/lib/apt/lists/*
RUN groupadd -g 1000 suwayomi && useradd -u 1000 -g 1000 -d /data -m suwayomi
COPY server/build/Suwayomi-Server-*.jar /opt/server.jar
COPY orangepi/start.sh /opt/start.sh
COPY orangepi/webUI-Pi/ /opt/webUI-Pi/
ENV ORANGEPI_WEBUI_DIR=/opt/webUI-Pi
ENV HOME=/data WEBVIEW=$WEBVIEW
WORKDIR /data
USER 1000:1000
EXPOSE 4567
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 CMD curl -fsS http://127.0.0.1:4567/health || exit 1
ENTRYPOINT ["sh", "/opt/start.sh"]
