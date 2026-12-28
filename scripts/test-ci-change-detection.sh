#!/usr/bin/env bash

set -Eeuo pipefail

repository_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
detector="$repository_root/scripts/detect-ci-changes.sh"
result_verifier="$repository_root/scripts/verify-ci-results.sh"

failures=0

run_case() {
  local name="$1"
  local paths="$2"
  local enabled_csv="$3"
  local disabled_csv="$4"
  local extra_argument="${5:-}"
  local output

  if [[ -n "$extra_argument" ]]; then
    output="$(printf '%s\n' "$paths" | "$detector" --paths-from-stdin "$extra_argument")"
  else
    output="$(printf '%s\n' "$paths" | "$detector" --paths-from-stdin)"
  fi

  local category
  IFS=',' read -r -a enabled <<<"$enabled_csv"
  for category in "${enabled[@]}"; do
    if ! grep -qx "${category}=true" <<<"$output"; then
      printf 'FAIL %-24s expected %s=true\n' "$name" "$category" >&2
      failures=$((failures + 1))
    fi
  done

  IFS=',' read -r -a disabled <<<"$disabled_csv"
  for category in "${disabled[@]}"; do
    if ! grep -qx "${category}=false" <<<"$output"; then
      printf 'FAIL %-24s expected %s=false\n' "$name" "$category" >&2
      failures=$((failures + 1))
    fi
  done

  printf 'PASS %-24s\n' "$name"
}

run_case "visibility collector" "tools/visibility-report/collect.py" "documentation" "frontend,backend,browser,identity,container,ci"
run_case "growth log tool" "tools/growth-loop/growth_log.py" "documentation" "frontend,backend,browser,identity,container,ci"
run_case "SEO audit collector" "tools/seo-audit/audit.py" "documentation" "frontend,backend,browser,identity,container,ci"
run_case "catalogue localization" "tools/catalogue-localization/helper.py" "backend,container,codeql_java" "frontend,identity,browser"
run_case "localization dependencies" "tools/catalogue-localization/runtime-requirements.txt" "backend,container,dependencies,codeql_java" "frontend,identity,browser"

run_case application-image-validator \
  'scripts/validate-container-image.sh' \
  'container,build,frontend,backend' \
  'private_dev_runtime,localization_image,production_runtime'

run_case private-notifications \
  'deploy/private-dev/grafana/check-notifications.py' \
  'private_dev_runtime,container,production_runtime' \
  'localization_image'

run_case docs-only \
  'docs/product/product-brief.md' \
  'documentation' \
  'openapi,frontend,browser,backend,migrations,identity,provider_fixtures,container,production_runtime,dependency_images,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case openapi \
  'docs/architecture/api/openapi.yaml' \
  'documentation,openapi,frontend,backend' \
  'browser,migrations,identity,provider_fixtures,container,ci,sonar'

run_case frontend \
  'frontend/src/features/releases/releases-shell.tsx' \
  'frontend,browser,codeql_javascript' \
  'backend,migrations,identity,provider_fixtures,container,sonar'

run_case frontend-unit-test \
  'frontend/src/features/releases/releases-shell.test.tsx' \
  'frontend,codeql_javascript' \
  'browser,backend,migrations,identity,provider_fixtures,container,sonar'

run_case frontend-identity-journey \
  'frontend/tests/rating-boundary.spec.ts' \
  'frontend,browser,identity,codeql_javascript' \
  'backend,migrations,provider_fixtures,container,sonar'

run_case remember-me-provider \
  'docker/keycloak/remember-me-mapper/src/com/videogameplatform/keycloak/RememberMeMapper.java' \
  'identity,browser,backend,dependency_images' \
  'frontend,migrations'

run_case remember-me-journey \
  'frontend/tests/remember-me.spec.ts' \
  'frontend,browser,identity' \
  'backend,migrations'

run_case production-identity-journey \
  'frontend/tests/production-identity.spec.ts' \
  'frontend,browser,identity,codeql_javascript' \
  'backend,migrations,provider_fixtures,container,sonar'

run_case password-recovery-journey \
  'frontend/tests/password-recovery.spec.ts' \
  'frontend,browser,identity,codeql_javascript' \
  'backend,migrations,provider_fixtures,container,sonar'

