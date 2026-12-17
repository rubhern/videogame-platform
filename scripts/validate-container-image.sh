#!/usr/bin/env bash

set -Eeuo pipefail

repository_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$repository_root/scripts/backend-artifact.sh"
evidence_directory="${IMAGE_EVIDENCE_DIRECTORY:-$repository_root/target/container-evidence}"
image_archive="$evidence_directory/application-image.oci.tar"
node_image="node:24.19.0-bookworm-slim@sha256:3638d9a6fe4030bd716be989438248074489337ba3275657f93595428be4fc03"
postgres_image="postgres:18.4-bookworm"
trivy_image="aquasec/trivy:0.74.0@sha256:62b1e65e8869bc4b4c6aa4fa2b21595256c7c2f6018a9d9ad61caf87187c1969"
run_id="${RANDOM}-$$"
network="videogame-platform-image-${run_id}"
postgres_container="videogame-platform-image-postgres-${run_id}"
trivy_cache="videogame-platform-trivy-${run_id}"
application_container=""
inspection_container=""
amd64_tag="videogame-platform:image-validation-${run_id}-amd64"
migration_secret_directory="$(mktemp -d)"
migration_secret_file="$migration_secret_directory/application-migration-db-password"

cleanup() {
  if [[ -n "$inspection_container" ]]; then
    docker rm --force "$inspection_container" >/dev/null 2>&1 || true
  fi
  if [[ -n "$application_container" ]]; then
    docker rm --force "$application_container" >/dev/null 2>&1 || true
  fi
  docker rm --force "$postgres_container" >/dev/null 2>&1 || true
  docker network rm "$network" >/dev/null 2>&1 || true
  docker volume rm "$trivy_cache" >/dev/null 2>&1 || true
  docker image rm "$amd64_tag" >/dev/null 2>&1 || true
  rm -rf -- "$migration_secret_directory"
  rm -f -- \
    "$evidence_directory/application-amd64.jar"
}

trap cleanup EXIT

fail() {
  printf '%s\n' "$1" >&2
  exit 1
}

require_command() {
  command -v "$1" >/dev/null 2>&1 || fail "Required command is unavailable: $1"
}

wait_for_postgres() {
  for _ in $(seq 1 90); do
    if docker exec --env PGPASSWORD="$application_password" "$postgres_container" \
        psql --host=127.0.0.1 --username=videogame_app \
        --dbname=videogame_platform --command="SELECT 1" >/dev/null 2>&1; then
      return
    fi
    sleep 1
  done
  docker logs "$postgres_container" >&2 || true
  fail "The disposable PostgreSQL image-validation database did not become ready."
}

