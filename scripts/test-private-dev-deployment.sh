#!/usr/bin/env bash

set -Eeuo pipefail

repository_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
deployment_command="$repository_root/deploy/private-dev/bin/deploy-private-dev"
runtime_validator="$repository_root/scripts/validate-private-dev-runtime.sh"
temporary_directory="$(mktemp -d)"
fake_bin="$temporary_directory/bin"
runtime_env="$temporary_directory/runtime.env"
secrets_directory="$temporary_directory/secrets"
command_log="$temporary_directory/docker-commands.log"
node_invocation_marker="$temporary_directory/node-was-invoked"
digest="sha256:1111111111111111111111111111111111111111111111111111111111111111"
source_revision="2222222222222222222222222222222222222222"
image="ghcr.io/rubhern/videogame-platform@$digest"
lock_file="/run/lock/videogame-platform-dev-deployment.lock"
application_origin="https://vgpdev.preflight-regression.ts.net"
keycloak_origin="https://vgpdev.preflight-regression.ts.net:8443"

# The fake Compose renderer must reflect the protected runtime input. This differs
# from the validator's disposable static fixture so the regression cannot pass by
# sharing a hard-coded hostname.
export FAKE_PRIVATE_DEV_APPLICATION_ORIGIN="$application_origin"
export FAKE_PRIVATE_DEV_KEYCLOAK_ORIGIN="$keycloak_origin"

cleanup() {
  rm -rf -- "$temporary_directory"
}
trap cleanup EXIT

mkdir -p "$fake_bin" "$secrets_directory"
chmod 0750 "$secrets_directory"
for name in \
  postgres-admin-password \
  application-db-password \
  application-migration-db-password \
  keycloak-db-password \
  keycloak-admin-password \
  keycloak-bff-client-secret \
  igdb-client-id \
  igdb-client-secret \
  oidc-smoke-username \
  oidc-smoke-password \
  grafana-admin-password \
  grafana-database-password \
  grafana-telegram-bot-token \
  grafana-telegram-chat-id; do
  printf 'test-%s\n' "$name" >"$secrets_directory/$name"
done
cat >"$runtime_env" <<EOF
PRIVATE_DEV_APPLICATION_ORIGIN=$application_origin
PRIVATE_DEV_KEYCLOAK_ORIGIN=$keycloak_origin
EOF

cat >"$fake_bin/hostname" <<'EOF'
#!/bin/bash
printf 'vgpdev\n'
EOF

cat >"$fake_bin/bash" <<'EOF'
#!/bin/bash
exec /usr/bin/bash "$@"
EOF

cat >"$fake_bin/node" <<'EOF'
#!/bin/bash
: >"$FAKE_NODE_INVOCATION_MARKER"
printf 'node: command not found\n' >&2
exit 127
EOF

# This regression tests host command dependencies, not the metrics data path.
# The real disposable telemetry smoke owns that integration evidence.
cat >"$fake_bin/python3" <<'EOF'
#!/bin/bash
if [[ "${1:-}" == */scripts/private-dev-metrics-check.py || "${1:-}" == */deploy/private-dev/grafana/check-alerts.py ]]; then
  exit 0
fi
exec /usr/bin/python3 "$@"
EOF

cat >"$fake_bin/docker" <<'EOF'
#!/bin/bash
set -Eeuo pipefail

printf '%s\n' "$*" >>"$FAKE_DOCKER_COMMAND_LOG"

if [[ "$1" == info ]]; then
  exit 0
fi

if [[ "$1 ${2:-} ${3:-} ${4:-}" == "buildx imagetools inspect --format" ]]; then
  printf '{"architecture":"%s","os":"linux"}\n' "${FAKE_IMAGE_ARCHITECTURE:-amd64}"
  exit 0
fi

if [[ "$1 ${2:-} ${3:-}" == "buildx imagetools inspect" ]]; then
  # A single-platform OCI manifest names no platform in the plain inspection.
  printf 'Name: ghcr.io/rubhern/videogame-platform:test\nMediaType: application/vnd.oci.image.manifest.v1+json\nDigest: %s\n' "$FAKE_DIGEST"
  exit 0
fi