run_case production-identity \
  $'deploy/public-production/keycloak/import/gameometro-realm.json\nscripts/validate-production-identity.sh\nscripts/test-production-realm.py\nscripts/test-production-identity-keycloak.py\nscripts/check-oidc-issuer-contract.py' \
  'identity,production_runtime' \
  'documentation,openapi,frontend,browser,backend,migrations,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case social-sign-in \
  $'deploy/private-dev/bin/configure-social-sign-in\nscripts/validate-social-sign-in.sh\nscripts/test-weekly-signups.py\ndeploy/public-production/bin/weekly-signups\nscripts/test-social-sign-in-keycloak.py\nscripts/production_social_sign_in.py\nscripts/test-production-social-sign-in.py' \
  'identity,production_runtime' \
  'documentation,openapi,frontend,browser,backend,migrations,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case brokered-terms-authenticator \
  'docker/keycloak/brokered-terms/src/com/videogameplatform/keycloak/BrokeredTermsAuthenticatorFactory.java' \
  'identity,browser,backend,dependency_images' \
  'documentation,openapi,frontend,migrations,provider_fixtures,production_runtime'

run_case verified-signups \
  'docker/keycloak/verified-signups/src/com/videogameplatform/keycloak/VerifiedSignups.java' \
  'identity,browser,backend,dependency_images' \
  'documentation,openapi,frontend,migrations,provider_fixtures,production_runtime'

run_case private-production-admin \
  $'scripts/production_registration_notice.py\nscripts/private_production_admin.py\nscripts/test-private-production-admin.py\nscripts/test-private-production-admin-docker.py\ndeploy/public-production/bin/configure-keycloak-admin' \
  'production_runtime' \
  'identity,backend,frontend,container,dependency_images'

run_case public-production-runtime \
  $'deploy/public-production/compose.yaml\ndeploy/public-production/runtime.env.example\ndeploy/public-production/caddy/Caddyfile\ndeploy/public-production/bin/run-keycloak\nscripts/test-public-production-runtime.py\nscripts/probe-public-production-edge.py\nscripts/public_production_integration.py\nscripts/test-public-production-integration.py\nscripts/public_production_deployment.py\nscripts/test-public-production-deployment.py\nscripts/run-production-runtime-browser.sh\nscripts/test-production-recovery.py\nscripts/test-production-recovery-lock.py\nscripts/rehearse-production-recovery.py' \
  'production_runtime' \
  'documentation,openapi,frontend,browser,backend,migrations,identity,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case public-production-deployment \
  'scripts/public_production_deployment.py' \
  'production_runtime' \
  'documentation,backend,frontend,identity,container,ci'

run_case public-production-deployment-tests \
  'scripts/test-public-production-deployment.py' \
  'production_runtime' \
  'documentation,backend,frontend,identity,container,ci'

run_case shared-recovery-primitives \
  $'deploy/private-dev/bin/personal-data\ndeploy/private-dev/bin/personal-data-ledger\nscripts/test-monthly-return.py\ndeploy/public-production/bin/monthly-return' \
  'production_runtime,container,identity,documentation' \
  'frontend,ci'

run_case public-production-readme \
  'deploy/public-production/README.md' \
  'documentation' \
  'production_runtime,identity,container,build,ci'

run_case shared-secret-wrappers \
  $'deploy/private-dev/bin/run-application\ndeploy/private-dev/bin/run-migrations' \
  'production_runtime,container,identity,backend,migrations' \
  'frontend,ci'

run_case database-bootstrap \
  $'docker/postgres/init/001-create-databases.sh\nscripts/test-postgres-bootstrap.py' \
  'migrations,backend,production_runtime' \
  'container,identity,frontend,ci'

run_case dependency-image-scripts \
  $'scripts/validate-dependency-image.sh\nscripts/check-dependency-image-content.py' \
  'dependency_images' \
  'documentation,openapi,frontend,browser,backend,migrations,identity,provider_fixtures,container,production_runtime,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case keycloak-recipe \
  'deploy/private-dev/keycloak/Dockerfile' \
  'dependency_images,identity,container' \
  'frontend,production_runtime,ci'

run_case keycloak-theme \
  'docker/keycloak/themes/gameometro/login/theme.properties' \
  'dependency_images,identity,browser' \
  'container,production_runtime,ci'

run_case keycloak-password-denylist \
  $'docker/keycloak/password-blacklists/gameometro-common-passwords.txt\nscripts/build-password-denylist.py' \
  'dependency_images,identity,browser' \
  'container,production_runtime,ci'

run_case keycloak-brand-asset \
  $'frontend/src/shared/brand/gameometro-mark.svg\nfrontend/public/assets/fonts/mona-sans-latin.woff2' \
  'dependency_images,frontend,browser' \
  'container,identity,ci'

