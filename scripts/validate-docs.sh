#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

required_files=(
  ".env.example"
  ".dockerignore"
  "Dockerfile"
  "backend/.env.example"
  "compose.yaml"
  "docker/keycloak/import/videogame-platform-realm.json"
  "docker/keycloak/import/videogame-platform-users-0.json"
  "docker/postgres/init/001-create-databases.sh"
  "deploy/private-dev/README.md"
  "deploy/private-dev/bin/deploy-private-dev"
  "deploy/private-dev/bin/provision-oidc-smoke-user"
  "deploy/private-dev/bin/run-migrations"
  "deploy/private-dev/compose.yaml"
  "deploy/private-dev/runtime.env.example"
  "deploy/private-dev/smoke/Dockerfile"
  "deploy/private-dev/smoke/deployment-smoke-contract.test.mjs"
  "deploy/private-dev/smoke/deployment-smoke.mjs"
  "deploy/private-dev/smoke/deployment-smoke-order.test.mjs"
  "deploy/private-dev/smoke/package-lock.json"
  "deploy/private-dev/smoke/package.json"
  "deploy/private-dev/smoke/releases-outcome.mjs"
  "deploy/private-dev/smoke/releases-outcome.test.mjs"
  "scripts/test-private-dev-oidc-provisioning.py"
  "scripts/test-private-dev-oidc-provisioning-keycloak.py"
  ".mvn/wrapper/maven-wrapper.properties"
  "AGENTS.md"
  "README.md"
  "backend/README.md"
  "backend/postman/README.md"
  "backend/postman/actuator.postman_collection.json"
  "backend/postman/catalogue-administration.postman_collection.json"
  "backend/postman/catalogue-releases.postman_collection.json"
  "backend/postman/catalogue-search.postman_collection.json"
  "backend/postman/featured-releases.postman_collection.json"
  "backend/postman/game-details.postman_collection.json"
  "backend/postman/game-of-the-year.postman_collection.json"
  "backend/postman/game-reviews.postman_collection.json"
  "backend/postman/game-rankings.postman_collection.json"
  "backend/postman/platform-games.postman_collection.json"
  "backend/postman/upcoming-highlights.postman_collection.json"
  "backend/postman/personal-ratings.postman_collection.json"
  "backend/postman/platform-preferences.postman_collection.json"
  "backend/postman/session.postman_collection.json"
  "backend/postman/spanish-games.postman_collection.json"
  "backend/postman/web-analytics.postman_collection.json"
  "backend/postman/local.postman_environment.json"
  "frontend/README.md"
  "frontend/package.json"
  "frontend/src/shared/api/generated/schema.d.ts"
  "frontend/tsconfig.app.json"
  "frontend/tsconfig.node.json"
  "docs/product/product-brief.md"
  "docs/product/mvp-story-map.md"
  "docs/product/assumptions-and-decisions.md"
  "docs/product/glossary.md"
  "docs/research/README.md"
  "docs/research/competitor-journey-comparison-metacritic.md"
  "docs/research/game-data-providers-spike.md"
  "docs/research/igdb-poc-results.md"
  "docs/research/igdb-poc-sample.csv"
  "docs/research/simulated-round-synthesis.md"
  "docs/reference/video-game-platform-vision.pdf"
  "docs/README.md"
  "docs/development/continuous-integration.md"
  "docs/development/database-migrations.md"
  "docs/development/local-setup.md"
  "docs/development/observability.md"
  "docs/development/openapi.md"
  "docs/development/operations-runbook.md"
  "docs/development/delivery-lifecycle.md"
  "docs/development/work-management.md"
  "docs/development/ai-assistance.md"
  "docs/architecture/domain/mvp-domain-model.md"
  "docs/architecture/application/mvp-use-cases.md"
  "docs/architecture/mvp-solution-architecture.md"
  "docs/architecture/api/api-conventions.md"
  "docs/architecture/api/openapi.yaml"
  "docs/architecture/api/reference/index.html"
  "docs/architecture/deployment/mvp-platform-and-delivery.md"
  "docs/architecture/technology/mvp-technology-baseline.md"
  "docs/architecture/diagrams/README.md"
  "docs/architecture/diagrams/structurizr/workspace.dsl"
  "docs/architecture/diagrams/structurizr/workspace.json"
  "docs/architecture/diagrams/structurizr/structurizr.properties"
  "docs/architecture/diagrams/mermaid/module-context-map.mmd"
  "docs/architecture/diagrams/mermaid/oidc-bff-session-sequence.mmd"
  "docs/architecture/diagrams/mermaid/session-csrf-logout-sequence.mmd"
  "docs/architecture/diagrams/mermaid/rating-intent-authentication-sequence.mmd"
  "docs/architecture/diagrams/mermaid/persistence-ownership.mmd"
  "docs/architecture/diagrams/mermaid/synchronize-bounded-catalogue-sequence.mmd"
  "docs/architecture/diagrams/mermaid/delivery-pipeline.mmd"
  "docs/architecture/diagrams/scripts/render-mermaid.sh"
  "docs/decisions/0001-reference-igdb-cover-images.md"
  "docs/decisions/0002-use-a-modular-monolith-and-relational-data-boundary.md"
  "docs/decisions/0003-use-a-same-origin-bff-and-http-json-api.md"
  "docs/decisions/0004-synchronize-and-serve-local-catalogue-data.md"
  "docs/decisions/0005-host-private-dev-on-oci-always-free.md"
  "docs/decisions/0006-use-postgresql-and-versioned-forward-migrations.md"
  "docs/decisions/0007-use-keycloak-as-the-initial-identity-provider.md"
  "docs/decisions/0008-use-github-actions-and-ghcr-for-initial-delivery.md"
  "docs/decisions/0009-use-opentelemetry-compatible-instrumentation.md"
  "docs/decisions/0010-use-java-25-spring-boot-4-and-spring-modulith.md"
  "docs/decisions/0011-use-postgresql-and-flyway-for-application-persistence.md"
  "docs/decisions/0012-use-react-typescript-and-vite-for-the-web-frontend.md"
  "docs/decisions/0013-use-model-backed-and-purpose-specific-architecture-diagrams.md"
  "docs/decisions/0014-generate-backend-http-contracts-from-openapi.md"
  "docs/decisions/0015-query-published-release-pages-with-postgresql.md"
  "docs/decisions/0016-search-the-bounded-catalogue-with-postgresql-text-search.md"
  "docs/decisions/README.md"
  "package.json"
  "package-lock.json"
  "mvnw"
  "redocly.yaml"
  "scripts/validate-openapi.sh"
  "scripts/validate-migrations.sh"
  "scripts/validate-actions.sh"
  "scripts/detect-ci-changes.sh"
  "scripts/test-ci-change-detection.sh"
  "scripts/test-private-dev-deployment.sh"
  "scripts/verify-ci-results.sh"
  "scripts/backend-artifact.sh"
  "scripts/validate-browser.sh"
  "scripts/validate-container-image.sh"
  "scripts/local-dependencies.sh"
  "scripts/validate-prerequisites.sh"
  "scripts/build-openapi-docs.sh"
  "scripts/analyze-catalogue-search.sh"
  "tools/openapi-validation/syntax.redocly.yaml"
  "tools/openapi-validation/schemas.redocly.yaml"
  "tools/openapi-validation/examples.redocly.yaml"
  "tools/openapi-validation/normalize-generated-html.mjs"
  "tools/igdb-poc/README.md"
  "skills-lock.json"
  "CLAUDE.md"
  ".worktreeinclude"
  ".claude/settings.json"
  ".claude/rules/hexagonal-boundaries.md"
  ".claude/rules/documentation-ownership.md"
  ".agents/skills/README.md"
  ".agents/skills/product-brief-review/SKILL.md"
  ".agents/skills/validate/SKILL.md"
  ".agents/skills/openapi-change/SKILL.md"
  ".agents/skills/issue-implement/SKILL.md"
  ".agents/skills/scalability-by-design/SKILL.md"
  ".agents/skills/videogame-platform-backend-development/SKILL.md"
  ".agents/skills/videogame-platform-frontend-development/SKILL.md"
  ".agents/skills/java-springboot/SKILL.md"
  ".agents/skills/architecture-patterns/SKILL.md"
  ".agents/skills/tdd/SKILL.md"
  ".agents/skills/vercel-react-best-practices/SKILL.md"
  ".agents/skills/vercel-composition-patterns/SKILL.md"
  ".agents/skills/react-testing/SKILL.md"
  ".agents/skills/frontend-accessibility-best-practices/SKILL.md"
  ".agents/skills/frontend-design/SKILL.md"
  ".agents/skills/redesign-existing-projects/SKILL.md"
  ".github/dependabot.yml"
  ".github/workflows/dependency-submission.yml"
  ".github/workflows/build-and-verify.yml"
  ".github/workflows/security.yml"
  "backend/src/main/resources/db/migration/V20260809_120000__create_catalogue_schema.sql"
  "backend/src/main/resources/db/migration/V20260813_120000__add_game_external_references.sql"
  "backend/src/main/resources/db/migration/V20260818_120000__constrain_release_date_year_range.sql"
  "backend/src/main/resources/db/migration/V20260831_120000__support_bounded_catalogue_search.sql"
  "backend/src/main/resources/db/dev-seed/V20260809_130000__seed_bounded_prototype_catalogue.sql"
  "backend/src/main/resources/db/dev-seed/V20260831_130000__seed_prototype_catalogue_aliases.sql"
)