if [[ "$1 ${2:-}" == "image inspect" ]]; then
  format="$4"
  case "$format" in
    *RepoDigests*) printf '%s\n' "$FAKE_IMAGE" ;;
    *revision*) printf '%s\n' "$SOURCE_REVISION" ;;
    *version*) printf '0.15.0-SNAPSHOT\n' ;;
    *source*) printf 'https://github.com/rubhern/videogame-platform\n' ;;
    *Id*) printf 'sha256:candidate-image-id\n' ;;
    *) printf 'unexpected image inspection format: %s\n' "$format" >&2; exit 90 ;;
  esac
  exit 0
fi

if [[ "$1" == pull ]]; then
  exit 0
fi

if [[ "$1" == inspect ]]; then
  format="$3"
  if [[ "${*: -1}" == catalogue-localizer-id ]]; then
    case "$format" in
      *State.Status*) [[ "${FAKE_DEPLOY_MODE:-}" != localizer-stopped ]] && printf 'running\n' || printf 'exited\n' ;;
      *State.Health*)
        case "${FAKE_DEPLOY_MODE:-}" in
          localizer-unhealthy) printf 'unhealthy\n' ;;
          localizer-no-healthcheck) printf '\n' ;;
          *) printf 'healthy\n' ;;
        esac ;;
      *) exit 91 ;;
    esac
    exit 0
  fi
  case "$format" in
    *State.Status*) printf 'running\n' ;;
    *State.Health*) printf 'healthy\n' ;;
    *Image*) printf 'sha256:candidate-image-id\n' ;;
    *NetworkSettings.Networks*)
      [[ "${FAKE_DEPLOY_MODE:-}" == smoke-address-missing ]] || printf 'videogame-platform-dev_edge 172.18.0.3\n'
      printf 'videogame-platform-dev_data 172.19.0.2\n' ;;
    *) printf 'unexpected container inspection format: %s\n' "$format" >&2; exit 91 ;;
  esac
  exit 0
fi

if [[ "$1" == compose ]]; then
  arguments=" $* "
  if [[ "$arguments" == *" config --format json "* ]]; then
    python3 - "$FAKE_REPOSITORY_ROOT" "$FAKE_SECRETS_DIRECTORY" "$FAKE_IMAGE" <<'PY'
import json
import os
import pathlib
import sys

repository = pathlib.Path(sys.argv[1])
secrets_directory = pathlib.Path(sys.argv[2])
image = sys.argv[3]
application_origin = os.environ.get("FAKE_PRIVATE_DEV_APPLICATION_ORIGIN", "https://vgpdev.validation.invalid")
application_public_origin = os.environ.get("FAKE_APPLICATION_PUBLIC_ORIGIN", application_origin)
keycloak_origin = os.environ.get("FAKE_PRIVATE_DEV_KEYCLOAK_ORIGIN", "https://vgpdev.validation.invalid:8443")
issuer_uri = os.environ.get(
    "FAKE_PRIVATE_DEV_OIDC_ISSUER_URI",
    f"{keycloak_origin}/realms/videogame-platform",
)
telegram_enabled = os.environ.get("FAKE_GRAFANA_TELEGRAM_ENABLED", "false")
secret_files = {
    name.replace("-", "_"): {"file": str(secrets_directory / name)}
    for name in (
        "postgres-admin-password",
        "application-db-password",
        "application-migration-db-password",
        "keycloak-db-password",
        "keycloak-admin-password",
        "keycloak-bff-client-secret",
        "igdb-client-id",
        "igdb-client-secret",
        "oidc-smoke-username",
        "oidc-smoke-password",
        "grafana-admin-password",
        "grafana-database-password",
        "grafana-telegram-bot-token",
        "grafana-telegram-chat-id",
    )
}

def service(restart, secrets=(), environment=None, **extra):
    return {
        "restart": restart,
        "mem_limit": 134217728,
        "cpus": 0.25,
        "pids_limit": 128,
        "logging": {"driver": "local", "options": {"max-size": "10m", "max-file": "3"}},
        "secrets": [{"source": name} for name in secrets],
        "environment": environment or {},
        **extra,
    }

