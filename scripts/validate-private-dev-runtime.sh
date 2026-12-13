#!/usr/bin/env bash

set -Eeuo pipefail

repository_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
compose_file="$repository_root/deploy/private-dev/compose.yaml"
runtime_env=""
runtime_env_supplied=false
live=false
telemetry_smoke=false
temporary_directory=""
smoke_started=false
smoke_compose=()

cleanup() {
  if [[ "$smoke_started" == true ]]; then
    "${smoke_compose[@]}" down --volumes --remove-orphans >/dev/null 2>&1 || true
  fi
  if [[ -n "$temporary_directory" && -d "$temporary_directory" ]]; then
    rm -rf -- "$temporary_directory"
  fi
}
trap cleanup EXIT

usage() {
  cat <<'EOF'
Usage:
  validate-private-dev-runtime.sh
  validate-private-dev-runtime.sh --telemetry-smoke
  validate-private-dev-runtime.sh --env-file <protected-runtime.env> [--live]

Without arguments, validates the reviewed configuration with disposable placeholder
inputs and does not start containers. --telemetry-smoke starts a disposable
metrics stack and PostgreSQL read-model fixture, checks OTLP receipt, queries and
provisioning, then removes it.
--live inspects an already-started host stack using temporary HTTP probes; it never
recreates, restarts, or removes runtime services.
EOF
}

while (($# > 0)); do
  case "$1" in
    --env-file)
      runtime_env="${2:-}"
      runtime_env_supplied=true
      shift 2
      ;;
    --live)
      live=true
      shift
      ;;
    --telemetry-smoke)
      telemetry_smoke=true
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

if [[ "$live" == true && -z "$runtime_env" ]]; then
  printf '%s\n' '--live requires --env-file.' >&2
  exit 2
fi
if [[ "$live" == true && "$telemetry_smoke" == true ]]; then
  printf '%s\n' '--live and --telemetry-smoke are mutually exclusive.' >&2
  exit 2
fi

if [[ -z "$runtime_env" ]]; then
  temporary_directory="$(mktemp -d)"
  secrets_directory="$temporary_directory/secrets"
  mkdir -m 0750 "$secrets_directory"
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
    printf 'static-validation-%s\n' "$name" >"$secrets_directory/$name"
    chmod 0644 "$secrets_directory/$name"
  done
  runtime_env="$temporary_directory/runtime.env"
  cat >"$runtime_env" <<EOF
COMPOSE_PROJECT_NAME=videogame-platform-dev-validation-$$
PRIVATE_DEV_SECRETS_DIR=$secrets_directory
PRIVATE_DEV_SECRETS_GID=$(id -g)
PRIVATE_DEV_APPLICATION_ORIGIN=https://vgpdev.validation.invalid
PRIVATE_DEV_KEYCLOAK_ORIGIN=https://vgpdev.validation.invalid:8443
APPLICATION_LOOPBACK_PORT=8080
KEYCLOAK_LOOPBACK_PORT=8180
KEYCLOAK_ADMIN_USERNAME=validation-admin
APPLICATION_IMAGE=ghcr.io/rubhern/videogame-platform@sha256:1111111111111111111111111111111111111111111111111111111111111111
APPLICATION_VERSION=0.0.0-validation
SOURCE_REVISION=1111111111111111111111111111111111111111
SMOKE_CORRELATION_ID=deployment-smoke-validation
SMOKE_TRACE_ID=11111111111111111111111111111111
CATALOGUE_TRANSLATION_MODEL_DIR=$temporary_directory/model
EOF
else
  runtime_env="$(realpath -- "$runtime_env")"
  [[ -f "$runtime_env" ]] || {
    printf 'Runtime environment file does not exist: %s\n' "$runtime_env" >&2
    exit 1
  }
  if grep -Eq 'example-tailnet' "$runtime_env"; then
    printf 'Runtime environment still contains example private origins: %s\n' "$runtime_env" >&2
    exit 1
  fi
  temporary_directory="$(mktemp -d)"
fi

deletion_files=()
if grep -qx 'PRIVATE_DEV_ACCOUNT_DELETION_ENABLED=true' "$runtime_env"; then
  deletion_files+=(--file "$repository_root/deploy/private-dev/compose.account-deletion.yaml")
fi
rendered_config="$temporary_directory/compose.json"
docker compose \
  --env-file "$runtime_env" \
  --file "$compose_file" "${deletion_files[@]}" \
  --profile application \
  --profile deployment \
  config --format json >"$rendered_config"

python3 - "$rendered_config" "$repository_root" <<'PY'
import json
import pathlib
import stat
import sys
from urllib.parse import urlparse