run_case localizer-image-source \
  'tools/catalogue-localization/helper.py' \
  'dependency_images,backend,container' \
  'identity,production_runtime,ci'

run_case edge-image-recipe \
  $'deploy/public-production/caddy/Dockerfile\ndeploy/public-production/caddy/Caddyfile' \
  'dependency_images,production_runtime' \
  'container,identity,frontend,ci'

run_case production-compose-skips-dependency-images \
  'deploy/public-production/compose.yaml' \
  'production_runtime' \
  'dependency_images,container,identity'

run_case unrelated-frontend-skips-dependency-images \
  'frontend/src/features/releases/releases-shell.tsx' \
  'frontend' \
  'dependency_images,container,identity'

run_case root-dockerignore \
  '.dockerignore' \
  'container,dependency_images' \
  'identity,ci'

run_case private-dev-identity \
  $'scripts/validate-private-dev-identity.sh\nscripts/test-private-dev-identity-alignment.py' \
  'identity' \
  'documentation,openapi,frontend,browser,backend,migrations,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case personal-data-procedure \
  $'scripts/validate-personal-data.sh\nscripts/test-personal-data-ledger.py\nscripts/test-personal-data-procedure.py\nscripts/test-personal-data-sessions.py' \
  'identity' \
  'documentation,openapi,frontend,browser,backend,migrations,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case keycloak-theme \
  'scripts/test-keycloak-theme.py' \
  'identity,browser,backend' \
  'frontend,migrations,provider_fixtures,container'

run_case keycloak-mail-configuration \
  'scripts/test-keycloak-mail-configuration.py' \
  'identity,browser,backend' \
  'frontend,migrations,provider_fixtures,container'

run_case keycloak-operator-role \
  'scripts/test-keycloak-operator-role.py' \
  'identity,browser,backend' \
  'frontend,migrations,provider_fixtures,container'

run_case backend \
  'backend/src/main/java/com/videogameplatform/catalogue/application/internal/ReleaseCatalogueService.java' \
  'backend,sonar,codeql_java' \
  'frontend,browser,migrations,identity,provider_fixtures,container'

run_case backend-postman \
  'backend/postman/actuator.postman_collection.json' \
  'documentation,backend' \
  'openapi,frontend,browser,migrations,identity,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case migration \
  'backend/src/main/resources/db/migration/V99999999_000000__test.sql' \
  'backend,migrations,private_dev_runtime,production_runtime' \
  'frontend,browser,identity,provider_fixtures,container'

run_case development-seed \
  'backend/src/main/resources/db/dev-seed/V99999999_000000__test.sql' \
  'backend,migrations,browser,private_dev_runtime,production_runtime' \
  'frontend,identity,provider_fixtures,container'

run_case agent-configuration \
  $'CLAUDE.md\nAGENTS.md\n.claude/settings.json\n.claude/rules/hexagonal-boundaries.md\n.claude/skills/validate\n.worktreeinclude' \
  'documentation' \
  'openapi,frontend,browser,backend,migrations,identity,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case agent-skills \
  $'.agents/skills/validate/SKILL.md\n.codex/config.toml' \
  'documentation' \
  'openapi,frontend,browser,backend,migrations,identity,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case backend-artifact \
  'scripts/backend-artifact.sh' \
  'documentation,build,browser,backend,identity,container' \
  'openapi,frontend,migrations,provider_fixtures,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case local-dependencies \
  $'scripts/local-dependencies.sh\nscripts/test-local-observability.sh' \
  'documentation,build,backend,migrations,identity,container' \
  'openapi,frontend,browser,provider_fixtures,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case private-dev-account-deletion-activation \
  $'deploy/private-dev/compose.account-deletion.yaml\nscripts/test-private-dev-account-deletion.py' \
  'documentation,build,backend,migrations,identity,container' \
  'openapi,frontend,browser,provider_fixtures,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case private-dev-account-deletion-runner \
  'scripts/test-private-dev-account-deletion-runner.py' \
  'identity' \
  'frontend,browser,provider_fixtures,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case local-account-deletion \
  $'compose.account-deletion.yaml\nscripts/local-account-deletion.py\nscripts/test-local-account-deletion.py' \
  'documentation,build,backend,migrations,identity,container' \
  'openapi,frontend,browser,provider_fixtures,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case local-observability \
  'compose.observability.yaml' \
  'backend,migrations,identity,container,build' \
  'documentation,openapi,frontend,browser,provider_fixtures,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case local-localization \
  $'compose.localization.yaml\nscripts/test-local-localization.sh' \
  'documentation,backend,migrations,identity,container,build' \
  'openapi,frontend,browser,provider_fixtures,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case private-dev-runtime \
  $'scripts/private-dev-metrics-check.py\nscripts/private-dev-logs-check.py\ndeploy/private-dev/compose.yaml\ndeploy/private-dev/otel/collector.yaml\ndeploy/private-dev/bin/deploy-private-dev\ndeploy/private-dev/bin/provision-oidc-smoke-user\nscripts/validate-private-dev-runtime.sh\nscripts/test-private-dev-deployment.sh\nscripts/test-private-dev-oidc-provisioning.py\nscripts/test-private-dev-oidc-provisioning-keycloak.py\nscripts/test-private-dev-identity-commands.py\nscripts/test-historical-sync-pilot.py\nscripts/fixtures/historical-sync-pilot/fake_docker.py\ndeploy/private-dev/bin/historical-sync-pilot\ndeploy/private-dev/bin/configure-keycloak-identity' \
  'documentation,build,backend,migrations,identity,container' \
  'openapi,frontend,browser,provider_fixtures,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case identity \
  'backend/src/main/java/com/videogameplatform/identity/configuration/IdentitySecurityConfiguration.java' \
  'backend,browser,identity,sonar,codeql_java' \
  'frontend,migrations,provider_fixtures,container'