services = {
    "postgres": service(
        "unless-stopped",
        (
            "postgres_admin_password",
            "application_db_password",
            "application_migration_db_password",
            "keycloak_db_password",
        ),
        image="postgres@sha256:" + "1" * 64,
    ),
    "keycloak": service(
        "unless-stopped",
        ("keycloak_db_password", "keycloak_admin_password", "keycloak_bff_client_secret"),
        build={"context": str(repository / "deploy/private-dev/keycloak")},
        environment={"KC_HOSTNAME": keycloak_origin, "KC_HTTP_ACCESS_LOG_ENABLED": "false",
                     **dict(line.split("=", 1) for line in (repository / "deploy/public-production/keycloak/abuse.env")
                            .read_text(encoding="utf-8").splitlines() if line and not line.startswith("#"))},
        networks={"edge": None, "data": None, "mail": None},
        ports=[{"host_ip": "127.0.0.1", "published": 8180, "target": 8080}],
        volumes=[{
            "source": str(repository / "docker/keycloak/import/videogame-platform-realm.json"),
            "target": "/opt/keycloak/data/import/videogame-platform-realm.json",
        }],
        read_only=True,
        cap_drop=["ALL"],
    ),
    "telemetry": service(
        "unless-stopped",
        image="otel/opentelemetry-collector@sha256:" + "2" * 64,
        networks={"telemetry": None},
        read_only=True,
        cap_drop=["ALL"],
    ),
    "prometheus": service("unless-stopped", image="prom/prometheus@sha256:" + "3" * 64,
        networks={"telemetry": None}, read_only=True, cap_drop=["ALL"],
        command=["--storage.tsdb.retention.time=7d", "--storage.tsdb.retention.size=512MiB"]),
    "grafana": service("unless-stopped", ("grafana_admin_password", "grafana_database_password", "grafana_telegram_bot_token", "grafana_telegram_chat_id"),
        {"GF_AUTH_ANONYMOUS_ENABLED": "false", "GF_UNIFIED_ALERTING_ENABLED": "true", "GF_SMTP_ENABLED": "false", "GF_LOG_LEVEL": "info", "GF_LOG_FILTERS": "ngalert.notifier.telegram:info", "GRAFANA_TELEGRAM_ENABLED": telegram_enabled, "GRAFANA_PRODUCT_NOTIFICATIONS_ENABLED": "false", "GF_SECURITY_ADMIN_PASSWORD__FILE": "/run/secrets/grafana_admin_password"},
        image="grafana/grafana@sha256:" + "4" * 64, read_only=True, cap_drop=["ALL"],
        networks={"logs": None},
        ports=[{"host_ip": "127.0.0.1", "published": 3000, "target": 3000}]),
    "alloy": service("unless-stopped", image="grafana/alloy@sha256:" + "5" * 64,
        networks={"logs": None, "log-ingress": None}, read_only=True, cap_drop=["ALL"],
        ports=[{"host_ip": "127.0.0.1", "published": 1514, "target": 1514, "protocol": "udp"}]),
    "loki": service("unless-stopped", image="grafana/loki@sha256:" + "6" * 64,
        networks={"logs": None}, read_only=True, cap_drop=["ALL"]),
    "mailpit": service("unless-stopped", image="axllent/mailpit@sha256:" + "7" * 64,
        networks={"mail": None}, read_only=True, cap_drop=["ALL"], tmpfs=["/tmp:rw,noexec,nosuid,size=32m"],
        command=["--max=100", "--max-age=24h", "--disable-version-check", "--block-remote-css-and-fonts"],
        ports=[{"host_ip": "127.0.0.1", "published": 8025, "target": 8025}]),
    "application": service(
        "unless-stopped",
        ("application_db_password", "keycloak_bff_client_secret", "igdb_client_id", "igdb_client_secret"),
        {
            "APPLICATION_FLYWAY_ENABLED": "false",
            "SPRING_PROFILES_ACTIVE": "oidc,structured",
            "CATALOGUE_SYNC_SCHEDULING_ENABLED": "true",
            "CATALOGUE_SYNC_NEAR_TERM_CRON": "-",
            "CATALOGUE_TRANSLATION_ENDPOINT": "http://catalogue-localizer:8092/translate",
            "APPLICATION_SESSION_COOKIE_NAME": "__Host-vgp_session",
            "APPLICATION_SESSION_COOKIE_SECURE": "true",
            "APPLICATION_PUBLIC_ORIGIN": application_public_origin,
            "APPLICATION_OIDC_REDIRECT_URI": f"{application_origin}/login/oauth2/code/keycloak",
            "PLATFORM_HTTPSECURITY_HSTS_ENABLED": "true",
            "SERVER_FORWARD_HEADERS_STRATEGY": "NATIVE",
            "OIDC_ISSUER_URI": issuer_uri,
            "OIDC_AUTHORIZATION_URI": f"{keycloak_origin}/realms/videogame-platform/protocol/openid-connect/auth",
            "OIDC_TOKEN_URI": "http://keycloak:8080/realms/videogame-platform/protocol/openid-connect/token",
            "OIDC_JWK_SET_URI": "http://keycloak:8080/realms/videogame-platform/protocol/openid-connect/certs",
            "OIDC_USER_INFO_URI": "http://keycloak:8080/realms/videogame-platform/protocol/openid-connect/userinfo",
            "WISHLIST_EMAIL_ENABLED": "true",
            "FEEDBACK_SMTP_HOST": "mailpit",
            "FEEDBACK_SMTP_PORT": "1025",
            "FEEDBACK_SMTP_AUTH": "false",
            "TELEMETRY_OTLP_METRICS_ENDPOINT": "http://telemetry:4318/v1/metrics",
            "TELEMETRY_DEPLOYMENT_ENVIRONMENT": "dev",
            "TELEMETRY_SERVICE_VERSION": "0.15.0-SNAPSHOT",
        },
        image=image,
        logging={"driver": "syslog", "options": {
            "syslog-address": "udp://127.0.0.1:1514", "syslog-format": "rfc5424micro",
            "tag": "application", "mode": "non-blocking", "max-buffer-size": "1m",
            "cache-disabled": "false", "cache-max-size": "10m", "cache-max-file": "3",
        }},
        profiles=["application"],
        depends_on={"postgres": {}, "keycloak": {}},
        networks={"edge": None, "data": None, "telemetry": None, "mail": None},
        ports=[{"host_ip": "127.0.0.1", "published": 8080, "target": 8080}],
        read_only=True,
        cap_drop=["ALL"],
    ),
    "catalogue-localizer": service(
        "unless-stopped",
        image="videogame-platform/catalogue-localizer:1.0.1",
        build={"context": str(repository / "tools/catalogue-localization")},
        networks={"data": None}, read_only=True, cap_drop=["ALL"],
        security_opt=["no-new-privileges:true"],
        healthcheck={"test": ["CMD", "python", "-c", "urlopen('http://127.0.0.1:8092/ready')"]},
        volumes=[{"type": "bind", "source": str(secrets_directory.parent / "model"),
                  "target": "/model", "read_only": True, "bind": {"create_host_path": False}}],
    ),
    "migration": service(
        "no",
        ("application_migration_db_password",),
        {
            "APPLICATION_MIGRATION_DB_PASSWORD_FILE": "/run/secrets/application_migration_db_password",
            "APPLICATION_MIGRATION_DB_URL": "jdbc:postgresql://postgres:5432/videogame_platform",
            "APPLICATION_MIGRATION_DB_USERNAME": "videogame_app_migrator",
        },
        profiles=["deployment"],
        image=image,
        networks={"data": None},
        read_only=True,
        cap_drop=["ALL"],
    ),
    "deployment-smoke": service(
        "no",
        ("oidc_smoke_username", "oidc_smoke_password"),
        {
            "EXPECTED_APPLICATION_VERSION": "0.15.0-SNAPSHOT",
            "EXPECTED_SOURCE_REVISION": "2" * 40,
            "PRIVATE_DEV_APPLICATION_ORIGIN": application_origin,
            "PRIVATE_DEV_KEYCLOAK_ORIGIN": keycloak_origin,
        },
        profiles=["deployment"],
        build={"context": str(repository / "deploy/private-dev/smoke")},
        shm_size=256 * 1024 * 1024,
        network_mode="host",
        extra_hosts=["application=192.0.2.1"],
        read_only=True,
        cap_drop=["ALL"],
    ),
}
json.dump(
    {
        "services": services,
        "networks": {"data": {"internal": True}, "telemetry": {"internal": True}, "logs": {"internal": True}},
        "secrets": secret_files,
    },
    sys.stdout,
)
PY
    exit 0
  fi
  if [[ "$arguments" == *" ps --quiet "* ]]; then
    service="${*: -1}"
    if [[ "$service" == catalogue-localizer && "${FAKE_DEPLOY_MODE:-}" == localizer-missing ]]; then
      exit 0
    fi
    printf '%s-id\n' "$service"
    exit 0
  fi
  if [[ "$arguments" == *" build catalogue-localizer keycloak "* ]]; then
    exit 0
  fi
  if [[ "$arguments" == *" up --detach --no-build --wait --wait-timeout 300 alloy catalogue-localizer grafana keycloak loki mailpit postgres prometheus telemetry "* ]]; then
    [[ "${FAKE_DEPLOY_MODE:-success}" != reconciliation-failure ]] || exit 45
    exit 0
  fi
  if [[ "$arguments" == *" build --pull deployment-smoke "* ]]; then
    exit 0
  fi
  if [[ "$arguments" == *" up --detach telemetry prometheus grafana "* ||
        "$arguments" == *" run --rm telemetry-smoke "* ||
        "$arguments" == *" down --volumes --remove-orphans "* ]]; then
    exit 0
  fi
  if [[ "$arguments" == *" logs --no-color telemetry "* ]]; then
    printf '%s\n' \
      '{"otelcol.signal": "traces", "resource spans": 1, "spans": 1}' \
      '{"otelcol.signal": "metrics", "resource metrics": 1, "metrics": 1, "data points": 1}'
    exit 0
  fi
  if [[ "$arguments" == *" run --rm --no-deps migration "* ]]; then
    [[ "${FAKE_DEPLOY_MODE:-success}" != migration-failure ]] || exit 42
    printf 'VGP_MIGRATION_VERSION=20260913.120000\n'
    exit 0
  fi
  if [[ "$arguments" == *" up --detach --force-recreate --no-deps --wait --wait-timeout 180 application "* ]]; then
    [[ "${FAKE_DEPLOY_MODE:-success}" != activation-failure ]] || exit 43
    exit 0
  fi
  if [[ "$arguments" == *" run --rm --no-deps deployment-smoke "* ]]; then
    [[ "${FAKE_DEPLOY_MODE:-success}" != smoke-failure ]] || exit 44
    [[ "${SMOKE_APPLICATION_ADDRESS:-}" == 172.18.0.3 ]] || exit 45
    printf 'Private-dev deployment smoke passed.\n'
    exit 0
  fi
  if [[ "$arguments" == *" logs --no-color --no-log-prefix "*" application "* ]]; then
    printf '{"message":"HTTP request completed","correlationId":"%s","traceId":"%s","spanId":"0123456789abcdef"}\n' \
      "$SMOKE_CORRELATION_ID" "$SMOKE_TRACE_ID"
    exit 0
  fi
  if [[ "$arguments" == *" logs --no-color --no-log-prefix "*" telemetry "* ]]; then
    if [[ -e "$FAKE_TELEMETRY_STATE" ]]; then
      printf '{"otelcol.signal": "traces", "resource spans": 1, "spans": 1}\n'
    else
      : >"$FAKE_TELEMETRY_STATE"
    fi
    exit 0
  fi
