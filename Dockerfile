FROM eclipse-temurin:17-jdk-noble AS build
WORKDIR /src
COPY pom.xml mvnw ./
COPY .mvn .mvn
COPY shared shared
COPY backend backend
COPY common common
COPY javascript javascript
RUN sed -i 's/\r$//' mvnw && \
    sh ./mvnw -B -ntp -pl backend -am -Dcodename1.platform=backend \
    -Pcontainer-runtime -DskipTests=true package cn1:backend-webapp

FROM eclipse-temurin:17-jre-noble
ARG YT_DLP_VERSION=2026.11.23
ARG DENO_VERSION=2.9.8
RUN set -eu; \
    apt-get update; \
    apt-get install -y --no-install-recommends ffmpeg python3 curl unzip; \
    rm -rf /var/lib/apt/lists; \
    cd /tmp; \
    curl -fsSL -o yt-dlp "https://github.com/yt-dlp/yt-dlp/releases/download/${YT_DLP_VERSION}/yt-dlp"; \
    curl -fsSL -o SHA2-256SUMS "https://github.com/yt-dlp/yt-dlp/releases/download/${YT_DLP_VERSION}/SHA2-256SUMS"; \
    grep '  yt-dlp$' SHA2-256SUMS | sha256sum -c -; \
    install -m 0755 yt-dlp /usr/local/bin/yt-dlp; \
    case "$(dpkg --print-architecture)" in \
      amd64) deno_asset=deno-x86_64-unknown-linux-gnu.zip ;; \
      arm64) deno_asset=deno-aarch64-unknown-linux-gnu.zip ;; \
      *) echo "Unsupported image architecture" >&2; exit 1 ;; \
    esac; \
    curl -fsSL -o "$deno_asset" "https://github.com/denoland/deno/releases/download/v${DENO_VERSION}/${deno_asset}"; \
    curl -fsSL -o "$deno_asset.sha256sum" "https://github.com/denoland/deno/releases/download/v${DENO_VERSION}/${deno_asset}.sha256sum"; \
    sha256sum -c "$deno_asset.sha256sum"; \
    unzip -q "$deno_asset" -d /usr/local/bin; \
    rm -f yt-dlp SHA2-256SUMS "$deno_asset" "$deno_asset.sha256sum"; \
    groupadd --gid 10001 storybook; \
    useradd --uid 10001 --gid 10001 --create-home --shell /usr/sbin/nologin storybook; \
    install -d -o 10001 -g 10001 -m 0700 /data

WORKDIR /app
COPY --from=build /src/backend/target/storybook-backend-*.jar /app/app.jar
COPY --from=build /src/backend/target/lib /app/lib
COPY --from=build /src/backend/target/webapp /app/webapp
COPY --from=build /src/backend/application.properties /app/application.properties
ENV STORYBOOK_DATA=/data \
    STORYBOOK_CONTAINER=true \
    CN1_SERVER_ADDRESS=0.0.0.0 \
    CN1_WEBAPP_ROOT=/app/webapp \
    PORT=8080 \
    CN1_HTTP_MAX_SPOOLED_BODY_MB=251 \
    CN1_HTTP_MAX_UPLOAD_MB=251
VOLUME ["/data"]
EXPOSE 8080
USER 10001:10001
ENTRYPOINT ["java", "-Djava.awt.headless=true", "-cp", "/app/app.jar:/app/lib/*", "dev.teggr.storybook.server.Launcher"]