for file in "${required_files[@]}"; do
  if [[ ! -f "$file" ]]; then
    printf 'Missing required file: %s\n' "$file" >&2
    exit 1
  fi
done

while IFS= read -r zone_identifier; do
  printf 'Windows Zone.Identifier metadata must not be committed: %s\n' \
    "$zone_identifier" >&2
  exit 1
done < <(find . -type f -name '*:Zone.Identifier' -print)

python3 - "$ROOT_DIR" <<'PY'
import json
import hashlib
import pathlib
import re
import sys
import xml.etree.ElementTree as ET
from urllib.parse import unquote

root = pathlib.Path(sys.argv[1])
link_pattern = re.compile(r"(?<!!)\[[^\]]+\]\(([^)]+)\)")
skill_resource_pattern = re.compile(
    r"(?:`|@)((?:assets|references|rules|scripts)/[A-Za-z0-9._/-]+)"
)
errors = []

skills_root = root / ".agents/skills"
skills_registry = (root / "docs/development/ai-assistance.md").read_text(encoding="utf-8")
vendored_skill_names = set(
    re.findall(
        r"^\| `([^`]+)` .* \| `vendored-unmodified` \|$",
        skills_registry,
        flags=re.MULTILINE,
    )
)
skills_lock_path = root / "skills-lock.json"
try:
    skills_lock = json.loads(skills_lock_path.read_text(encoding="utf-8"))