fi

printf 'Unexpected fake docker command: %s\n' "$*" >&2
exit 92
EOF

chmod +x "$fake_bin/python3" "$fake_bin/bash" "$fake_bin/docker" "$fake_bin/hostname" "$fake_bin/node"

run_deployment() {
  local mode="$1"
  local evidence_directory="$2"
  mkdir -p "$evidence_directory"
  PATH="$fake_bin:$PATH" \
  FAKE_DEPLOY_MODE="$mode" \
  FAKE_DIGEST="$digest" \
  FAKE_DOCKER_COMMAND_LOG="$command_log" \
  FAKE_IMAGE="$image" \
  FAKE_NODE_INVOCATION_MARKER="$node_invocation_marker" \
  FAKE_PRIVATE_DEV_APPLICATION_ORIGIN="$application_origin" \
  FAKE_PRIVATE_DEV_KEYCLOAK_ORIGIN="$keycloak_origin" \
  FAKE_REPOSITORY_ROOT="$repository_root" \
  FAKE_SECRETS_DIRECTORY="$secrets_directory" \
  FAKE_TELEMETRY_STATE="$evidence_directory/telemetry-state" \
    "$deployment_command" \
      --env-file "$runtime_env" \
      --image "$image" \
      --source-revision "$source_revision" \
      --initiator issue-36-test \
      --evidence-directory "$evidence_directory"
}