run_case docker \
  'Dockerfile' \
  'container,build,frontend,backend' \
  'browser,migrations,identity,provider_fixtures,sonar'

run_case oci-inspection \
  'scripts/inspect-application-oci.py' \
  'container,build,frontend,backend' \
  'browser,migrations,identity,provider_fixtures,sonar'

run_case igdb \
  'tools/igdb-poc/src/test/resources/fixtures/example.json' \
  'provider_fixtures' \
  'frontend,browser,backend,migrations,identity,container,sonar,codeql_java'

run_case igdb-java \
  'tools/igdb-poc/src/main/java/com/videogameplatform/tools/igdb/IgdbPocApplication.java' \
  'provider_fixtures,codeql_java' \
  'frontend,browser,backend,migrations,identity,container,sonar'

run_case workflow \
  '.github/workflows/build-and-verify.yml' \
  'documentation,openapi,frontend,browser,backend,migrations,identity,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript' \
  ''

run_case frontend-backend \
  $'frontend/src/pages/releases-page.tsx\nbackend/src/main/java/com/videogameplatform/catalogue/application/internal/ReleaseCatalogueService.java' \
  'frontend,browser,backend,sonar,codeql_java,codeql_javascript' \
  'migrations,identity,provider_fixtures,container'

run_case root-build \
  'pom.xml' \
  'documentation,build,dependencies,backend,migrations,identity,browser,container,sonar,codeql_java' \
  'frontend,provider_fixtures,npm_dependencies,codeql_javascript'

run_case npm-lock \
  'package-lock.json' \
  'documentation,openapi,frontend,dependencies,npm_dependencies,codeql_javascript' \
  'browser,backend,migrations,identity,provider_fixtures,container,sonar,codeql_java'

run_case push-main-full \
  'docs/product/product-brief.md' \
  'documentation,openapi,frontend,browser,backend,migrations,identity,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript' \
  '' \
  '--full'

run_case documentation-portal-isolated \
  $'documentation/package.json\ndocumentation/src/styles/portal.css\ndocumentation/deploy/compose.private-dev.yaml\ndocumentation/deploy/documentation-serve' \
  'documentation' \
  'openapi,frontend,browser,backend,migrations,identity,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript'

run_case unknown-fail-safe \
  'new-top-level-runtime.conf' \
  'documentation,openapi,frontend,browser,backend,migrations,identity,provider_fixtures,container,build,ci,dependencies,npm_dependencies,sonar,codeql_java,codeql_javascript' \
  ''

range_repository="$(mktemp -d)"
cleanup() {
  rm -r -- "$range_repository"
}
trap cleanup EXIT

git -C "$range_repository" init --quiet
git -C "$range_repository" config user.name 'CI classifier test'
git -C "$range_repository" config user.email 'ci-classifier@localhost.invalid'
mkdir -p \
  "$range_repository/docs/product" \
  "$range_repository/backend/src/main/java/example" \
  "$range_repository/frontend/src/features"
printf 'base\n' >"$range_repository/docs/product/changed.md"
printf 'base\n' >"$range_repository/backend/src/main/java/example/Deleted.java"
printf 'base\n' >"$range_repository/frontend/src/features/renamed.tsx"
git -C "$range_repository" add .
git -C "$range_repository" commit --quiet -m base
range_base="$(git -C "$range_repository" rev-parse HEAD)"