except (OSError, UnicodeError, json.JSONDecodeError) as error:
    errors.append(f"skills-lock.json: invalid JSON: {error}")
    skills_lock = {}

if not isinstance(skills_lock, dict):
    errors.append("skills-lock.json: root must be an object")
    skills_lock = {}
if skills_lock.get("version") != 1:
    errors.append("skills-lock.json: version must be 1")

tracked_skills = skills_lock.get("skills", {})
if not isinstance(tracked_skills, dict):
    errors.append("skills-lock.json: skills must be an object")
    tracked_skills = {}

cli_managed_skill_names = set(tracked_skills)
external_skill_names = vendored_skill_names | cli_managed_skill_names
for skill_name, tracking in tracked_skills.items():
    if not isinstance(tracking, dict):
        errors.append(f"skills-lock.json: {skill_name} tracking must be an object")
        continue
    for field in ("source", "sourceType", "skillPath", "computedHash"):
        if not isinstance(tracking.get(field), str) or not tracking[field]:
            errors.append(f"skills-lock.json: {skill_name} must define {field}")
    computed_hash = tracking.get("computedHash", "")
    if re.fullmatch(r"[0-9a-f]{64}", computed_hash) is None:
        errors.append(
            f"skills-lock.json: {skill_name} computedHash must be lowercase SHA-256"
        )
    skill_entrypoint = skills_root / skill_name / "SKILL.md"
    if not skill_entrypoint.is_file():
        errors.append(f"skills-lock.json: missing installed skill {skill_name}/SKILL.md")
        continue
    skill_root = skill_entrypoint.parent
    skill_hash = hashlib.sha256()
    skill_files = sorted(
        (path for path in skill_root.rglob("*") if path.is_file()),
        key=lambda path: path.relative_to(skill_root).as_posix().casefold(),
    )
    for skill_file in skill_files:
        relative_skill_file = skill_file.relative_to(skill_root).as_posix()
        skill_hash.update(relative_skill_file.encode("utf-8"))
        skill_hash.update(skill_file.read_bytes())
    if skill_hash.hexdigest() != computed_hash:
        errors.append(f"skills-lock.json: {skill_name} computedHash is stale")
    skill_text = skill_entrypoint.read_text(encoding="utf-8")
    name_match = re.search(r"^name:\s*([^\s]+)\s*$", skill_text, flags=re.MULTILINE)
    if name_match is None or name_match.group(1) != skill_name:
        errors.append(
            f".agents/skills/{skill_name}/SKILL.md: name must match lock key"
        )