assert_lock_released() {
  exec 7>"$lock_file"
  flock --nonblock 7 || {
    printf 'Deployment lock remained held after command exit.\n' >&2
    exit 1
  }
  flock --unlock 7
  exec 7>&-
}

assert_evidence() {
  local evidence_directory="$1"
  local expected_outcome="$2"
  local expected_phase="$3"
  python3 - "$evidence_directory" "$expected_outcome" "$expected_phase" "$source_revision" "$image" <<'PY'
import json
import pathlib
import sys

directory = pathlib.Path(sys.argv[1])
records = list(directory.glob("*.json"))
assert len(records) == 1, records
record = json.loads(records[0].read_text(encoding="utf-8"))
assert record["outcome"] == sys.argv[2], record
assert record["phase"] == sys.argv[3], record
assert record["sourceRevision"] == sys.argv[4]
assert record["image"] == sys.argv[5]
assert record["initiator"] == "issue-36-test"
PY
}

mutable_evidence="$temporary_directory/mutable-evidence"
mkdir -p "$mutable_evidence"
if PATH="$fake_bin:$PATH" "$deployment_command" \
    --env-file "$runtime_env" \
    --image ghcr.io/rubhern/videogame-platform:latest \
    --source-revision "$source_revision" \
    --initiator issue-36-test \
    --evidence-directory "$mutable_evidence" >/dev/null 2>&1; then
  printf 'Mutable image reference was accepted.\n' >&2
  exit 1
