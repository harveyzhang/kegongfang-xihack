# Build context is repository root; .dockerignore admits only the jar and startup scripts.
ARG JAVA_RUNTIME_IMAGE=eclipse-temurin:21-jre-jammy
FROM ${JAVA_RUNTIME_IMAGE}
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg curl tini util-linux \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 kgf && useradd --uid 10001 --gid 10001 --no-create-home kgf \
    && mkdir -p /ruoyi/server/temp /ruoyi/server/logs \
    && chown -R 10001:10001 /ruoyi/server
WORKDIR /ruoyi/server
COPY --chown=10001:10001 backend/ruoyi-admin/target/ruoyi-admin.jar app.jar
COPY --chmod=755 deploy/prod/bin/backend-start.sh /usr/local/bin/kgf-start
COPY --chmod=755 deploy/prod/bin/heavy.sh /usr/local/bin/kgf-heavy
COPY --chmod=755 deploy/prod/bin/health.sh /usr/local/bin/kgf-health
COPY --chmod=755 deploy/prod/bin/media-tool.sh /usr/local/bin/kgf-ffmpeg
COPY --chmod=755 deploy/prod/bin/media-tool.sh /usr/local/bin/kgf-ffprobe
USER 10001:10001
ENV LANG=C.UTF-8 LC_ALL=C.UTF-8
EXPOSE 8090
ENTRYPOINT ["/usr/bin/tini", "--", "/usr/local/bin/kgf-start"]