printf 'modified\n' >>"$range_repository/docs/product/changed.md"
rm -- "$range_repository/backend/src/main/java/example/Deleted.java"
mkdir -p "$range_repository/tools/igdb-poc/src/test/resources/fixtures"
mv \
  "$range_repository/frontend/src/features/renamed.tsx" \
  "$range_repository/tools/igdb-poc/src/test/resources/fixtures/renamed.json"
printf 'FROM scratch\n' >"$range_repository/Dockerfile"
git -C "$range_repository" add -A
git -C "$range_repository" commit --quiet -m head
range_head="$(git -C "$range_repository" rev-parse HEAD)"

range_output="$(
  cd "$range_repository"
  "$detector" --base "$range_base" --head "$range_head"
)"
for category in documentation frontend backend provider_fixtures container build; do
  if ! grep -qx "${category}=true" <<<"$range_output"; then
    printf 'FAIL git-range-paths          expected %s=true\n' "$category" >&2
    failures=$((failures + 1))
  fi
done
printf 'PASS git-range-paths          added/modified/deleted/renamed\n'

"$result_verifier" \
  documentation true success \
  backend false skipped >/dev/null

if "$result_verifier" backend true skipped >/dev/null 2>&1; then
  printf 'FAIL required-result-gate     accepted a skipped required job\n' >&2
  failures=$((failures + 1))
else
  printf 'PASS required-result-gate\n'
fi

if "$result_verifier" backend false failure >/dev/null 2>&1; then
  printf 'FAIL inapplicable-result-gate accepted a failed job\n' >&2
  failures=$((failures + 1))
else
  printf 'PASS inapplicable-result-gate\n'
fi

for unexpected_result in failure cancelled; do
  if "$result_verifier" backend true "$unexpected_result" >/dev/null 2>&1; then
    printf 'FAIL required-%-16s accepted result=%s\n' "$unexpected_result" "$unexpected_result" >&2
    failures=$((failures + 1))
  else
    printf 'PASS required-%s-result-gate\n' "$unexpected_result"
  fi
done

if "$result_verifier" backend false success >/dev/null 2>&1; then
  printf 'FAIL unexpected-execution-gate accepted a successful inapplicable job\n' >&2
  failures=$((failures + 1))
else
  printf 'PASS unexpected-execution-gate\n'
fi


run_case production-observability \
  $'deploy/public-production/compose.observability.yaml\nscripts/test-production-observability.py\nscripts/production_observability_smoke.py\nscripts/fixtures/production-telemetry.py' \
  'production_runtime' 'backend,frontend,container,identity,ci'
run_case shared-telemetry \
  $'deploy/private-dev/grafana/dashboards/vgp-runtime.json\ndeploy/private-dev/otel/collector.yaml' \
  'production_runtime,container,backend' 'frontend,ci'

run_case production-cleanup-transport "deploy/public-production/bin/recovery-personal-data" "production_runtime" "frontend,backend,identity,browser"
run_case production-cleanup-exercise "scripts/rehearse-production-cleanup.py" "production_runtime" "frontend,backend,identity,browser"
run_case production-cleanup-tests "scripts/test-production-cleanup.py" "production_runtime" "frontend,backend,identity,browser"

for private_source in scripts/production_deployment_evidence.py scripts/production_rollback.py scripts/test-production-rollback.py scripts/rehearse-production-rollback.py scripts/test-production-deploy-docker.py scripts/production_deploy.py scripts/production_recovery_executor.py scripts/test-production-deploy.py scripts/prepare_private_production.py scripts/install_private_production.py scripts/private_production_acceptance.py scripts/test-private-production-acceptance.py scripts/private_production_upgrade.py scripts/rehearse-private-production-upgrade.py scripts/test-private-production-upgrade.py scripts/test-private-production-upgrade-compatibility.py scripts/test-private-production-preparation.py scripts/test-private-production-installation.py scripts/private_production_control.py scripts/validate_private_production_truststore.py scripts/test-private-production-control.py scripts/test-private-production-control-docker.py; do
  run_case "private-production-${private_source##*/}" "$private_source" \
    'production_runtime' 'backend,frontend,identity,container,build'
done

if ((failures > 0)); then
  printf 'CI change-detection tests failed with %d problem(s).\n' "$failures" >&2
  exit 1
fi

python3 "$repository_root/scripts/test-ci-delivery.py"
python3 "$repository_root/scripts/test-private-dev-promotion.py"

printf 'CI change-detection tests passed.\n'