def require(condition, invariant):
    if not condition:
        print(f"Private-dev topology invariant failed: {invariant}", file=sys.stderr)
        raise SystemExit(1)


def parse_private_https_origin(value, label, expected_port):
    require(isinstance(value, str), f"{label} must be a string origin")
    try:
        parsed = urlparse(value)
        port = parsed.port
    except ValueError as error:
        require(False, f"{label} has an invalid port: {error}")
    require(parsed.scheme == "https", f"{label} must use HTTPS: {value!r}")
    require(parsed.username is None and parsed.password is None, f"{label} must not include user info")
    require(parsed.hostname is not None and parsed.hostname.startswith("vgpdev."), (
        f"{label} must use the private vgpdev.* hostname: {value!r}"
    ))
    require(parsed.path == "" and parsed.params == "" and parsed.query == "" and parsed.fragment == "", (
        f"{label} must be an origin without a path, query or fragment: {value!r}"
    ))
    port_description = "the default HTTPS port 443 without an explicit port" if expected_port is None else f"port {expected_port}"
    require(port == expected_port, f"{label} must use {port_description}: {value!r}")
    return parsed

config = json.loads(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"))
services = config["services"]
syslog_port = int(services["alloy"]["ports"][0]["published"])
assert 1024 <= syslog_port <= 65535, "unprivileged syslog port"
expected_services = {
    "postgres",
    "keycloak",
    "telemetry",
    "prometheus",
    "grafana",
    "alloy",
    "loki",
    "application",
    "migration",
    "deployment-smoke",
    "catalogue-localizer",
    "mailpit",
}
assert set(services) == expected_services, f"unexpected services: {set(services)}"

expected_secret_access = {
    "postgres": {
        "postgres_admin_password",
        "application_db_password",
        "application_migration_db_password",
        "keycloak_db_password",
    },
    "keycloak": {"keycloak_db_password", "keycloak_admin_password", "keycloak_bff_client_secret"},
    "telemetry": set(),
    "prometheus": set(),
    "grafana": {"grafana_admin_password", "grafana_database_password", "grafana_telegram_bot_token", "grafana_telegram_chat_id"},
    "alloy": set(),
    "loki": set(),
    "application": {"application_db_password", "keycloak_bff_client_secret", "igdb_client_id", "igdb_client_secret"},
    "migration": {"application_migration_db_password"},
    "deployment-smoke": {"oidc_smoke_username", "oidc_smoke_password"},
    "catalogue-localizer": set(),
    "mailpit": set(),
}

private_deletion = services["application"]["environment"].get("ACCOUNT_DELETION_COMPLETION_POLICY") == "private-dev"
if private_deletion:
    expected_secret_access["application"].add("account_deletion_executor_capability")
    assert services["application"]["environment"]["ACCOUNT_DELETION_EXECUTOR_ENABLED"] == "true"
    assert "private-dev" in services["application"]["environment"]["SPRING_PROFILES_ACTIVE"].split(",")
for service_name, service in services.items():
    expected_restart = "no" if service_name in {"migration", "deployment-smoke"} else "unless-stopped"
    assert service.get("restart") == expected_restart, f"{service_name} restart policy"
    assert int(service.get("mem_limit", 0)) > 0, f"{service_name} memory limit"
    assert float(service.get("cpus", 0)) > 0, f"{service_name} CPU limit"
    assert int(service.get("pids_limit", 0)) > 0, f"{service_name} PID limit"
    if service_name == "application":
        options = service["logging"]["options"]
        assert service["logging"]["driver"] == "syslog"
        assert options == {
            "syslog-address": f"udp://127.0.0.1:{syslog_port}", "syslog-format": "rfc5424micro",
            "tag": "application", "mode": "non-blocking", "max-buffer-size": "1m",
            "cache-disabled": "false", "cache-max-size": "10m", "cache-max-file": "3",
        }, "application bounded socket-free forwarding"
    else:
        assert service["logging"] == {"driver": "local", "options": {"max-size": "10m", "max-file": "3"}}, f"{service_name} bounded logs"
    actual_secrets = {secret["source"] for secret in service.get("secrets") or []}
    assert actual_secrets == expected_secret_access[service_name], f"{service_name} secret grants"
    environment = service.get("environment") or {}
    forbidden = {
        "GF_SECURITY_ADMIN_PASSWORD",
        "POSTGRES_PASSWORD",
        "APPLICATION_DB_PASSWORD",
        "APPLICATION_MIGRATION_DB_PASSWORD",
        "KEYCLOAK_DB_PASSWORD",
        "KC_DB_PASSWORD",
        "KC_BOOTSTRAP_ADMIN_PASSWORD",
        "KEYCLOAK_BFF_CLIENT_SECRET",
        "IGDB_CLIENT_ID",
        "IGDB_CLIENT_SECRET",
        "OIDC_SMOKE_USERNAME",
        "OIDC_SMOKE_PASSWORD",
    }
    assert forbidden.isdisjoint(environment), f"{service_name} exposes secret values through Compose environment"

published = []
for service_name, service in services.items():
    for port in service.get("ports") or []:
        published.append((service_name, port.get("host_ip"), int(port["published"]), int(port["target"])))
expected_ports = [
    ("alloy", "127.0.0.1", syslog_port, 1514),
    ("application", "127.0.0.1", 8080, 8080),
    ("grafana", "127.0.0.1", 3000, 3000),
    ("keycloak", "127.0.0.1", 8180, 8080),
    ("mailpit", "127.0.0.1", 8025, 8025),
]
if private_deletion:
    expected_ports.append(("application", "127.0.0.1", 8081, 8081))
assert sorted(published) == sorted(expected_ports), f"unexpected published ports: {published}"
assert all(host_ip == "127.0.0.1" for _, host_ip, _, _ in published), (
    f"IPv4/IPv6 exposure boundary requires explicit IPv4 loopback binds: {published}"
)

assert config["networks"]["data"]["internal"] is True
assert config["networks"]["telemetry"]["internal"] is True
assert config["networks"]["logs"]["internal"] is True
assert services["loki"]["networks"] == {"logs": None}
assert set(services["alloy"]["networks"]) == {"logs", "log-ingress"}
assert "logs" in services["grafana"]["networks"]
assert services["alloy"]["ports"][0]["protocol"] == "udp"
assert "ports" not in services["loki"]
assert services["mailpit"]["networks"] == {"mail": None}
assert {name for name, service in services.items() if "mail" in (service.get("networks") or {})} == {"keycloak", "mailpit", "application"}
mailpit = services["mailpit"]
assert not mailpit.get("volumes"), "Mailpit must keep captured messages only on tmpfs"
assert any(mount.startswith("/tmp:") for mount in mailpit["tmpfs"]), "Mailpit temporary message store"
for option in ("--max=100", "--max-age=24h", "--disable-version-check", "--block-remote-css-and-fonts"):
    assert option in mailpit["command"], f"Mailpit retention/isolation option {option}"
assert not any(option.startswith(("--smtp-relay", "--smtp-forward", "--webhook", "--database", "--pop3")) for option in mailpit["command"])
for name, service in services.items():
    for mount in service.get("volumes") or []:
        assert "docker.sock" not in mount.get("source", ""), f"{name} Docker daemon access"
        assert mount.get("target") not in {"/var/lib/docker", "/var/log", "/"}, f"{name} broad host discovery"
assert "ports" not in services["postgres"]
assert "ports" not in services["telemetry"]
assert "ports" not in services["prometheus"]
assert services["prometheus"]["networks"] == {"telemetry": None}
assert services["telemetry"]["networks"] == {"telemetry": None}
assert "--storage.tsdb.retention.time=7d" in services["prometheus"]["command"]
assert "--storage.tsdb.retention.size=512MiB" in services["prometheus"]["command"]
assert services["grafana"]["environment"]["GF_AUTH_ANONYMOUS_ENABLED"] == "false"
assert services["grafana"]["environment"]["GF_UNIFIED_ALERTING_ENABLED"] == "true"
assert services["grafana"]["environment"]["GF_SMTP_ENABLED"] == "false"
grafana_env = services["grafana"]["environment"]
assert grafana_env["GF_LOG_LEVEL"] == "info"
assert grafana_env["GF_LOG_FILTERS"] == "ngalert.notifier.telegram:info"
# #550: private-dev never delivers alerts or notices, whatever its runtime env says.
for flag in ("GRAFANA_TELEGRAM_ENABLED", "GRAFANA_PRODUCT_NOTIFICATIONS_ENABLED"):
    assert grafana_env.get(flag) == "false", flag
assert services["grafana"]["environment"]["GF_SECURITY_ADMIN_PASSWORD__FILE"] == "/run/secrets/grafana_admin_password"
assert set(services["application"]["depends_on"]) == {"postgres", "keycloak"}
assert services["application"]["environment"]["CATALOGUE_TRANSLATION_ENDPOINT"] == "http://catalogue-localizer:8092/translate"
helper = services["catalogue-localizer"]
assert not helper.get("profiles"), "private-dev acquisition runtime must start by default"
assert helper["networks"] == {"data": None} and "ports" not in helper
assert helper["read_only"] and helper["cap_drop"] == ["ALL"]
assert "no-new-privileges:true" in helper["security_opt"]
assert pathlib.Path(helper["build"]["context"]) == pathlib.Path(sys.argv[2]) / "tools/catalogue-localization"
assert "/ready" in helper["healthcheck"]["test"][-1]
model_mount, = helper["volumes"]
assert model_mount["type"] == "bind" and model_mount["target"] == "/model" and model_mount["read_only"]
# Compose versions may omit false fields from normalized JSON.
assert model_mount.get("bind", {}).get("create_host_path", False) is False
model = pathlib.Path(model_mount["source"])
assert model.is_absolute() and not model.is_relative_to(pathlib.Path(sys.argv[2])), "models must stay outside the Git checkout"
assert services["application"]["environment"]["TELEMETRY_OTLP_METRICS_ENDPOINT"] == "http://telemetry:4318/v1/metrics"
application_oidc = services["application"]["environment"]
smoke_environment = services["deployment-smoke"]["environment"]
configured_application_origin = smoke_environment["PRIVATE_DEV_APPLICATION_ORIGIN"]
configured_keycloak_origin = smoke_environment["PRIVATE_DEV_KEYCLOAK_ORIGIN"]
application_origin = parse_private_https_origin(
    configured_application_origin, "PRIVATE_DEV_APPLICATION_ORIGIN", None
)
keycloak_origin = parse_private_https_origin(
    configured_keycloak_origin, "PRIVATE_DEV_KEYCLOAK_ORIGIN", 8443
)
require(
    keycloak_origin.hostname == application_origin.hostname,
    "Keycloak and application origins must use the same private hostname",
)
require(
    services["keycloak"]["environment"]["KC_HOSTNAME"] == configured_keycloak_origin,
    "KC_HOSTNAME must equal the resolved PRIVATE_DEV_KEYCLOAK_ORIGIN",
)
require(application_oidc["APPLICATION_FLYWAY_ENABLED"] == "false", "application Flyway must be disabled")
require(
    application_oidc["APPLICATION_SESSION_COOKIE_NAME"] == "__Host-vgp_session",
    "application session cookie must use the __Host- prefix",
)
require(
    application_oidc["APPLICATION_SESSION_COOKIE_SECURE"] == "true",
    "application session cookie must be Secure",
)
require(
    application_oidc["APPLICATION_PUBLIC_ORIGIN"] == configured_application_origin,
    "APPLICATION_PUBLIC_ORIGIN must equal the resolved PRIVATE_DEV_APPLICATION_ORIGIN",
)
require(
    application_oidc["APPLICATION_OIDC_REDIRECT_URI"]
    == f"{configured_application_origin}/login/oauth2/code/keycloak",
    "APPLICATION_OIDC_REDIRECT_URI must be the configured application origin plus the Keycloak callback path",
)
require(application_oidc["PLATFORM_HTTPSECURITY_HSTS_ENABLED"] == "true", "HSTS must be enabled for private HTTPS")
require(
    application_oidc.get("SERVER_FORWARD_HEADERS_STRATEGY") == "NATIVE",
    "application must resolve the external HTTPS scheme through Tomcat's peer-restricted RemoteIpValve (SERVER_FORWARD_HEADERS_STRATEGY=NATIVE)",
)
require(
    application_oidc["TELEMETRY_DEPLOYMENT_ENVIRONMENT"] == "dev",
    "telemetry deployment environment must be dev",
)
require(application_oidc["TELEMETRY_SERVICE_VERSION"], "telemetry service version must be present")
expected_issuer = f"{configured_keycloak_origin}/realms/videogame-platform"
require(
    application_oidc["OIDC_ISSUER_URI"] == expected_issuer,
    "application issuer must match Keycloak's external HTTPS origin",
)
require(
    application_oidc["OIDC_AUTHORIZATION_URI"] == f"{expected_issuer}/protocol/openid-connect/auth",
    "OIDC authorization URI must use Keycloak's external HTTPS origin",
)
require(
    application_oidc["OIDC_TOKEN_URI"] == "http://keycloak:8080/realms/videogame-platform/protocol/openid-connect/token",
    "OIDC token URI must use Keycloak's internal service endpoint",
)
require(
    application_oidc["OIDC_JWK_SET_URI"] == "http://keycloak:8080/realms/videogame-platform/protocol/openid-connect/certs",
    "OIDC JWK set URI must use Keycloak's internal service endpoint",
)
require(
    application_oidc["OIDC_USER_INFO_URI"] == "http://keycloak:8080/realms/videogame-platform/protocol/openid-connect/userinfo",
    "OIDC user-info URI must use Keycloak's internal service endpoint",
)
# Production parity: only infrastructure, the daily synchronization, backups and lifecycle differ.
repository_root = pathlib.Path(sys.argv[2])
production_keycloak_policy = dict(
    line.split("=", 1)
    for line in (repository_root / "deploy/public-production/keycloak/abuse.env").read_text(encoding="utf-8").splitlines()
    if line and not line.startswith("#")
)
keycloak_environment = services["keycloak"]["environment"]
for name, value in production_keycloak_policy.items():
    require(keycloak_environment.get(name) == value, f"Keycloak {name} must equal the production runtime policy")
require(keycloak_environment.get("KC_HTTP_ACCESS_LOG_ENABLED") == "false", "Keycloak access logging must stay off as in production")
require(application_oidc.get("SPRING_PROFILES_ACTIVE", "").startswith("oidc,structured"),
        "application must run production's oidc,structured profiles")
require(application_oidc.get("WISHLIST_EMAIL_ENABLED") == "true"
        and application_oidc.get("FEEDBACK_SMTP_HOST") == "mailpit"
        and application_oidc.get("FEEDBACK_SMTP_PORT") == "1025"
        and application_oidc.get("FEEDBACK_SMTP_AUTH") == "false",
        "private-dev wishlist email must be enabled and use the local Mailpit SMTP sink")
synchronization = {name: value for name, value in application_oidc.items() if name.startswith("CATALOGUE_SYNC_")}
require(synchronization == {"CATALOGUE_SYNC_SCHEDULING_ENABLED": "true", "CATALOGUE_SYNC_NEAR_TERM_CRON": "-"},
        f"private-dev must run only the weekly synchronization on production's defaults: {synchronization}")
assert services["migration"]["environment"] == {
    "APPLICATION_MIGRATION_DB_PASSWORD_FILE": "/run/secrets/application_migration_db_password",
    "APPLICATION_MIGRATION_DB_URL": "jdbc:postgresql://postgres:5432/videogame_platform",
    "APPLICATION_MIGRATION_DB_USERNAME": "videogame_app_migrator",
}
assert services["migration"]["networks"] == {"data": None}
assert services["deployment-smoke"]["environment"]["EXPECTED_APPLICATION_VERSION"]
assert services["deployment-smoke"]["environment"]["EXPECTED_SOURCE_REVISION"]
assert int(services["deployment-smoke"]["shm_size"]) == 256 * 1024 * 1024
smoke = services["deployment-smoke"]
require(smoke.get("network_mode") == "host" and not smoke.get("networks") and not smoke.get("ports"),
        "deployment smoke must reach the real HTTPS origin from the host network namespace only")
require(smoke.get("extra_hosts") in (["application=192.0.2.1"], ["application:192.0.2.1"], {"application": ["192.0.2.1"]}, {"application": "192.0.2.1"}),
        "deployment smoke may resolve only the candidate application, which deploy-private-dev supplies")
require(smoke.get("user") is None and not smoke.get("privileged") and not smoke.get("volumes"),
        "host-network deployment smoke must stay unprivileged and without host mounts")
require([name for name, service in services.items() if service.get("network_mode") == "host"] == ["deployment-smoke"],
        "only the deployment smoke may use the host network namespace")

keycloak_imports = {
    (volume.get("source"), volume.get("target"))
    for volume in services["keycloak"].get("volumes") or []
    if volume.get("target", "").startswith("/opt/keycloak/data/import/")
}
assert len(keycloak_imports) == 1, f"private dev must mount exactly one realm import: {keycloak_imports}"
realm_source, realm_target = next(iter(keycloak_imports))
assert realm_source.endswith("/docker/keycloak/import/videogame-platform-realm.json")
assert realm_target == "/opt/keycloak/data/import/videogame-platform-realm.json"

for service_name in ("keycloak", "telemetry", "prometheus", "grafana", "alloy", "loki", "mailpit", "application", "migration", "deployment-smoke"):
    assert services[service_name].get("read_only") is True, f"{service_name} root filesystem"
    assert services[service_name].get("cap_drop") == ["ALL"], f"{service_name} capabilities"

for service_name in ("postgres", "telemetry", "prometheus", "grafana", "alloy", "loki", "mailpit"):
    assert "@sha256:" in services[service_name]["image"], f"{service_name} image is not digest-pinned"
for service_name in ("application", "migration"):
    assert "@sha256:" in services[service_name]["image"], f"{service_name} image is not digest-pinned"
assert services["application"]["image"] == services["migration"]["image"]
assert services["keycloak"].get("build"), "Keycloak optimized image build is missing"
assert services["deployment-smoke"].get("build"), "deployment smoke image build is missing"

secret_directories = set()
for secret_name, definition in config["secrets"].items():
    source = pathlib.Path(definition["file"])
    assert source.is_file(), f"missing secret source for {secret_name}: {source}"
    mode = stat.S_IMODE(source.stat().st_mode)
    assert mode & 0o022 == 0, f"secret is writable by group/other: {source} ({mode:o})"
    secret_directories.add(source.parent)
for directory in secret_directories:
    mode = stat.S_IMODE(directory.stat().st_mode)
    assert mode & 0o007 == 0, f"secret directory is accessible to other users: {directory} ({mode:o})"

print("Private-dev Compose topology, isolation, secret grants, limits and restart policies passed.")
PY

python3 "$repository_root/scripts/private-dev-metrics-check.py" --static
python3 "$repository_root/deploy/private-dev/grafana/check-alerts.py" --static
python3 "$repository_root/scripts/private-dev-logs-check.py" --static

grep -q 'verbosity: basic' "$repository_root/deploy/private-dev/otel/collector.yaml"
grep -q 'send_batch_max_size: 1024' "$repository_root/deploy/private-dev/otel/collector.yaml"
grep -q 'service.version:' "$repository_root/backend/src/main/resources/application.yaml"
grep -q 'deployment.environment.name:' "$repository_root/backend/src/main/resources/application.yaml"
bash -n "$repository_root/deploy/private-dev/bin/prepare-secrets"
bash -n "$repository_root/deploy/private-dev/bin/deploy-private-dev"
bash -n "$repository_root/deploy/private-dev/bin/run-keycloak"
sh -n "$repository_root/deploy/private-dev/bin/run-application"
sh -n "$repository_root/deploy/private-dev/bin/run-migrations"
python3 -c 'import pathlib, sys; compile(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"), sys.argv[1], "exec")' \
  "$repository_root/deploy/private-dev/bin/provision-oidc-smoke-user"
python3 -c 'import pathlib, sys; compile(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"), sys.argv[1], "exec")' \
  "$repository_root/deploy/private-dev/bin/configure-keycloak-mail"
python3 -c 'import pathlib, sys; compile(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"), sys.argv[1], "exec")' \
  "$repository_root/deploy/private-dev/bin/configure-keycloak-identity"
python3 -c 'import pathlib, sys; compile(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"), sys.argv[1], "exec")' \
  "$repository_root/deploy/private-dev/bin/configure-keycloak-operator"
python3 -c 'import pathlib, sys; compile(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"), sys.argv[1], "exec")' \
  "$repository_root/deploy/private-dev/bin/historical-sync-pilot"
for personal_data_command in personal-data personal-data-ledger; do
  python3 -c 'import pathlib, sys; compile(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"), sys.argv[1], "exec")' \
    "$repository_root/deploy/private-dev/bin/$personal_data_command"
done
if [[ "$runtime_env_supplied" == false && "$telemetry_smoke" == false ]]; then
  node --check "$repository_root/deploy/private-dev/smoke/deployment-smoke.mjs"
  node --test \
    "$repository_root/deploy/private-dev/smoke/releases-outcome.test.mjs" \
    "$repository_root/deploy/private-dev/smoke/deployment-smoke-order.test.mjs" \
    "$repository_root/deploy/private-dev/smoke/deployment-smoke-contract.test.mjs"
  bash "$repository_root/scripts/test-private-dev-deployment.sh"
  python3 "$repository_root/scripts/test-private-dev-promotion.py"
  bash "$repository_root/scripts/test-local-observability.sh"
  bash "$repository_root/scripts/test-local-localization.sh"
  python3 -I "$repository_root/scripts/test-local-account-deletion.py"
  python3 -I "$repository_root/scripts/test-private-dev-account-deletion.py"
  python3 "$repository_root/scripts/test-private-dev-oidc-provisioning.py"
  python3 "$repository_root/scripts/test-private-dev-identity-commands.py"
  python3 "$repository_root/scripts/test-historical-sync-pilot.py"
fi
python3 -m json.tool "$repository_root/docker/keycloak/import/videogame-platform-realm.json" >/dev/null
python3 -m json.tool "$repository_root/docker/keycloak/import/videogame-platform-users-0.json" >/dev/null
[[ ! -e "$repository_root/deploy/private-dev/keycloak/videogame-platform-realm.json" ]]
bash -n "$repository_root/docker/postgres/init/001-create-databases.sh"
grep -Eq '^ARG KEYCLOAK_IMAGE=.*@sha256:[0-9a-f]{64}$' "$repository_root/deploy/private-dev/keycloak/Dockerfile"
grep -Eq '^FROM mcr\.microsoft\.com/playwright@sha256:[0-9a-f]{64}$' "$repository_root/deploy/private-dev/smoke/Dockerfile"
python3 - "$repository_root/deploy/private-dev/otel/synthetic" <<'PY'
import json
import pathlib
import sys

fixtures = pathlib.Path(sys.argv[1])
trace = json.loads((fixtures / "trace.json").read_text(encoding="utf-8"))
metric = json.loads((fixtures / "metric.json").read_text(encoding="utf-8"))
assert len(trace["resourceSpans"]) == 1
assert len(trace["resourceSpans"][0]["scopeSpans"][0]["spans"]) == 1
assert len(metric["resourceMetrics"]) == 1
assert len(metric["resourceMetrics"][0]["scopeMetrics"][0]["metrics"]) == 1
for signal in (trace["resourceSpans"][0], metric["resourceMetrics"][0]):
    attributes = {
        item["key"]: item["value"]["stringValue"]
        for item in signal["resource"]["attributes"]
    }
    assert attributes == {
        "service.name": "issue-43-synthetic",
        "service.version": "43.0.0-synthetic",
        "deployment.environment.name": "validation",
    }
PY

if [[ "$telemetry_smoke" == true ]]; then
  smoke_compose=(
    docker compose
    --env-file "$runtime_env"
    --file "$compose_file"
    --file "$repository_root/deploy/private-dev/compose.telemetry-smoke.yaml"
  )
  # Always isolate cleanup, even when the caller supplied a live runtime.env.
  smoke_compose+=(--project-name "vgp-telemetry-smoke-$$")
  smoke_started=true
  "${smoke_compose[@]}" config --format json >"$temporary_directory/smoke.json"
  "${smoke_compose[@]}" up --detach telemetry prometheus grafana
  "${smoke_compose[@]}" run --rm telemetry-smoke

  for _ in {1..20}; do
    telemetry_logs="$("${smoke_compose[@]}" logs --no-color telemetry)"
    if grep -q '"otelcol.signal": "traces"' <<<"$telemetry_logs" &&
        grep -q '"resource spans": 1, "spans": 1' <<<"$telemetry_logs" &&
        grep -q '"otelcol.signal": "metrics"' <<<"$telemetry_logs" &&
        grep -q '"resource metrics": 1, "metrics": 1, "data points": 1' <<<"$telemetry_logs"; then
      break
    fi
    sleep 0.25
  done
  if ! grep -q '"resource spans": 1, "spans": 1' <<<"$telemetry_logs" ||
      ! grep -q '"resource metrics": 1, "metrics": 1, "data points": 1' <<<"$telemetry_logs"; then
    printf 'Collector logs did not confirm both synthetic signal types:\n%s\n' "$telemetry_logs" >&2
    exit 1
  fi
  if grep -Eq '43\.0\.0-synthetic|bounded-otlp-receipt|issue43\.synthetic\.receipt' <<<"$telemetry_logs"; then
    printf 'Basic collector logs exposed synthetic signal contents.\n' >&2
    exit 1
  fi
  python3 "$repository_root/scripts/private-dev-metrics-check.py" \
    --env-file "$runtime_env" --config "$temporary_directory/smoke.json" --synthetic
  printf 'Initial bounded OTLP receipt and extended metrics smoke passed; initial signal contents were absent from Collector logs.\n'
fi

if [[ "$live" == false ]]; then
  if [[ "$telemetry_smoke" == true ]]; then
    printf 'Private-dev validation passed; the disposable metrics stack was removed and host settings were unchanged.\n'
  else
    printf 'Private-dev static validation passed; no containers or host settings were changed.\n'
  fi
  exit 0
fi

compose=(docker compose --env-file "$runtime_env" --file "$compose_file" "${deletion_files[@]}")
required_services=(postgres keycloak telemetry prometheus grafana alloy loki catalogue-localizer mailpit)
for service_name in "${required_services[@]}"; do
  container_id="$("${compose[@]}" ps --quiet "$service_name")"
  [[ -n "$container_id" ]] || {
    printf 'Required service is not created: %s\n' "$service_name" >&2
    exit 1
  }
  state="$(docker inspect --format '{{.State.Status}}' "$container_id")"
  [[ "$state" == running ]] || {
    printf '%s is not running: %s\n' "$service_name" "$state" >&2
    exit 1
  }
  if [[ "$service_name" == catalogue-localizer || "$service_name" == mailpit ]]; then
    [[ "$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{end}}' "$container_id")" == healthy ]] || {
      printf 'Required runtime service is not healthy: %s\n' "$service_name" >&2
      exit 1
    }
  fi
  restart_policy="$(docker inspect --format '{{.HostConfig.RestartPolicy.Name}}' "$container_id")"
  [[ "$restart_policy" == unless-stopped ]] || {
    printf '%s has unexpected restart policy: %s\n' "$service_name" "$restart_policy" >&2
    exit 1
  }
done

while IFS= read -r container_id; do
  [[ -n "$container_id" ]] || continue
  if docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$container_id" |
      grep -Eq '^(GF_SECURITY_ADMIN_PASSWORD|POSTGRES_PASSWORD|APPLICATION_DB_PASSWORD|APPLICATION_MIGRATION_DB_PASSWORD|KEYCLOAK_DB_PASSWORD|KC_DB_PASSWORD|KC_BOOTSTRAP_ADMIN_PASSWORD|KEYCLOAK_BFF_CLIENT_SECRET|IGDB_CLIENT_ID|IGDB_CLIENT_SECRET)='; then
    printf 'Container metadata contains a forbidden secret environment variable: %s\n' "$container_id" >&2
    exit 1
  fi
done < <("${compose[@]}" ps --quiet)

python3 "$repository_root/scripts/private-dev-metrics-check.py" \
  --env-file "$runtime_env" --config "$rendered_config"

printf '\nCurrent bounded service resource snapshot (capture after idle and representative load):\n'
docker stats --no-stream --format 'table {{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}\t{{.PIDs}}' $("${compose[@]}" ps --quiet)
printf '\nHost pressure snapshot:\n'
uptime
free -h
df -h /
printf '\nListening TCP sockets (review every non-loopback listener):\n'
printf 'IPv4:\n'
ss -4 -lnt
printf 'IPv6:\n'
ss -6 -lnt

assert_no_host_listener() {
  local port="$1"
  if ss -H -lnt "sport = :$port" | grep -q .; then
    printf 'Protected port has an unexpected IPv4 or IPv6 host listener: %s\n' "$port" >&2
    ss -H -lnt "sport = :$port" >&2
    exit 1
  fi
}

assert_ipv4_loopback_only() {
  local port="$1"
  local required="$2"
  local ipv4_listeners ipv6_listeners
  ipv4_listeners="$(ss -H -4 -lnt "sport = :$port")"
  ipv6_listeners="$(ss -H -6 -lnt "sport = :$port")"
  if [[ "$required" == true && -z "$ipv4_listeners" ]]; then
    printf 'Expected IPv4 loopback listener is absent on port %s.\n' "$port" >&2
    exit 1
  fi
  if [[ -n "$ipv4_listeners" ]] && awk -v port="$port" '$4 != "127.0.0.1:" port { exit 1 }' <<<"$ipv4_listeners"; then
    :
  elif [[ -n "$ipv4_listeners" ]]; then
    printf 'Port %s has a non-loopback IPv4 listener.\n' "$port" >&2
    exit 1
  fi
  if [[ -n "$ipv6_listeners" ]]; then
    printf 'Port %s has an unexpected IPv6 listener.\n' "$port" >&2
    exit 1
  fi
}

assert_ipv4_loopback_only "${KEYCLOAK_LOOPBACK_PORT:-8180}" true
assert_ipv4_loopback_only "${APPLICATION_LOOPBACK_PORT:-8080}" false
assert_ipv4_loopback_only 3000 true
assert_ipv4_loopback_only 8025 true
for unpublished_port in 1025 1110 5432 4317 4318 8081 8092 9000 9090 9464 3100 9095 12345; do
  assert_no_host_listener "$unpublished_port"
done
syslog_port="$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["services"]["alloy"]["ports"][0]["published"])' "$rendered_config")"
udp_listener="$(ss -H -4 -lnu "sport = :$syslog_port")"
[[ -n "$udp_listener" ]] && awk -v port="$syslog_port" '$4 != "127.0.0.1:" port { exit 1 }' <<<"$udp_listener" || {
  printf 'Syslog must listen only on IPv4 loopback UDP.\n' >&2
  exit 1
}
[[ -z "$(ss -H -6 -lnu "sport = :$syslog_port")" ]] || exit 1
printf '\nTailscale Serve state (must say available within the tailnet):\n'
tailscale serve status
printf '\nPrivate-dev live inspection passed. Router/Internet isolation and reboot persistence still require external manual evidence.\n'