verify_http_boundary() {
  local architecture="$1"
  docker run --rm --interactive \
    --network "$network" \
    --env EXPECTED_VERSION="$image_version" \
    --env EXPECTED_REVISION="$source_revision" \
    "$node_image" \
    node --input-type=module <<'NODE'
const baseUrl = "http://application:8080";
const managementBaseUrl = "http://application:8081";
const expectedVersion = process.env.EXPECTED_VERSION;
const expectedRevision = process.env.EXPECTED_REVISION;

async function request(path) {
  const response = await fetch(baseUrl + path, {
    headers: { Accept: "application/json, text/html;q=0.9" },
  });
  return { response, body: await response.text() };
}

async function managementRequest(path) {
  const response = await fetch(managementBaseUrl + path, {
    headers: { Accept: "application/json" },
  });
  return { response, body: await response.text() };
}

function assert(condition, message) {
  if (!condition) throw new Error(message);
}

const liveness = await managementRequest("/actuator/health/liveness");
assert(liveness.response.ok && JSON.parse(liveness.body).status === "UP", "liveness failed");

const readiness = await managementRequest("/actuator/health/readiness");
assert(readiness.response.ok && JSON.parse(readiness.body).status === "UP", "readiness failed");

const root = await request("/");
assert(root.response.ok && root.body.includes('<div id="root">'), "packaged frontend is missing");

// Microsoft verifies the Entra publisher domain (#548) by fetching this exact file from the
// product origin: it must be the packaged JSON, never the SPA entry point.
const publisherDomain = await request("/.well-known/microsoft-identity-association.json");
assert(publisherDomain.response.ok, "Microsoft publisher-domain file is missing");
assert(
  publisherDomain.response.headers.get("content-type")?.includes("application/json"),
  "Microsoft publisher-domain file is not JSON",
);
assert(
  JSON.parse(publisherDomain.body).associatedApplications?.[0]?.applicationId?.length === 36,
  "Microsoft publisher-domain file has no application",
);

// A game page carries its own link-preview metadata without JavaScript (ADR-0049), through the
// complete security filter chain, and stays a revalidated public document.
const browserRoute = await request(
  "/games/30000000-0000-4000-8000-000000000001/death-stranding-2-on-the-beach",
);
assert(
  browserRoute.response.ok && browserRoute.body.includes('<div id="root">'),
  "SPA browser route did not return the entry point",
);
assert(
  browserRoute.body.includes('<meta property="og:title" content="Death Stranding 2: On the Beach · Gameómetro" />'),
  "game page has no server-inserted preview metadata",
);
assert(
  browserRoute.response.headers.get("cache-control") === "no-cache, public",
  `game page cache policy changed: ${browserRoute.response.headers.get("cache-control")}`,
);
const missingGame = await request("/games/30000000-0000-4000-8000-0000000000ff/missing");
assert(
  missingGame.response.status === 404 && missingGame.body.includes('<div id="root">'),
  "an unknown game page is not a 404 SPA document",
);

// The image runs on the real clock, so a moving window eventually loses every exact seed day. An
// explicit past range keeps one: the deterministic seed's 27 February 2026 release has happened
// for every later evaluation date, so the packaged API is exercised with data.
const releases = await request("/api/v1/releases?from=2026-02-01&to=2026-03-31&page=1&pageSize=1");
assert(releases.response.ok, "release API failed");
assert(releases.response.headers.get("content-type")?.includes("application/json"), "release API is not JSON");
assert(JSON.parse(releases.body).items?.length === 1, "release API payload is invalid or empty");

const session = await request("/api/v1/session");
assert(session.response.ok && JSON.parse(session.body).authenticated === false, "anonymous BFF session failed");

const productMetrics = await request("/actuator/metrics");
assert(productMetrics.response.status === 404, "management metrics leaked onto the product port");

for (const path of ["/api/not-a-route", "/auth/not-a-route", "/actuator/not-a-route"]) {
  const result = await request(path);
  assert(result.response.status === 404, `${path} was not kept server-owned`);
  assert(!result.body.includes('<div id="root">'), `${path} was captured by the SPA`);
}

const info = await managementRequest("/actuator/info");
const build = JSON.parse(info.body).build;
assert(info.response.ok, "application info failed");
assert(build.version === expectedVersion, "application version does not match the image label");
assert(build.sourceRevision === expectedRevision, "source revision does not match the image label");
NODE
  printf 'HTTP/runtime boundary passed for linux/%s.\n' "$architecture"
}

seed_catalogue_for_runtime_evidence() {
  # The HTTP smoke needs only the base catalogue and its timeless TBA release.
  # Replaying the full seed history after all production migrations is unsafe:
  # historical seeds can reference tables removed by a later migration.
  docker exec --interactive \
    --env PGPASSWORD="$migration_password" \
    "$postgres_container" \
    psql \
      --host=127.0.0.1 \
      --username=videogame_app_migrator \
      --dbname=videogame_platform \
      --set=ON_ERROR_STOP=1 \
      <"$repository_root/backend/src/main/resources/db/dev-seed/V20260809_130000__seed_bounded_prototype_catalogue.sql" \
      >/dev/null
}

run_packaged_migrations() {
  local architecture="$1"
  local tag="$2"
  local migration_output
  local migration_version

  migration_output="$(docker run --rm \
    --platform "linux/$architecture" \
    --network "$network" \
    --read-only \
    --tmpfs /tmp:rw,noexec,nosuid,size=64m \
    --cap-drop ALL \
    --security-opt no-new-privileges \
    --entrypoint /opt/videogame-platform/bin/run-migrations \
    --env APPLICATION_MIGRATION_DB_URL=jdbc:postgresql://postgres:5432/videogame_platform \
    --env APPLICATION_MIGRATION_DB_USERNAME=videogame_app_migrator \
    --env APPLICATION_MIGRATION_DB_PASSWORD_FILE=/run/secrets/application_migration_db_password \
    --volume "$repository_root/deploy/private-dev/bin/run-migrations:/opt/videogame-platform/bin/run-migrations:ro" \
    --volume "$migration_secret_file:/run/secrets/application_migration_db_password:ro" \
    "$tag")"
  printf '%s\n' "$migration_output" >&2
  migration_version="$(sed -n 's/.*VGP_MIGRATION_VERSION=//p' <<<"$migration_output" | tail -n 1)"
  [[ "$migration_version" =~ ^[0-9]+(\.[0-9]+)*$ ]] ||
    fail "$tag migration actor did not report its current Flyway version."
  printf '%s' "$migration_version"
}