json_documents = (
    "backend/postman/actuator.postman_collection.json",
    "backend/postman/catalogue-releases.postman_collection.json",
    "backend/postman/catalogue-search.postman_collection.json",
    "backend/postman/featured-releases.postman_collection.json",
    "backend/postman/game-details.postman_collection.json",
    "backend/postman/game-of-the-year.postman_collection.json",
    "backend/postman/game-reviews.postman_collection.json",
    "backend/postman/game-rankings.postman_collection.json",
    "backend/postman/platform-games.postman_collection.json",
    "backend/postman/upcoming-highlights.postman_collection.json",
    "backend/postman/personal-ratings.postman_collection.json",
    "backend/postman/platform-preferences.postman_collection.json",
    "backend/postman/session.postman_collection.json",
    "backend/postman/spanish-games.postman_collection.json",
    "backend/postman/web-analytics.postman_collection.json",
    "backend/postman/local.postman_environment.json",
    "docker/keycloak/import/videogame-platform-realm.json",
)

for relative in json_documents:
    document = root / relative
    try:
        json.loads(document.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError) as error:
        errors.append(f"{relative}: invalid JSON: {error}")

maven_namespace = {"m": "http://maven.apache.org/POM/4.0.0"}
semver_pattern = re.compile(
    r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)"
    r"(?:-[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?"
    r"(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?$"
)
try:
    reactor_pom = ET.parse(root / "pom.xml").getroot()
    backend_pom = ET.parse(root / "backend/pom.xml").getroot()
    reactor_version = reactor_pom.findtext("m:version", namespaces=maven_namespace)
    backend_parent_version = backend_pom.findtext(
        "m:parent/m:version", namespaces=maven_namespace
    )
    if reactor_version is None or semver_pattern.fullmatch(reactor_version) is None:
        errors.append("pom.xml: project version must be a valid Semantic Version")
    if backend_parent_version != reactor_version:
        errors.append(
            "backend/pom.xml: parent version must match the backend reactor version"
        )
    backend_readme = (root / "backend/README.md").read_text(encoding="utf-8")
    resolved_jar_command = 'java -jar "$(bash scripts/backend-artifact.sh jar)"'
    if resolved_jar_command not in backend_readme:
        errors.append(
            "backend/README.md: packaged backend command must resolve the Maven JAR"
        )
except (OSError, ET.ParseError) as error:
    errors.append(f"Maven version validation failed: {error}")