fi

if PATH="$fake_bin:$PATH" \
    FAKE_PRIVATE_DEV_OIDC_ISSUER_URI=http://keycloak:8080/realms/videogame-platform \
    FAKE_REPOSITORY_ROOT="$repository_root" \
    FAKE_SECRETS_DIRECTORY="$secrets_directory" \
    FAKE_IMAGE="$image" \
    "$runtime_validator" --env-file "$runtime_env" >/dev/null 2>&1; then
  printf "Private-dev runtime validation accepted an issuer that differs from Keycloak's external hostname.\n" >&2
  exit 1
fi

if runtime_validation_error="$(PATH="$fake_bin:$PATH" \
    FAKE_APPLICATION_PUBLIC_ORIGIN=https://vgpdev.mismatched-origin.ts.net \
    FAKE_DOCKER_COMMAND_LOG="$command_log" \
    FAKE_NODE_INVOCATION_MARKER="$node_invocation_marker" \
    FAKE_REPOSITORY_ROOT="$repository_root" \
    FAKE_SECRETS_DIRECTORY="$secrets_directory" \
    FAKE_IMAGE="$image" \
    "$runtime_validator" --env-file "$runtime_env" 2>&1)"; then
  printf 'Private-dev runtime validation accepted an application origin that differs from the configured origin.\n' >&2
  exit 1
fi
if ! grep -Fq 'Private-dev topology invariant failed: APPLICATION_PUBLIC_ORIGIN must equal the resolved PRIVATE_DEV_APPLICATION_ORIGIN' <<<"$runtime_validation_error"; then
  printf 'Private-dev runtime validation did not identify the application-origin invariant failure:\n%s\n' "$runtime_validation_error" >&2
  exit 1
fi

# #550: private-dev never delivers alerts, even if its protected runtime env asks for it.
if PATH="$fake_bin:$PATH" \
    FAKE_GRAFANA_TELEGRAM_ENABLED=true \
    FAKE_REPOSITORY_ROOT="$repository_root" \
    FAKE_SECRETS_DIRECTORY="$secrets_directory" \
    FAKE_IMAGE="$image" \
    "$runtime_validator" --env-file "$runtime_env" >/dev/null 2>&1; then
  printf 'Private-dev runtime validation accepted Grafana alert delivery.\n' >&2
  exit 1
fi