verify_runtime_image() {
  local architecture="$1"
  local tag="$2"
  local runtime_evidence="$evidence_directory/runtime-${architecture}.txt"
  local inspected_architecture
  local configured_user
  local actual_uid
  local source_label
  local revision_label
  local version_label
  local migration_version
  local application_jar="$evidence_directory/application-${architecture}.jar"

  inspected_architecture="$(docker image inspect --format '{{.Architecture}}' "$tag")"
  [[ "$inspected_architecture" == "$architecture" ]] || \
    fail "$tag reports architecture $inspected_architecture, expected $architecture."

  configured_user="$(docker image inspect --format '{{.Config.User}}' "$tag")"
  [[ "$configured_user" == "10001:10001" ]] || \
    fail "$tag configures unexpected runtime user: $configured_user"

  source_label="$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.source"}}' "$tag")"
  revision_label="$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$tag")"
  version_label="$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.version"}}' "$tag")"
  [[ "$source_label" == "$source_url" ]] || fail "$tag has an unexpected source label."
  [[ "$revision_label" == "$source_revision" ]] || fail "$tag has an unexpected revision label."
  [[ "$version_label" == "$image_version" ]] || fail "$tag has an unexpected version label."

  docker history --no-trunc "$tag" >"$evidence_directory/history-${architecture}.txt"
  if grep -Eiq '(password|secret|token|credential)=[^ ]+' "$evidence_directory/history-${architecture}.txt"; then
    fail "$tag history contains credential-like build data."
  fi

  inspection_container="videogame-platform-image-inspect-${run_id}-${architecture}"
  docker create --name "$inspection_container" --platform "linux/$architecture" "$tag" >/dev/null
  docker export "$inspection_container" | tar --list >"$evidence_directory/filesystem-${architecture}.txt"
  docker cp "$inspection_container:/application/application.jar" "$application_jar"
  python3 - "$application_jar" "$evidence_directory/jar-contents-${architecture}.txt" <<'PY'
import pathlib
import sys
import zipfile

archive = pathlib.Path(sys.argv[1])
report = pathlib.Path(sys.argv[2])
with zipfile.ZipFile(archive) as application:
    entries = sorted(application.namelist())
report.write_text("\n".join(entries) + "\n", encoding="utf-8")
for entry in entries:
    if entry.startswith("BOOT-INF/classes/db/dev-seed/"):
        raise SystemExit(f"production image contains development seed: {entry}")
    if entry.endswith(".java") or "/src/test/" in entry or "/src/main/" in entry:
        raise SystemExit(f"production image contains source or test material: {entry}")
