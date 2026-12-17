# syntax=docker/dockerfile:1.20@sha256:26147acbda4f14c5add9946e2fd2ed543fc402884fd75146bd342a7f6271dc1d

ARG NODE_IMAGE=node:24.19.0-bookworm-slim@sha256:3638d9a6fe4030bd716be989438248074489337ba3275657f93595428be4fc03
ARG JDK_IMAGE=eclipse-temurin:25.0.4_7-jdk-noble@sha256:534968c051301957beae735e7ba1db54d99ddecf08746d3b9d4f318cc132dbc3
ARG JRE_IMAGE=eclipse-temurin:25.0.4_7-jre-alpine-3.23@sha256:f8b38ad02cacf5a1618a329dd22915fb1e2f2914fe6242e6daaf5cc7d22d6677

FROM --platform=$BUILDPLATFORM ${NODE_IMAGE} AS frontend-build

WORKDIR /workspace

COPY package.json package-lock.json ./
COPY frontend/package.json frontend/package.json

RUN --mount=type=cache,target=/root/.npm \
    npm ci --ignore-scripts

COPY docs/architecture/api/openapi.yaml docs/architecture/api/openapi.yaml
COPY docs/legal/public-texts-es.md docs/legal/public-texts-es.md
COPY scripts/prepare-legal-content.mjs scripts/prepare-legal-content.mjs
COPY deploy/public-production/keycloak/import/gameometro-realm.json deploy/public-production/keycloak/import/gameometro-realm.json
COPY docker/keycloak/import/videogame-platform-realm.json docker/keycloak/import/videogame-platform-realm.json
COPY frontend frontend

ARG APPLICATION_VERSION
ARG SOURCE_REVISION=local-development

RUN node --version \
    && npm --version \
    && npm run frontend:generate-api \
    && APPLICATION_VERSION="${APPLICATION_VERSION:?Build caller must supply the reactor version}" \
       SOURCE_REVISION="${SOURCE_REVISION}" npm run frontend:build

# CI supplies a named context. Local builds start with an empty Maven cache.
FROM scratch AS maven-seed

FROM --platform=$BUILDPLATFORM ${JDK_IMAGE} AS backend-build

ARG SOURCE_REVISION=local-development

WORKDIR /workspace

COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY backend/pom.xml backend/pom.xml
COPY backend/src backend/src
COPY docs/architecture/api/openapi.yaml docs/architecture/api/openapi.yaml
COPY scripts/backend-artifact.sh scripts/maven-with-resolution-retry.sh scripts/
COPY --from=frontend-build /workspace/frontend/dist frontend/dist

RUN --mount=type=cache,from=maven-seed,target=/root/.m2,sharing=locked \
    bash scripts/maven-with-resolution-retry.sh --batch-mode --no-transfer-progress \
      -Pwith-frontend,production-image \
      -Dmaven.test.skip=true \
      -Dsource.revision="${SOURCE_REVISION}" \
      clean package \
    && application_jar="$(bash scripts/backend-artifact.sh jar)" \
    && cp "$application_jar" /workspace/application.jar

FROM ${JRE_IMAGE} AS runtime

# Alpine publishes security fixes before the Temurin base image is rebuilt with them.
# Upgrading the base packages keeps the runtime free of known HIGH/CRITICAL findings
# without unpinning the base image; the published image remains immutable and is
# identified by its content digest.
RUN apk --no-cache upgrade

ARG APPLICATION_VERSION
ARG SOURCE_REVISION=local-development
ARG SOURCE_URL=https://github.com/rubhern/videogame-platform

RUN test -n "${APPLICATION_VERSION}" \
    || { printf 'APPLICATION_VERSION must be derived from pom.xml by the build caller.\n' >&2; exit 1; }

LABEL org.opencontainers.image.title="VideoGame Platform" \
      org.opencontainers.image.description="VideoGame Platform frontend, same-origin BFF/API and Spring Boot modular monolith" \
      org.opencontainers.image.source="${SOURCE_URL}" \
      org.opencontainers.image.url="${SOURCE_URL}" \
      org.opencontainers.image.revision="${SOURCE_REVISION}" \
      org.opencontainers.image.version="${APPLICATION_VERSION}" \
      org.opencontainers.image.vendor="VideoGame Platform"

RUN addgroup -S -g 10001 application \
    && adduser -S -D -H -u 10001 -G application application

WORKDIR /application

COPY --from=backend-build --chown=10001:10001 \
    /workspace/application.jar \
    /application/application.jar

USER 10001:10001

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/application/application.jar"]
