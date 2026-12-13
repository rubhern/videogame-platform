# syntax=docker/dockerfile:1
# Public-production edge (#275): the stock Caddy release plus one owner-approved module,
# mholt/caddy-ratelimit, pinned to an exact commit. Built, inspected and scanned only by
# scripts/validate-dependency-image.sh and published by trusted main; never on the host.
# Go verifies every module of the resolved graph against the public checksum database.
# scripts/check-dependency-image-content.py owns the module policy, including the security
# override below, which is removed as soon as stock Caddy ships the fixed version.
ARG CADDY_BUILDER_IMAGE=caddy:2.11.7-builder-alpine@sha256:d718a1d1431403c4a46698f33ad1c0f9dd5dd7fe2bae654d1027d275b6fb5fd7
ARG CADDY_IMAGE=caddy:2.11.7-alpine@sha256:eb4d35b7452d1ab6171fbdbe8d9275b2301dad6dad92115d91e19fb9b24d510f

FROM ${CADDY_BUILDER_IMAGE} AS build
ARG CADDY_VERSION=v2.11.7
ARG CADDY_RATELIMIT_MODULE=github.com/mholt/caddy-ratelimit@5625512f24f6f59d6f64fb3aafe5eecff0b286db
# Caddy's public HTTP/2 server is golang.org/x/net/http2; v0.59.0 has reachable denial-of-service
# advisories; v0.62.0 also fixes GO-2026-6860 and GO-2026-6866, and v0.64.0 GO-2026-7051 and
# GO-2026-7052.
ARG CADDY_NET_OVERRIDE=golang.org/x/net=golang.org/x/net@v0.64.0
# GO-2026-6865: panic on two-block frames. Stock Caddy's compression stack uses this module.
ARG CADDY_COMPRESS_OVERRIDE=github.com/klauspost/compress=github.com/klauspost/compress@v1.20.2
# GO-2026-6974 and GO-2026-6975: attribute-limit bypass and baggage-parsing amplification in
# OpenTelemetry Go, which stock Caddy's tracing uses. Fixed in v1.47.0 of the core modules.
ARG CADDY_OTEL_OVERRIDE=go.opentelemetry.io/otel=go.opentelemetry.io/otel@v1.47.0
ARG CADDY_OTEL_SDK_OVERRIDE=go.opentelemetry.io/otel/sdk=go.opentelemetry.io/otel/sdk@v1.47.0
ARG CADDY_OTEL_TRACE_OVERRIDE=go.opentelemetry.io/otel/trace=go.opentelemetry.io/otel/trace@v1.47.0
ARG CADDY_OTEL_SDK_LOG_OVERRIDE=go.opentelemetry.io/otel/sdk/log=go.opentelemetry.io/otel/sdk/log@v1.47.0
# GO-2026-5932: the unmaintained x/crypto/openpgp package, fixed in a commit that v0.60.0 tags.
# x/net v0.64.0 requires v0.60.0, so the override follows the graph instead of pinning that commit.
ARG CADDY_CRYPTO_OVERRIDE=golang.org/x/crypto=golang.org/x/crypto@v0.60.0
# GO-2026-6810: denial of service when parsing RSA JWKs in go-jose v4, fixed in v4.1.6.
ARG CADDY_JOSE_OVERRIDE=github.com/go-jose/go-jose/v4=github.com/go-jose/go-jose/v4@v4.1.6
# GO-2026-6823 and GO-2026-6824: X-Forwarded-For client-IP spoofing and route-context mutation in
# chi v5 middleware, fixed in v5.4.0 and v5.5.0.
ARG CADDY_CHI_OVERRIDE=github.com/go-chi/chi/v5=github.com/go-chi/chi/v5@v5.5.0
# GO-2026-6859 (fixed in go1.27.4) and GO-2026-7037, GO-2026-7038, GO-2026-7039, GO-2026-7049,
# GO-2026-7051 and GO-2026-7052 in the standard library (fixed in go1.27.5). The pinned builder
# ships go1.27.3; Go fetches this exact toolchain and verifies it against the checksum database.
# Remove it once the builder image ships go1.27.5 or later.
ENV CGO_ENABLED=0 \
    GOTOOLCHAIN=go1.27.5 \
    GOFLAGS=-trimpath \
    GOPROXY=https://proxy.golang.org \
    GONOSUMDB= \
    GOPRIVATE= \
    GOSUMDB=sum.golang.org
RUN xcaddy build "$CADDY_VERSION" --output /out/caddy --with "$CADDY_RATELIMIT_MODULE" \
        --replace "$CADDY_NET_OVERRIDE" --replace "$CADDY_COMPRESS_OVERRIDE" --replace "$CADDY_CRYPTO_OVERRIDE" \
        --replace "$CADDY_OTEL_OVERRIDE" --replace "$CADDY_OTEL_SDK_OVERRIDE" --replace "$CADDY_OTEL_TRACE_OVERRIDE" \
        --replace "$CADDY_OTEL_SDK_LOG_OVERRIDE" --replace "$CADDY_JOSE_OVERRIDE" --replace "$CADDY_CHI_OVERRIDE" \
    && /out/caddy list-modules | grep -qx 'http.handlers.rate_limit'

FROM ${CADDY_IMAGE}
# The stock image's user, paths and Caddyfile command are kept. Its curl client is unused
# by Caddy (a static Go binary) and by every edge procedure, so it is removed with the
# libraries only it needs, including brotli-libs (CVE-2026-111497 in 1.2.0-r0).
RUN apk del --no-cache curl
COPY --from=build /out/caddy /usr/bin/caddy