PY
  rm -f -- "$application_jar"
  docker rm "$inspection_container" >/dev/null
  inspection_container=""

  if grep -Eq '(^|/)(\.git|\.env([^/]*|$)|node_modules)(/|$)|^application/(src|test|tests)(/|$)' \
      "$evidence_directory/filesystem-${architecture}.txt"; then
    fail "$tag contains source, credentials, dependency workspace, or test material."
  fi

  migration_version="$(run_packaged_migrations "$architecture" "$tag")"

  seed_catalogue_for_runtime_evidence

  application_container="videogame-platform-image-application-${run_id}-${architecture}"
  docker run --detach \
    --name "$application_container" \
    --platform "linux/$architecture" \
    --network "$network" \
    --network-alias application \
    --read-only \
    --tmpfs /tmp:rw,noexec,nosuid,size=64m \
    --cap-drop ALL \
    --security-opt no-new-privileges \
    --env APPLICATION_DB_URL=jdbc:postgresql://postgres:5432/videogame_platform \
    --env APPLICATION_DB_USERNAME=videogame_app \
    --env APPLICATION_DB_PASSWORD="$application_password" \
    --env APPLICATION_FLYWAY_ENABLED=false \
    --env MANAGEMENT_SERVER_ADDRESS=0.0.0.0 \
    "$tag" >/dev/null

  for _ in $(seq 1 180); do
    if docker run --rm --network "$network" "$node_image" \
        node -e 'fetch("http://application:8081/actuator/health/readiness").then(response => process.exit(response.ok ? 0 : 1)).catch(() => process.exit(1))' \
        >/dev/null 2>&1; then
      break
    fi
    if [[ "$(docker inspect --format '{{.State.Running}}' "$application_container" 2>/dev/null || true)" != "true" ]]; then
      docker logs "$application_container" >&2 || true
      fail "$tag exited before becoming ready."
    fi
    sleep 1
  done

  verify_http_boundary "$architecture"

  actual_uid="$(docker exec "$application_container" id -u)"
  [[ "$actual_uid" == "10001" ]] || fail "$tag process runs as unexpected UID $actual_uid."

  {
    printf 'platform=linux/%s\n' "$architecture"
    printf 'configured_user=%s\n' "$configured_user"
    printf 'runtime_uid=%s\n' "$actual_uid"
    printf 'version=%s\n' "$version_label"
    printf 'revision=%s\n' "$revision_label"
    printf 'source=%s\n' "$source_label"
    printf 'migration_version=%s\n' "$migration_version"
    printf 'liveness=UP\nreadiness=UP\nfrontend=served\napi=server-owned\nbff=server-owned\n'
    printf 'read_only_root=true\ncapabilities=dropped\nno_new_privileges=true\n'
  } >"$runtime_evidence"

  docker rm --force "$application_container" >/dev/null
  application_container=""
}

scan_image() {
  local architecture="$1"
  local tag="$2"
  local report="trivy-${architecture}.json"
  local reports="$migration_secret_directory/scanner-reports"
  mkdir -p "$reports"
  local -a db_mounts=()
  if [[ -n "${TRIVY_DB_CACHE_DIRECTORY:-}" ]]; then
    local db
    for db in db java-db; do
      mkdir -p "$TRIVY_DB_CACHE_DIRECTORY/$db"
      db_mounts+=(--volume "$(realpath "$TRIVY_DB_CACHE_DIRECTORY/$db"):/root/.cache/trivy/$db")
    done
  fi

  docker run --rm \
    --volume /var/run/docker.sock:/var/run/docker.sock \
    --volume "$trivy_cache:/root/.cache/trivy" \
    "${db_mounts[@]}" \
    "$trivy_image" image \
      --no-progress \
      --scanners vuln,secret \
      --list-all-pkgs \
      --format json \
      "$tag" >"$reports/$report"

  # Run both renderers against the same full scan. The table conversion still
  # applies the threshold and fails the image job on HIGH/CRITICAL findings.
  docker run --rm \
    --volume "$reports:/evidence:ro" \
    "$trivy_image" convert --format table --scanners vuln,secret \
      --severity HIGH,CRITICAL --exit-code 1 "/evidence/$report" \
    | tee "$evidence_directory/trivy-${architecture}.txt"

  docker run --rm \
    --volume "$reports:/evidence:ro" \
    "$trivy_image" convert --format cyclonedx "/evidence/$report" \
    >"$evidence_directory/sbom-${architecture}.cdx.json"
  cp "$reports/$report" "$evidence_directory/$report"
}

require_command docker
require_command git
require_command python3
require_command sha256sum
require_command tar

docker info >/dev/null 2>&1 || fail "Docker must be running to validate the application image."
docker buildx version >/dev/null 2>&1 || fail "Docker Buildx is required."

cd "$repository_root"
mkdir -p "$evidence_directory"
rm -f -- \
  "$image_archive" \
  "$evidence_directory/build-metadata.json" \
  "$evidence_directory/filesystem-amd64.txt" \
  "$evidence_directory/history-amd64.txt" \
  "$evidence_directory/oci-manifest.json" \
  "$evidence_directory/image-config-digest.txt" \
  "$evidence_directory/image-digest.txt" \
  "$evidence_directory/jar-contents-amd64.txt" \
  "$evidence_directory/manifest-platforms.txt" \
  "$evidence_directory/runtime-amd64.txt" \
  "$evidence_directory/sbom-amd64.cdx.json" \
  "$evidence_directory/trivy-amd64.json" \
  "$evidence_directory/trivy-amd64.txt" \
  "$evidence_directory/trivy-version.txt" \
  "$evidence_directory/SHA256SUMS"