realm_path = root / "docker/keycloak/import/videogame-platform-realm.json"
local_realm_users_path = root / "docker/keycloak/import/videogame-platform-users-0.json"
try:
    realm = json.loads(realm_path.read_text(encoding="utf-8"))
    local_realm_users = json.loads(local_realm_users_path.read_text(encoding="utf-8"))
    clients = [
        client for client in realm.get("clients", [])
        if client.get("clientId") == "videogame-platform-bff"
    ]
    users = local_realm_users.get("users", [])
    if realm.get("realm") != "videogame-platform" or not realm.get("enabled"):
        errors.append("Keycloak realm must define the enabled videogame-platform realm")
    if len(clients) != 1:
        errors.append("Keycloak realm must define exactly one videogame-platform-bff client")
    else:
        client = clients[0]
        expected_client_values = {
            "publicClient": False,
            "standardFlowEnabled": True,
            "implicitFlowEnabled": False,
            "directAccessGrantsEnabled": False,
            "serviceAccountsEnabled": False,
            "secret": "${KEYCLOAK_BFF_CLIENT_SECRET}",
        }
        for key, expected in expected_client_values.items():
            if client.get(key) != expected:
                errors.append(f"Keycloak BFF client {key} must be {expected!r}")
        if client.get("attributes", {}).get("pkce.code.challenge.method") != "S256":
            errors.append("Keycloak BFF client must require PKCE S256")
        if client.get("rootUrl") != "${APPLICATION_PUBLIC_ORIGIN}":
            errors.append("Keycloak BFF client root URL must use APPLICATION_PUBLIC_ORIGIN")
    if "users" in realm:
        errors.append("Shared Keycloak realm must not embed environment-specific users")
    profiles = realm.get("components", {}).get("org.keycloak.userprofile.UserProfileProvider", [])
    if len(profiles) != 1:
        errors.append("Keycloak realm must define exactly one declarative user profile")
    else:
        profile_config = profiles[0].get("config", {}).get("kc.user.profile.config", [])
        if len(profile_config) != 1 or not isinstance(profile_config[0], str):
            errors.append("Keycloak realm user profile must define one JSON configuration")
        else:
            try:
                profile = json.loads(profile_config[0])
                expected_marker = {
                    "displayName": "Deployment smoke ownership marker",
                    "multivalued": False,
                    "name": "vgpDeploymentSmoke",
                    "permissions": {"edit": ["admin"], "view": ["admin"]},
                    "validations": {"length": {"max": 4, "min": 4}},
                }
                if profile.get("unmanagedAttributePolicy") not in (None, "DISABLED"):
                    errors.append("Keycloak realm user profile must keep unmanaged attributes disabled")
                markers = [
                    attribute
                    for attribute in profile.get("attributes", [])
                    if isinstance(attribute, dict) and attribute.get("name") == "vgpDeploymentSmoke"
                ]
                if markers != [expected_marker]:
                    errors.append(
                        "Keycloak realm must declare the admin-only deployment smoke marker"
                    )
            except (TypeError, json.JSONDecodeError):
                errors.append("Keycloak realm user profile must contain valid JSON")
    if local_realm_users.get("realm") != "videogame-platform":
        errors.append("Local Keycloak user import must target videogame-platform")
    if len(users) != 1 or users[0].get("username") != "${LOCAL_TEST_USER_USERNAME}":
        errors.append("Local Keycloak user import must define exactly one environment-backed test user")
    else:
        credentials = users[0].get("credentials", [])
        if len(credentials) != 1 or credentials[0].get("value") != "${LOCAL_TEST_USER_PASSWORD}":
            errors.append("Keycloak local test-user password must remain an environment placeholder")
except (OSError, UnicodeError, json.JSONDecodeError):
    pass

infrastructure_env_example = (root / ".env.example").read_text(encoding="utf-8")
for secret_variable in (
    "POSTGRES_ADMIN_PASSWORD",
    "APPLICATION_DB_PASSWORD",
    "APPLICATION_MIGRATION_DB_PASSWORD",
    "KEYCLOAK_DB_PASSWORD",
    "KEYCLOAK_ADMIN_PASSWORD",
    "KEYCLOAK_BFF_CLIENT_SECRET",
    "LOCAL_TEST_USER_PASSWORD",
):
    if f"{secret_variable}=GENERATE_ME" not in infrastructure_env_example.splitlines():
        errors.append(f".env.example: {secret_variable} must use the GENERATE_ME placeholder")

backend_env_example = (root / "backend/.env.example").read_text(encoding="utf-8")
for secret_variable in (
    "APPLICATION_DB_PASSWORD",
    "APPLICATION_MIGRATION_DB_PASSWORD",
    "KEYCLOAK_BFF_CLIENT_SECRET",
):
    if f"{secret_variable}=GENERATE_ME" not in backend_env_example.splitlines():
        errors.append(
            f"backend/.env.example: {secret_variable} must use the GENERATE_ME placeholder"
        )

def env_variable_names(content):
    return {
        line.split("=", 1)[0]
        for line in content.splitlines()
        if line and not line.startswith("#") and "=" in line
    }