: >"$command_log"
digest_evidence="$temporary_directory/digest-evidence"
mkdir -p "$digest_evidence"
if PATH="$fake_bin:$PATH" \
    FAKE_DEPLOY_MODE=success \
    FAKE_DIGEST=sha256:3333333333333333333333333333333333333333333333333333333333333333 \
    FAKE_DOCKER_COMMAND_LOG="$command_log" \
    FAKE_IMAGE="$image" \
    FAKE_NODE_INVOCATION_MARKER="$node_invocation_marker" \
    FAKE_PRIVATE_DEV_APPLICATION_ORIGIN="$application_origin" \
    FAKE_PRIVATE_DEV_KEYCLOAK_ORIGIN="$keycloak_origin" \
    FAKE_REPOSITORY_ROOT="$repository_root" \
    FAKE_SECRETS_DIRECTORY="$secrets_directory" \
    "$deployment_command" \
      --env-file "$runtime_env" \
      --image "$image" \
      --source-revision "$source_revision" \
      --initiator issue-36-test \
      --evidence-directory "$digest_evidence" >/dev/null 2>&1; then
  printf 'Source-revision digest mismatch was reported as success.\n' >&2
  exit 1
fi
assert_evidence "$digest_evidence" failure immutable-image-verification
assert_lock_released
if grep -q '^pull ' "$command_log"; then
  printf 'Mismatched source-revision digest was pulled.\n' >&2
  exit 1
fi

: >"$command_log"
platform_evidence="$temporary_directory/platform-evidence"
if FAKE_IMAGE_ARCHITECTURE=arm64 run_deployment success "$platform_evidence" >/dev/null 2>&1; then
  printf 'A non-linux/amd64 image was reported as success.\n' >&2
  exit 1
fi
assert_evidence "$platform_evidence" failure immutable-image-verification
assert_lock_released
if grep -q '^pull ' "$command_log"; then
  printf 'A non-linux/amd64 image was pulled.\n' >&2
  exit 1
fi

for mode in reconciliation-failure localizer-missing localizer-stopped localizer-unhealthy localizer-no-healthcheck; do
  : >"$command_log"
  localizer_evidence="$temporary_directory/$mode-evidence"
  if run_deployment "$mode" "$localizer_evidence" >"$temporary_directory/$mode.log" 2>&1; then
    printf 'Deployment accepted invalid acquisition runtime: %s\n' "$mode" >&2
    exit 1
  fi
  assert_evidence "$localizer_evidence" failure runtime-reconciliation
  assert_lock_released
  [[ "$mode" == reconciliation-failure ]] || grep -qi 'catalogue-localizer' "$temporary_directory/$mode.log"
  if grep -Eq 'buildx|^pull | run |application$' "$command_log"; then
    printf 'A failed runtime reconciliation continued to application deployment work: %s\n' "$mode" >&2
    exit 1
  fi
done

: >"$command_log"
migration_evidence="$temporary_directory/migration-evidence"
if run_deployment migration-failure "$migration_evidence" >"$temporary_directory/migration-run.log" 2>&1; then
  printf 'Migration failure was reported as success.\n' >&2
  exit 1
fi
if [[ "${PRIVATE_DEV_TEST_DEBUG:-false}" == true ]]; then
  cat "$temporary_directory/migration-run.log"
fi
assert_evidence "$migration_evidence" failure database-migration
assert_lock_released
if grep -q 'wait-timeout 180 application' "$command_log"; then
  printf 'Application activation ran after a migration failure.\n' >&2
  exit 1
fi

: >"$command_log"
activation_evidence="$temporary_directory/activation-evidence"
if run_deployment activation-failure "$activation_evidence" >/dev/null 2>&1; then
  printf 'Readiness/activation failure was reported as success.\n' >&2
  exit 1
fi
assert_evidence "$activation_evidence" failure application-activation
assert_lock_released
if grep -q 'run --rm --no-deps deployment-smoke' "$command_log"; then
  printf 'Smoke ran after candidate activation failed.\n' >&2
  exit 1
fi

: >"$command_log"
smoke_evidence="$temporary_directory/smoke-evidence"
if run_deployment smoke-failure "$smoke_evidence" >/dev/null 2>&1; then
  printf 'Smoke failure was reported as success.\n' >&2
  exit 1
fi
assert_evidence "$smoke_evidence" failure deployment-smoke
assert_lock_released

: >"$command_log"
address_evidence="$temporary_directory/smoke-address-evidence"
if run_deployment smoke-address-missing "$address_evidence" >/dev/null 2>&1; then
  printf 'A candidate without an edge address was reported as success.\n' >&2
  exit 1
