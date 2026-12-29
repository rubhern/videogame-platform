#!/usr/bin/env bash

set -Eeuo pipefail

usage() {
  cat <<'EOF'
Usage:
  detect-ci-changes.sh --base <sha> --head <sha> [--full]
  detect-ci-changes.sh --paths-from-stdin [--full]

Writes GitHub-compatible key=value outputs to stdout. Diagnostics go to stderr.
EOF
}

base_sha=""
head_sha=""
full_validation=false
paths_from_stdin=false

while (($# > 0)); do
  case "$1" in
    --base)
      base_sha="${2:-}"
      shift 2
      ;;
    --head)
      head_sha="${2:-}"
      shift 2
      ;;
    --full)
      full_validation=true
      shift
      ;;
    --paths-from-stdin)
      paths_from_stdin=true
      shift
      ;;
    --help)
      usage
      exit 0
      ;;
    *)
      printf 'Unknown argument: %s\n' "$1" >&2
      usage >&2
      exit 2
      ;;
  esac
done

categories=(
  documentation
  openapi
  frontend
  browser
  backend
  migrations
  identity
  provider_fixtures
  container
  private_dev_runtime
  localization_image
  production_runtime
  dependency_images
  build
  ci
  dependencies
  npm_dependencies
  sonar
  codeql_java
  codeql_javascript
)

declare -A selected=()
for category in "${categories[@]}"; do
  selected["$category"]=false
done

enable() {
  local category
  for category in "$@"; do
    selected["$category"]=true
  done
}

enable_all() {
  local category
  for category in "${categories[@]}"; do
    selected["$category"]=true
  done
}

declare -a changed_paths=()
if [[ "$paths_from_stdin" == "true" ]]; then
  mapfile -t changed_paths
else
  if [[ -z "$base_sha" || -z "$head_sha" ]]; then
    printf '%s\n' '--base and --head are required unless --paths-from-stdin is used.' >&2
    usage >&2
    exit 2
  fi
  git rev-parse --verify "${head_sha}^{commit}" >/dev/null
  paths_file="$(mktemp)"
  trap 'rm -f -- "$paths_file"' EXIT
  if [[ "$base_sha" == "0000000000000000000000000000000000000000" ]]; then
    git diff-tree --root --no-commit-id --recursive --name-only -z --no-renames "$head_sha" >"$paths_file"
  else
    git rev-parse --verify "${base_sha}^{commit}" >/dev/null
    git diff --name-only -z --no-renames "$base_sha" "$head_sha" >"$paths_file"
  fi
  mapfile -d '' -t changed_paths <"$paths_file"
fi