expected_infrastructure_variables = {
    "COMPOSE_PROJECT_NAME",
    "POSTGRES_PORT",
    "POSTGRES_ADMIN_PASSWORD",
    "APPLICATION_DB_PASSWORD",
    "APPLICATION_MIGRATION_DB_PASSWORD",
    "KEYCLOAK_DB_PASSWORD",
    "KEYCLOAK_HTTP_PORT",
    "KEYCLOAK_MANAGEMENT_PORT",
    "KEYCLOAK_HOSTNAME",
    "KEYCLOAK_ADMIN_USERNAME",
    "KEYCLOAK_ADMIN_PASSWORD",
    "KEYCLOAK_BFF_CLIENT_SECRET",
    "LOCAL_TEST_USER_USERNAME",
    "LOCAL_TEST_USER_PASSWORD",
    "CATALOGUE_TRANSLATION_MODEL_DIR",
}
expected_backend_variables = {
    "APPLICATION_API_ADMISSION_ENABLED",
    "APPLICATION_API_MAX_REQUESTS",
    "APPLICATION_API_MAX_WRITES",
    "APPLICATION_GA4_MEASUREMENT_ID",
    "APPLICATION_SEARCH_INDEXING_ORIGIN",
    "SPRING_PROFILES_ACTIVE",
    "SERVER_PORT",
    "MANAGEMENT_SERVER_ADDRESS",
    "MANAGEMENT_SERVER_PORT",
    "LOGGING_LEVEL_COM_VIDEOGAMEPLATFORM",
    "APPLICATION_DB_URL",
    "APPLICATION_DB_USERNAME",
    "APPLICATION_DB_PASSWORD",
    "APPLICATION_DB_CONNECTION_TIMEOUT",
    "APPLICATION_DB_VALIDATION_TIMEOUT",
    "APPLICATION_DB_MAXIMUM_POOL_SIZE",
    "APPLICATION_CATALOGUE_READINESS_TIMEOUT",
    "APPLICATION_FLYWAY_ENABLED",
    "APPLICATION_MIGRATION_DB_URL",
    "APPLICATION_MIGRATION_DB_USERNAME",
    "APPLICATION_MIGRATION_DB_PASSWORD",
    "SPRING_FLYWAY_LOCATIONS",
    "KEYCLOAK_BFF_CLIENT_SECRET",
    "OIDC_ISSUER_URI",
    "APPLICATION_SESSION_TIMEOUT",
    "APPLICATION_SESSION_ABSOLUTE_TIMEOUT",
    "APPLICATION_SESSION_REMEMBERED_MAXIMUM",
    "APPLICATION_SESSION_COOKIE_NAME",
    "APPLICATION_SESSION_COOKIE_SECURE",
    "CATALOGUE_JDBC_READ_TIMEOUT",
    "CATALOGUE_RELEASES_FRESHNESS_THRESHOLD",
    "CATALOGUE_RELEASES_CACHE_CONTROL",
    "CATALOGUE_SEARCH_RELEASE_CONTEXT_LIMIT",
    "CATALOGUE_SEARCH_CACHE_CONTROL",
    "RATINGS_JDBC_OPERATION_TIMEOUT",
    "IGDB_CLIENT_ID",
    "IGDB_CLIENT_SECRET",
    "IGDB_TOKEN_URI",
    "IGDB_API_BASE_URI",
    "IGDB_REQUEST_TIMEOUT",
    "IGDB_REQUESTS_PER_SECOND",
    "IGDB_MAX_RETRIES",
    "IGDB_RETRY_BACKOFF",
    "CATALOGUE_SYNC_SCHEDULING_ENABLED",
    "CATALOGUE_SYNC_NEAR_TERM_CRON",
    "CATALOGUE_SYNC_PROVIDER_PAGE_SIZE",
    "CATALOGUE_SYNC_MAX_RELEASES_PER_GAME",
    "CATALOGUE_SYNC_RETAINED_RUNS",
    "CATALOGUE_SYNC_ABANDON_RUN_AFTER",
    "CATALOGUE_SYNC_FALLBACK_COVER_PATH",
    "CATALOGUE_SYNC_FALLBACK_COVER_SOURCE",
    "CATALOGUE_SYNC_UNKNOWN_REGION_CODE",
    "CATALOGUE_TRANSLATION_ENDPOINT",
    "CATALOGUE_TRANSLATION_TIMEOUT",
    "TELEMETRY_DEPLOYMENT_ENVIRONMENT",
    "TELEMETRY_SERVICE_VERSION",
    "TELEMETRY_OTLP_TRACES_ENABLED",
    "TELEMETRY_OTLP_TRACES_ENDPOINT",
    "TELEMETRY_OTLP_METRICS_ENABLED",
    "TELEMETRY_OTLP_METRICS_ENDPOINT",
    "TELEMETRY_OTLP_METRICS_STEP",
    "TELEMETRY_TRACING_SAMPLING_PROBABILITY",
}
for path, actual, expected in (
    (".env.example", env_variable_names(infrastructure_env_example), expected_infrastructure_variables),
    ("backend/.env.example", env_variable_names(backend_env_example), expected_backend_variables),
):
    if actual != expected:
        missing = sorted(expected - actual)
        unexpected = sorted(actual - expected)
        errors.append(f"{path}: environment scope mismatch; missing={missing}, unexpected={unexpected}")