fi
assert_evidence "$address_evidence" failure deployment-smoke
assert_lock_released
if grep -q 'run --rm --no-deps deployment-smoke' "$command_log"; then
  printf 'Smoke ran without the candidate edge address.\n' >&2
  exit 1
fi

: >"$command_log"
success_evidence="$temporary_directory/success-evidence"
run_deployment success "$success_evidence" >/dev/null
assert_evidence "$success_evidence" success complete
assert_lock_released
[[ ! -e "$node_invocation_marker" ]] || {
  printf 'Host deployment validation invoked Node.js.\n' >&2
  exit 1
}
python3 - "$success_evidence" <<'PY'
import json
import pathlib
import sys

record = json.loads(next(pathlib.Path(sys.argv[1]).glob("*.json")).read_text(encoding="utf-8"))
assert record["applicationVersion"] == "0.15.0-SNAPSHOT"
assert record["migrationVersion"] == "20260913.120000"
assert record["candidateContainerId"] == "application-id"
assert record["smokeChecks"] == [
    "liveness",
    "readiness",
    "version-metadata",
    "frontend-version-metadata",
    "releases-api",
    "browser-shell",
    "oidc-bff-session",
    "wishlist-email-available",
    "diagnostic-metrics",
    "trace-correlation",
    "collector-trace-receipt",
]
PY

python3 - "$command_log" "$image" <<'PY'
import pathlib
import sys

commands = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8").splitlines()
positions = {
    "reconcile": next(i for i, value in enumerate(commands) if "up --detach --no-build" in value),
    "verify": next(i for i, value in enumerate(commands) if "buildx imagetools inspect" in value),
    "migration": next(i for i, value in enumerate(commands) if "run --rm --no-deps migration" in value),
    "activation": next(i for i, value in enumerate(commands) if "wait-timeout 180 application" in value),
    "smoke": next(i for i, value in enumerate(commands) if "run --rm --no-deps deployment-smoke" in value),
}
assert positions["reconcile"] < positions["verify"] < positions["migration"] < positions["activation"] < positions["smoke"], positions
# Persistent services are reconciled once from the installed revision; Compose leaves
# unchanged ones running. Only the application is force-recreated.
mutations = [value for value in commands if value.startswith("compose ") and
             any(operation in value for operation in (" up ", " build ", " run "))]
assert len(mutations) == 6, mutations
reconcile = [value for value in mutations if " --no-build " in value]
assert len(reconcile) == 1 and " --force-recreate " not in reconcile[0], reconcile
assert not reconcile[0].endswith(("application", "migration", "deployment-smoke")), reconcile
assert [value for value in mutations if " --force-recreate " in value][0].endswith(" application"), mutations
assert all(" --no-deps " in value for value in mutations if (" up " in value or " run " in value) and value not in reconcile), mutations
assert [value for value in commands if value.startswith("pull ")] == ["pull " + sys.argv[2]]
PY

: >"$command_log"
exec 8>"$lock_file"
flock --nonblock 8
if PATH="$fake_bin:$PATH" \
    "$deployment_command" \
      --env-file "$runtime_env" \
      --image "$image" \
      --source-revision "$source_revision" \
      --initiator issue-36-test \
      --evidence-directory "$temporary_directory" >/dev/null 2>&1; then
  printf 'Concurrent deployment lock was not enforced.\n' >&2
  exit 1
fi
[[ ! -s "$command_log" ]] || {
  printf 'Contended deployment performed Docker work.\n' >&2
  exit 1
}
flock --unlock 8
exec 8>&-
assert_lock_released

: >"$command_log"
rm -f -- "$node_invocation_marker"
PATH="$fake_bin:$PATH" \
FAKE_DIGEST="$digest" \
FAKE_DOCKER_COMMAND_LOG="$command_log" \
FAKE_IMAGE="$image" \
FAKE_NODE_INVOCATION_MARKER="$node_invocation_marker" \
FAKE_REPOSITORY_ROOT="$repository_root" \
FAKE_SECRETS_DIRECTORY="$secrets_directory" \
FAKE_TELEMETRY_STATE="$temporary_directory/telemetry-state" \
  "$runtime_validator" --telemetry-smoke >/dev/null
[[ ! -e "$node_invocation_marker" ]] || {
  printf 'Host telemetry smoke invoked Node.js.\n' >&2
  exit 1
}

printf 'Private-dev deployment orchestration validation passed.\n'
