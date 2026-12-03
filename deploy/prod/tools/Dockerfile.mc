# Locally-built acceptance/administration tool, not a MinIO-published container.
# Official annotated release: RELEASE.2025-08-13T08-35-41Z
# Source commit: 7394ce0dd2a80935aded936b09fa12cbb3cb8096
# Both base references are official ECR multi-platform indexes; BuildKit selects the platform.
ARG GO_IMAGE=public.ecr.aws/docker/library/golang@sha256:6dc1438aa1566f753bba3dbc5e3a1c4aa5de0a3b7b5f8c215d04d3d4ce1e811b
ARG RUNTIME_IMAGE=public.ecr.aws/docker/library/alpine@sha256:5291449c3df73caf6ed85e649dec1b9e818b39a5d8c871e97afc13e9cd5e8fa8
FROM --platform=$BUILDPLATFORM ${GO_IMAGE} AS build
ARG TARGETOS
ARG TARGETARCH
# A reachable mirror may be supplied for this public dependency build only.
# The Go checksum database identity and upstream go.sum remain fixed.
ARG GOPROXY=https://proxy.golang.org
ENV CGO_ENABLED=0 GOTOOLCHAIN=local GOMAXPROCS=2 GOFLAGS="-mod=readonly -p=2" \
    GOSUMDB=sum.golang.org GOPRIVATE="" GONOSUMDB=""
WORKDIR /src
RUN timeout --kill-after=5s 60s curl --fail --silent --show-error --location \
      --connect-timeout 10 --max-time 55 \
      https://codeload.github.com/minio/mc/tar.gz/7394ce0dd2a80935aded936b09fa12cbb3cb8096 -o /tmp/mc.tar.gz \
    && printf '%s  %s\n' 95cd293c7119f16921a6dc515a1fb74a2227f19fd994b9c8b770a154e802ac44 /tmp/mc.tar.gz | sha256sum -c - \
    && tar -xzf /tmp/mc.tar.gz --strip-components=1 -C /src \
    && printf '%s  go.mod\n%s  go.sum\n' \
      76dbbad8795627d32a7d1a271d0b6a16a6bd4c0956262467a3b54d36ae67d622 \
      1592c97fca12c8ccb99f3bf1a3dc3627f4449e3b29ae78c3ff84e33e2acc8bf9 > /tmp/upstream-modules.sha256 \
    && sha256sum -c /tmp/upstream-modules.sha256
RUN GOPROXY="${GOPROXY}" timeout --kill-after=5s 240s go mod download -x \
    && timeout --kill-after=5s 60s go mod verify \
    && sha256sum -c /tmp/upstream-modules.sha256
RUN test "$TARGETOS" = linux && { test "$TARGETARCH" = amd64 || test "$TARGETARCH" = arm64; } \
    && GOOS="$TARGETOS" GOARCH="$TARGETARCH" GOPROXY="${GOPROXY}" timeout --kill-after=5s 240s \
      go build -v -trimpath -buildvcs=false \
      -ldflags="-s -w -X github.com/minio/mc/cmd.CopyrightYear=2025 -X github.com/minio/mc/cmd.Version=2025-08-13T08:35:41Z -X github.com/minio/mc/cmd.ReleaseTag=RELEASE.2025-08-13T08-35-41Z -X github.com/minio/mc/cmd.CommitID=7394ce0dd2a80935aded936b09fa12cbb3cb8096" \
      -o /out/mc . \
    && sha256sum -c /tmp/upstream-modules.sha256

FROM ${RUNTIME_IMAGE}
RUN adduser -D -u 10001 kgf
COPY --from=build /out/mc /usr/local/bin/mc
COPY --from=build /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/ca-certificates.crt
COPY --from=build /src/LICENSE /licenses/minio-mc-LICENSE
LABEL org.opencontainers.image.source="https://github.com/minio/mc" \
      org.opencontainers.image.revision="7394ce0dd2a80935aded936b09fa12cbb3cb8096" \
      org.opencontainers.image.version="RELEASE.2025-08-13T08-35-41Z-kgf-local-build" \
      org.opencontainers.image.licenses="AGPL-3.0" \
      org.opencontainers.image.description="KGF tool built from pinned official MinIO source; not a vendor-published container"
ENV MC_CONFIG_DIR=/tmp/mc
USER 10001:10001
ENTRYPOINT ["/usr/local/bin/mc"]