image_version="${APPLICATION_VERSION:-$(backend_reactor_version)}"
source_url="${SOURCE_URL:-https://github.com/rubhern/videogame-platform}"
if [[ -n "${SOURCE_REVISION:-}" ]]; then
  source_revision="$SOURCE_REVISION"
elif [[ -z "$(git status --short)" ]]; then
  source_revision="$(git rev-parse HEAD)"
else
  source_revision="$(git rev-parse --short=12 HEAD)-dirty"
fi

build_cache_arguments=()
if [[ -n "${MAVEN_BUILD_SEED:-}" ]]; then
  build_cache_arguments+=(--build-context "maven-seed=$MAVEN_BUILD_SEED")
fi
if [[ "${GITHUB_ACTIONS:-false}" == "true" ]]; then
  build_cache_arguments+=(
    --cache-from type=gha,scope=application-container
    --cache-to type=gha,mode=max,scope=application-container
  )
fi

common_build_arguments=(
  --file Dockerfile
  --provenance=false
  --build-arg "APPLICATION_VERSION=$image_version"
  --build-arg "SOURCE_REVISION=$source_revision"
  --build-arg "SOURCE_URL=$source_url"
)

printf 'Building the immutable OCI image for linux/amd64.\n'
# Refresh runtime security packages once; validation imports these exact bytes.
docker buildx build \
  "${common_build_arguments[@]}" \
  "${build_cache_arguments[@]}" \
  --no-cache-filter runtime \
  --platform linux/amd64 \
  --output "type=oci,dest=$image_archive" \
  --metadata-file "$evidence_directory/build-metadata.json" \
  .

python3 scripts/inspect-application-oci.py "$image_archive" "$evidence_directory"
(
  cd "$evidence_directory"
  sha256sum application-image.oci.tar >SHA256SUMS
)

printf 'Importing the retained OCI archive for runtime and scanner evidence.\n'
# Import the archive rather than rebuilding: every tested/scanned layer is published.
skopeo_image="quay.io/skopeo/stable:v1.20.0@sha256:47853bb9fb24202af9110531ebd6e43c5f97701254ca290596640290d17942f4"
docker run --rm \
  --volume "$evidence_directory:/evidence:ro" \
  --volume /var/run/docker.sock:/var/run/docker.sock \
  "$skopeo_image" copy \
  oci-archive:/evidence/application-image.oci.tar \
  "docker-daemon:$amd64_tag"
# Docker image IDs differ between classic and containerd stores. Hash the actual
# imported config, which also binds the ordered uncompressed filesystem layers.
loaded_config_digest="sha256:$(docker run --rm \
  --volume /var/run/docker.sock:/var/run/docker.sock \
  "$skopeo_image" inspect --raw --config "docker-daemon:$amd64_tag" | sha256sum | cut -d ' ' -f 1)"
[[ "$loaded_config_digest" == "$(cat "$evidence_directory/image-config-digest.txt")" ]] || \
  fail 'Imported image configuration differs from the retained OCI archive.'

application_password="$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
migration_password="$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
keycloak_password="$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
postgres_admin_password="$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
printf '%s\n' "$migration_password" >"$migration_secret_file"
chmod 0644 "$migration_secret_file"

docker network create --internal "$network" >/dev/null
docker volume create "$trivy_cache" >/dev/null
docker run --detach \
  --name "$postgres_container" \
  --network "$network" \
  --network-alias postgres \
  --env POSTGRES_USER=postgres \
  --env POSTGRES_PASSWORD="$postgres_admin_password" \
  --env POSTGRES_DB=postgres \
  --env POSTGRES_INITDB_ARGS="--auth-host=scram-sha-256 --auth-local=trust" \
  --env APPLICATION_DB_PASSWORD="$application_password" \
  --env APPLICATION_MIGRATION_DB_PASSWORD="$migration_password" \
  --env KEYCLOAK_DB_PASSWORD="$keycloak_password" \
  --volume "$repository_root/docker/postgres/init:/docker-entrypoint-initdb.d:ro" \
  "$postgres_image" >/dev/null
wait_for_postgres

docker run --rm "$trivy_image" --version >"$evidence_directory/trivy-version.txt"

printf 'Verifying linux/amd64 runtime image.\n'
verify_runtime_image amd64 "$amd64_tag"
printf 'Scanning linux/amd64 runtime image and generating its CycloneDX SBOM.\n'
scan_image amd64 "$amd64_tag"

printf 'Container image validation passed. Evidence: %s\n' "$evidence_directory"