unknown_path=false
for path in "${changed_paths[@]}"; do
  [[ -n "$path" ]] || continue
  matched=false

  case "$path" in
    documentation/*)
      enable documentation
      matched=true
      ;;
    docs/architecture/api/openapi.yaml | docs/architecture/api/reference/* | redocly.yaml | tools/openapi-validation/* | scripts/build-openapi-docs.sh | scripts/validate-openapi.sh)
      enable documentation openapi frontend backend
      matched=true
      ;;
    .github/workflows/* | .github/actions/* | .github/dependabot.yml | scripts/detect-ci-changes.sh | scripts/test-ci-change-detection.sh | scripts/verify-ci-results.sh | scripts/validate-actions.sh)
      enable ci documentation
      matched=true
      ;;
    tools/visibility-report/* | tools/growth-loop/* | tools/seo-audit/*)
      enable documentation
      matched=true
      ;;
    *.md | docs/* | .agents/* | .claude/* | .codex/* | .worktreeinclude | .github/ISSUE_TEMPLATE/* | .github/pull_request_template.md | .gitignore | .gitattributes)
      enable documentation
      matched=true
      ;;
    .dockerignore | scripts/inspect-application-oci.py)
      # Shared with the Keycloak build context and the dependency-image OCI inspection.
      enable container build frontend backend dependency_images
      matched=true
      ;;
    Dockerfile | scripts/validate-container-image.sh)
      enable container build frontend backend
      matched=true
      ;;
    scripts/package-application.sh | scripts/validate-browser.sh)
      enable build frontend browser backend container
      matched=true
      ;;
    docker/keycloak/themes/* | docker/keycloak/password-blacklists/* | scripts/build-password-denylist.py)
      # The theme and the password denylist are baked into the published production Keycloak image.
      enable identity browser backend dependency_images
      matched=true
      ;;
    docker/keycloak/remember-me-mapper/* | docker/keycloak/brokered-terms/* | docker/keycloak/verified-signups/* | scripts/probe-remember-me-trust.*)
      enable identity browser backend dependency_images
      matched=true
      ;;
    scripts/validate-identity.sh | scripts/test-keycloak-theme.py | scripts/test-keycloak-mail-configuration.py | scripts/test-keycloak-operator-role.py | docker/keycloak/* | backend/src/main/resources/application*.yaml)
      enable identity browser backend
      matched=true
      ;;
    deploy/public-production/keycloak/*)
      # The production realm is proven by the identity gate; the runtime mounts and consumes it.
      enable identity production_runtime
      matched=true
      ;;
    deploy/private-dev/bin/configure-social-sign-in | scripts/validate-social-sign-in.sh | scripts/test-weekly-signups.py | deploy/public-production/bin/weekly-signups | scripts/test-social-sign-in-keycloak.py | scripts/production_social_sign_in.py | scripts/test-production-social-sign-in.py)
      # Social sign-in (ADR-0045): the actor's journeys run on real Keycloak; the host tool is an operation.
      enable identity production_runtime
      matched=true
      ;;
    deploy/public-production/caddy/*)
      # The edge image is rebuilt and scanned, and its Caddyfile is exercised by the runtime contract.
      enable production_runtime dependency_images
      matched=true
      ;;
    deploy/public-production/* | scripts/prepare_private_production.py | scripts/install_private_production.py | scripts/private_production_control.py | scripts/private_production_acceptance.py | scripts/private_production_upgrade.py | scripts/production_deploy.py | scripts/production_rollback.py | scripts/test-production-rollback.py | scripts/rehearse-production-rollback.py | scripts/production_deployment_evidence.py | scripts/production_recovery_executor.py | scripts/test-production-deploy*.py | scripts/production_registration_notice.py | scripts/private_production_admin.py | scripts/production_public_ingress.py | scripts/test-production-public-ingress.py | scripts/rehearse-private-production-upgrade.py | scripts/validate_private_production_truststore.py | scripts/test-private-production-*.py | scripts/test-public-production-runtime.py | scripts/probe-public-production-edge.py | scripts/public_production_integration.py | scripts/test-public-production-integration.py | scripts/public_production_deployment.py | scripts/test-public-production-deployment.py | scripts/run-production-runtime-browser.sh | scripts/test-production-recovery*.py | scripts/test-production-identity-maintenance.py | scripts/test-production-cleanup.py | scripts/test-production-unverified-cleanup.py | scripts/test-production-account-deletion.py | scripts/rehearse-production-cleanup.py | scripts/measure-edge-limiter-memory.py | scripts/rehearse-production-recovery.py | scripts/reconstruct-production-recovery.py | scripts/test-production-observability.py | scripts/production_observability_smoke.py | scripts/fixtures/production-telemetry.py)
      enable production_runtime
      matched=true
      ;;
    scripts/validate-production-identity.sh | scripts/test-production-realm.py | scripts/test-production-identity-keycloak.py | scripts/check-oidc-issuer-contract.py | scripts/validate-private-dev-identity.sh | scripts/test-private-dev-identity-alignment.py | scripts/fixtures/private-dev-identity/* | scripts/validate-personal-data.sh | scripts/test-personal-data-*.py | scripts/test-private-dev-account-deletion-runner.py | scripts/test-account-deletion*.py)
      # The production realm and its BFF contract are proven only by the real Keycloak identity gate.
      enable identity
      matched=true
      ;;
    backend/src/main/resources/db/dev-seed/*)
      # Both observability fixtures load these seeds; the browser also reads them.
      enable migrations backend browser private_dev_runtime production_runtime
      matched=true
      ;;
    docker/postgres/* | scripts/test-postgres-bootstrap.py)
      # The shared database bootstrap is mounted by the production runtime as well.
      enable migrations backend production_runtime
      matched=true
      ;;
    backend/src/main/resources/db/migration/*)
      # The private-dev and production observability SQL fixtures replay these migrations.
      enable migrations backend private_dev_runtime production_runtime
      matched=true
      ;;
    scripts/validate-migrations.sh | backend/src/main/resources/db/*)
      enable migrations backend
      matched=true
      ;;
    deploy/private-dev/bin/run-application | deploy/private-dev/bin/run-migrations)
      # Environment-neutral secret wrappers that the production runtime also mounts.
      enable documentation build backend migrations identity container private_dev_runtime production_runtime
      matched=true
      ;;
    scripts/provision-grafana-reader.sh)
      enable documentation build backend migrations identity container private_dev_runtime production_runtime
      matched=true
      ;;
    deploy/private-dev/grafana/* | deploy/private-dev/prometheus/* | deploy/private-dev/otel/* | deploy/private-dev/compose.observability.yaml)
      # Canonical definitions feed both private-dev and the production telemetry candidate.
      enable documentation build backend migrations identity container private_dev_runtime production_runtime
      matched=true
      ;;
    deploy/private-dev/keycloak/*)
      # One Keycloak recipe for local, private-dev and the published production image.
      enable documentation build backend migrations identity container private_dev_runtime dependency_images
      matched=true
      ;;
    scripts/test-monthly-return.py | deploy/public-production/bin/monthly-return | deploy/private-dev/bin/personal-data | deploy/private-dev/bin/personal-data-ledger | deploy/private-dev/bin/personal-data-self-service | deploy/private-dev/bin/personal-data-self-service-runner | deploy/private-dev/lib/personal_data_cloud.py | deploy/private-dev/lib/personal_data_archive.py | scripts/test-personal-data-cloud.py)
      enable documentation build backend migrations identity container private_dev_runtime production_runtime
      matched=true
      ;;
    scripts/validate-private-dev-runtime.sh | scripts/private-dev-metrics-check.py | scripts/private-dev-logs-check.py | scripts/test-private-dev-deployment.sh | scripts/test-private-dev-account-deletion.py | scripts/test-private-dev-oidc-provisioning.py | scripts/test-private-dev-oidc-provisioning-keycloak.py | scripts/test-private-dev-identity-commands.py | scripts/test-historical-sync-pilot.py | scripts/fixtures/historical-sync-pilot/* | deploy/private-dev/*)
      enable documentation build backend migrations identity container private_dev_runtime
      matched=true
      ;;
    scripts/backend-artifact.sh)
      enable documentation build browser backend identity container
      matched=true
      ;;
    scripts/local-dependencies.sh | scripts/local-account-deletion.py | scripts/test-local-account-deletion.py | scripts/test-local-observability.sh | scripts/test-local-localization.sh)
      enable documentation build backend migrations identity container private_dev_runtime
      matched=true
      ;;
    compose.yaml | compose.observability.yaml | compose.localization.yaml | compose.account-deletion.yaml)
      enable build container private_dev_runtime identity migrations backend
      matched=true
      ;;
    pom.xml | mvnw | mvnw.cmd | .mvn/*)
      enable documentation build dependencies backend migrations identity browser container sonar codeql_java
      matched=true
      ;;
    backend/pom.xml)
      enable documentation build dependencies backend sonar codeql_java
      matched=true
      ;;
    backend/postman/*)
      enable documentation backend
      matched=true
      ;;
    package.json)
      enable build dependencies npm_dependencies documentation openapi frontend browser codeql_javascript
      matched=true
      ;;
    package-lock.json)
      enable dependencies npm_dependencies documentation openapi frontend codeql_javascript
      matched=true
      ;;
    frontend/package.json | frontend/eslint.config.js | frontend/index.html | frontend/playwright.config.ts | frontend/tsconfig*.json | frontend/vite.config.ts)
      enable build dependencies npm_dependencies frontend browser codeql_javascript
      matched=true
      ;;
    frontend/src/*.test.ts | frontend/src/*.test.tsx | frontend/src/test/*)
      enable frontend codeql_javascript
      matched=true
      ;;
    frontend/tests/oidc-session.spec.ts | frontend/tests/rating-boundary.spec.ts | frontend/tests/password-recovery.spec.ts | frontend/tests/production-identity.spec.ts | frontend/tests/remember-me.spec.ts | frontend/tests/fixtures/registration.ts)
      # These journeys run only inside the real Keycloak identity gate.
      enable frontend browser identity codeql_javascript
      matched=true
      ;;
    frontend/src/shared/brand/gameometro-logo.svg | frontend/src/shared/brand/gameometro-mark.svg | frontend/public/assets/fonts/*)
      # Brand assets copied into the Keycloak theme image.
      enable frontend browser codeql_javascript dependency_images
      matched=true
      ;;
    frontend/src/features/session/* | frontend/src/shared/auth/* | frontend/src/features/*/use-personal-rating.ts)
      enable frontend browser identity codeql_javascript
      matched=true
      ;;
    frontend/src/* | frontend/public/* | frontend/tests/*)
      enable frontend browser codeql_javascript
      matched=true
      ;;
    backend/src/main/java/com/videogameplatform/identity/* | backend/src/test/java/com/videogameplatform/identity/* | backend/src/test/java/com/videogameplatform/api/delivery/SessionSecurityIntegrationTest.java | backend/src/main/java/com/videogameplatform/api/delivery/SessionController.java)
      enable backend identity browser sonar codeql_java
      matched=true
      ;;
    backend/src/main/java/*/adapter/persistence/* | backend/src/test/java/*/adapter/persistence/* | backend/src/test/java/com/videogameplatform/test/PostgreSqlTestDatabase.java)
      enable backend migrations sonar codeql_java
      matched=true
      ;;
    backend/src/main/* | backend/src/test/*)
      enable backend sonar codeql_java
      matched=true
      ;;
    tools/catalogue-localization/*requirements.txt | tools/catalogue-localization/models.json)
      enable backend container localization_image dependencies codeql_java dependency_images
      matched=true
      ;;
    tools/catalogue-localization/* | scripts/localize-catalogue.py)
      enable backend container localization_image codeql_java dependency_images
      matched=true
      ;;
    tools/igdb-poc/pom.xml)
      enable provider_fixtures dependencies codeql_java
      matched=true
      ;;
    tools/igdb-poc/src/main/java/* | tools/igdb-poc/src/test/java/*)
      enable provider_fixtures codeql_java
      matched=true
      ;;
    tools/igdb-poc/*)
      enable provider_fixtures
      matched=true
      ;;
    scripts/validate-dependency-image.sh | scripts/check-dependency-image-content.py)
      enable dependency_images
      matched=true
      ;;
    scripts/validate-docs.sh | scripts/validate-prerequisites.sh | .env.example | backend/.env.example)
      enable documentation
      matched=true
      ;;
    scripts/*)
      enable ci build
      matched=true
      ;;
  esac

  if [[ "$matched" == "false" ]]; then
    printf 'Unclassified path activates all CI categories: %s\n' "$path" >&2
    unknown_path=true
  fi
done

if [[ "$unknown_path" == "true" || "${selected[ci]}" == "true" || "$full_validation" == "true" ]]; then
  enable_all
fi

for category in "${categories[@]}"; do
  printf '%s=%s\n' "$category" "${selected[$category]}"
done
printf 'changed_files_count=%d\n' "${#changed_paths[@]}"

printf 'CI change classification (%d path(s), full=%s):' \
  "${#changed_paths[@]}" "$full_validation" >&2
for category in "${categories[@]}"; do
  if [[ "${selected[$category]}" == "true" ]]; then
    printf ' %s' "$category" >&2
  fi
done
printf '\n' >&2