expected_statuses = {
    "docs/product/product-brief.md": "Approved",
    "docs/architecture/domain/mvp-domain-model.md": "Approved",
    "docs/architecture/application/mvp-use-cases.md": "Approved",
    "docs/architecture/mvp-solution-architecture.md": "Approved",
    "docs/architecture/api/api-conventions.md": "Approved",
    "docs/architecture/deployment/mvp-platform-and-delivery.md": "Approved",
    "docs/architecture/technology/mvp-technology-baseline.md": "Approved",
    "docs/development/delivery-lifecycle.md": "Approved",
    "docs/decisions/0001-reference-igdb-cover-images.md": "Accepted",
    "docs/decisions/0002-use-a-modular-monolith-and-relational-data-boundary.md": "Accepted",
    "docs/decisions/0003-use-a-same-origin-bff-and-http-json-api.md": "Accepted",
    "docs/decisions/0004-synchronize-and-serve-local-catalogue-data.md": "Accepted",
    "docs/decisions/0005-host-private-dev-on-oci-always-free.md": "Superseded",
    "docs/decisions/0019-host-private-dev-on-an-owner-managed-linux-host.md": "Accepted",
    "docs/decisions/0006-use-postgresql-and-versioned-forward-migrations.md": "Accepted",
    "docs/decisions/0007-use-keycloak-as-the-initial-identity-provider.md": "Accepted",
    "docs/decisions/0008-use-github-actions-and-ghcr-for-initial-delivery.md": "Accepted",
    "docs/decisions/0009-use-opentelemetry-compatible-instrumentation.md": "Accepted",
    "docs/decisions/0010-use-java-25-spring-boot-4-and-spring-modulith.md": "Accepted",
    "docs/decisions/0011-use-postgresql-and-flyway-for-application-persistence.md": "Accepted",
    "docs/decisions/0012-use-react-typescript-and-vite-for-the-web-frontend.md": "Accepted",
    "docs/decisions/0013-use-model-backed-and-purpose-specific-architecture-diagrams.md": "Accepted",
    "docs/decisions/0014-generate-backend-http-contracts-from-openapi.md": "Accepted",
    "docs/decisions/0015-query-published-release-pages-with-postgresql.md": "Accepted",
    "docs/decisions/0016-search-the-bounded-catalogue-with-postgresql-text-search.md": "Accepted",
}

for relative, status in expected_statuses.items():
    document = root / relative
    marker = f"- **Status:** {status}"
    if marker not in document.read_text(encoding="utf-8").splitlines()[:20]:
        errors.append(f"{relative}: expected status marker: {marker}")

for markdown in root.rglob("*.md"):
    if markdown.relative_to(root).as_posix().startswith((
        "documentation/src/content/docs/", "documentation/.cache/",
        "documentation/.astro/", "documentation/test-results/",
    )):
        continue  # Derived portal copies are checked as rendered HTML by the portal gate.
    if any(part in {".git", "node_modules", "target"} for part in markdown.parts):
        continue
    text = markdown.read_text(encoding="utf-8")
    relative_markdown = markdown.relative_to(root)
    external_skill_root = None
    if (
        len(relative_markdown.parts) >= 4
        and relative_markdown.parts[:2] == (".agents", "skills")
        and relative_markdown.parts[2] in external_skill_names
    ):
        external_skill_root = skills_root / relative_markdown.parts[2]

    if external_skill_root is not None and markdown.name != "SKILL.md":
        continue

    for raw_link in link_pattern.findall(text):
        link = raw_link.strip().split(maxsplit=1)[0].strip("<>")
        if not link or link.startswith(("#", "http://", "https://", "mailto:")):
            continue
        relative = unquote(link.split("#", 1)[0])
        target = (markdown.parent / relative).resolve()
        if external_skill_root is not None:
            try:
                target.relative_to(external_skill_root.resolve())
            except ValueError:
                # Unmodified upstream entrypoints may link to optional sibling
                # packages that are not dependencies of this external skill.
                continue
        try:
            target.relative_to(root.resolve())
        except ValueError:
            errors.append(f"{relative_markdown}: link leaves repository: {link}")
            continue
        if not target.exists():
            errors.append(f"{relative_markdown}: missing target: {link}")

    if (
        external_skill_root is not None
        and relative_markdown.parts[2] in vendored_skill_names
    ):
        for relative in skill_resource_pattern.findall(text):
            target = external_skill_root / relative
            if not target.exists():
                errors.append(f"{relative_markdown}: missing skill resource: {relative}")

if errors:
    print("\n".join(errors), file=sys.stderr)
    sys.exit(1)
PY

while IFS= read -r file; do
  # A reviewable working tree can legitimately delete or rename a tracked file.
  # Required canonical files are checked above; mode validation applies to paths
  # that still exist in the candidate tree.
  if [[ ! -e "$file" && ! -L "$file" ]]; then
    continue
  fi
  if [[ -L "$file" ]]; then
    link_target="$(readlink -f -- "$file" || true)"
    if [[ -z "$link_target" || ! -e "$link_target" ]]; then
      printf 'Symbolic link does not resolve: %s\n' "$file" >&2
      exit 1
    fi
    case "$link_target" in
      "$ROOT_DIR"/*) ;;
      *)
        printf 'Symbolic link must stay inside the repository: %s\n' "$file" >&2
        exit 1
        ;;
    esac
    continue
  fi

  case "$file" in
    mvnw|scripts/*.sh|docker/postgres/init/*.sh|deploy/private-dev/bin/*|deploy/public-production/bin/*|docs/architecture/diagrams/scripts/*.sh|documentation/scripts/test-container.sh|documentation/deploy/documentation-serve)
      [[ -x "$file" ]] || {
        printf 'Shell script must be executable: %s\n' "$file" >&2
        exit 1
      }
      ;;
    *)
      [[ ! -x "$file" ]] || {
        printf 'Unexpected executable file: %s\n' "$file" >&2
        exit 1
      }
      ;;
  esac
done < <(git ls-files)

[[ -x "scripts/validate-docs.sh" ]] || {
  printf 'Shell script must be executable: scripts/validate-docs.sh\n' >&2
  exit 1
}

[[ -x "scripts/validate-prerequisites.sh" ]] || {
  printf 'Shell script must be executable: scripts/validate-prerequisites.sh\n' >&2
  exit 1
}

[[ -x "scripts/backend-artifact.sh" ]] || {
  printf 'Shell script must be executable: scripts/backend-artifact.sh\n' >&2
  exit 1
}

[[ -x "mvnw" ]] || {
  printf 'Maven Wrapper must be executable: mvnw\n' >&2
  exit 1
}

# The plain-language Grafana guide names every provisioned alert rule and no retired one.
python3 - <<'PY'
import json, re, sys
sources = ["deploy/public-production/observability/grafana/alerts.json",
           "deploy/private-dev/grafana/provisioning/alerting/private-dev.json",
           "deploy/private-dev/grafana/provisioning/alerting/product-activity.json"]
rules = {rule["uid"] for source in sources for group in json.load(open(source))["groups"] for rule in group["rules"]}
named = set(re.findall(r"\(`((?:prod|vgp)-[a-z0-9-]+)`\)", open("docs/development/grafana-guide.md").read()))
if rules != named:
    sys.exit(f"Grafana guide alert list is out of date. Missing: {sorted(rules - named)}; retired: {sorted(named - rules)}")
PY

git diff --check
printf 'Documentation validation passed.\n'
