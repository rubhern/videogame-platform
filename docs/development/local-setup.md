# Local setup

The supported environment is Ubuntu 24.04 on WSL2, with the repository below
`/home`, Java 25, Node.js 24/npm 11, Git, and Docker Desktop's WSL integration. A
clone under `/mnt/c`, a second Docker daemon inside Ubuntu, or Docker that requires
`sudo` is outside the verified boundary.

## Prerequisites

Install a complete Java 25 JDK and Node.js 24 using their official distribution
instructions. Keep exact patch versions out of this guide; repository manifests and
the prerequisite script own compatibility.

```bash
bash scripts/validate-prerequisites.sh
```

The script checks WSL/filesystem placement, Java/Javac, Node/npm, Python, Git,
Docker, Compose, and the Maven Wrapper without starting services. Use its
diagnostics rather than maintaining a parallel checklist here.

## Automatic account deletion with synthetic local accounts

The ordinary local topology leaves the protected deletion executor disabled. To
exercise real self-service from **Mi perfil**, explicitly start the packaged
application and the owner-side executor together:

```bash
bash scripts/local-dependencies.sh application --account-deletion
```

Use synthetic accounts only: confirmation really removes the Keycloak identity,
ratings and platform preferences in this local Compose project. Host Python 3,
GnuPG and Docker are required. The launcher creates private, ignored state under
`.local-secrets/account-deletion/` and runs the existing #274 engine from the
workstation. The application receives only a dedicated management capability; it
receives neither administration credentials, Docker access nor archive/signing keys.
The local application uses the non-root workstation owner's UID to read that
mode-0600 capability. Management remains published only on loopback.

Keep the executor terminal open. After its first heartbeat, reload **Mi perfil**:
**Eliminar mi cuenta** becomes enabled. Without a healthy executor, the same button
stays visible and disabled with an explanation. Ctrl+C stops the executor; it leaves
local data and evidence intact. Restart the same command to recover pending work.
Do not delete its evidence to resolve a failure. Starting `application` without the
flag recreates the application with automation disabled. No flag changes private
dev or production. The two local ledger/archive paths prove protocol behaviour,
not physical independence; production activation still requires the qualifications
in the [privacy runbook](operations-runbook.md#personal-data-requests-and-account-revocation).

## Local topology

The default Compose topology provides loopback-only PostgreSQL, Keycloak and the
Mailpit mail sink that captures Keycloak's password-recovery email. The
`full` profile adds the packaged application; the frontend is embedded, not a
separate container. The optional observability overlay adds the same bounded metrics and logs
stack and provisioned Grafana datasources/dashboards used by private dev, with independent local volumes
and credentials. The optional localization overlay shares the private-dev translation
helper, adding loopback access for a host/IDE backend and container wiring for `full`.

| Service | Address | Notes |
|---|---|---|
| PostgreSQL | `127.0.0.1:5432` | Separate application and Keycloak databases/roles |
| Keycloak | `http://localhost:8180` | Development-mode OIDC provider |
| Keycloak management | `127.0.0.1:9000` | Local health and metrics |
| Mailpit web UI and API | `http://127.0.0.1:8025` | Captured recovery and feedback email; SMTP is reached over the Compose network |
| Application (`full` only) | `http://localhost:8080` | Frontend + BFF/API + modular monolith |
| Application management | `127.0.0.1:8081` | Local Actuator health, info, and metrics |
| Grafana (optional) | `http://127.0.0.1:3000` | Authenticated dashboards; no SSH tunnel needed locally |
| Collector OTLP HTTP (optional) | `127.0.0.1:4318` | Host/IDE backend export only; Prometheus and the scrape handoff remain internal |
| Catalogue localizer (optional) | `127.0.0.1:8092` | Acquisition/backfill only; one loaded, locally installed model |

Exact images, health checks, ports, resources, and wiring are authoritative in
[`compose.yaml`](../../compose.yaml), the shared
[mail sink definition](../../deploy/private-dev/compose.mail.yaml) and the optional
[observability overlay](../../compose.observability.yaml) and
[localization overlay](../../compose.localization.yaml). `.env.example` and `backend/.env.example` own
configuration names and safe placeholders.

### Configuration sources

Root `.env` holds only Compose/infrastructure wiring and the generated shared secrets
(database and Keycloak passwords, the BFF client secret, ports, hostnames, the local
test user). `backend/.env` holds the backend application configuration and is the
single source for both `./mvnw -pl backend spring-boot:run` (`source backend/.env`)
and the Compose `application` service (`env_file`). Compose adds explicit
`environment` values only where the container genuinely differs from host execution
(container addresses, internal OIDC endpoints, management bind address, the `oidc`
profile, packaged Flyway execution); `environment` overrides `env_file`, so a
container-specific value always wins. Explicit `--observability` startup also enables
metrics export and ECS JSON logs for that packaged invocation, without changing `backend/.env`. The packaged application publishes its
management port only on host loopback (`127.0.0.1:8081`). The root environment also
selects the immutable model mount; `--localization` overrides only the packaged
backend's helper address, preserving the host endpoint and the owner's files.

### Existing administrator credentials

The local session-policy alignment authenticates against the `master` realm with
`KEYCLOAK_ADMIN_USERNAME` and `KEYCLOAK_ADMIN_PASSWORD` from the root `.env`.
These must match the current administrator account in the persisted Keycloak database.
Bootstrap variables create an administrator only during initial setup; changing or
regenerating `.env` never changes that account's stored password.

If startup reports rejected master-realm credentials, verify access at
`http://localhost:8180/admin/` in the **master** realm (not the application's realm),
then update only those two local `.env` values with the working credentials. Do not
paste the password into a command, issue or chat. Rerun `configure-identity` followed
by `application` using the commands below. Recreating containers or changing a
bootstrap password cannot repair a credential mismatch; retain all data and use
Keycloak's administrator recovery procedure if the current credentials are unavailable.

## Start, verify, and stop

```bash
bash scripts/local-dependencies.sh up
bash scripts/local-dependencies.sh verify
bash scripts/local-dependencies.sh status
bash scripts/local-dependencies.sh down
```

On first `up`, the wrapper creates ignored `.env` files with independent random
credentials and mode `0600`. It never prints secret values. To verify the approved
image architectures:

```bash
bash scripts/local-dependencies.sh verify-images
```

Run the complete application with:

```bash
bash scripts/local-dependencies.sh application
```

If Keycloak reports `UnknownHostException: postgres`, check that its container and
PostgreSQL share the Compose network. A stale or missing network attachment can be
recovered with `down` followed by `application` from the same checkout and environment;
this recreates containers while retaining the named database volumes. Do not reset
identity data to fix a network-resolution failure. `verify` checks the configured
synthetic account; additional self-registered accounts do not invalidate that check.

For separate development loops, use the commands in the
[backend README](../../backend/README.md) and
[frontend README](../../frontend/README.md).

## Remember Me verification

#374 prepares **Seguir conectado** using one shared provider and BFF policy in all
environments. [ADR-0027](../decisions/0027-revoke-and-end-bff-sessions-in-the-application.md)
owns its limits and trust model. Start the real packaged application with
`bash scripts/local-dependencies.sh application`; open `http://localhost:8080`.

The import configures a fresh realm. Keycloak's startup import never updates an
existing realm. Both `up` and `application` now run the shared Admin API alignment
command after Keycloak is ready, before starting the packaged BFF. It applies the
reviewed production identity policy, the same one private dev applies
([ADR-0037](../decisions/0037-align-local-and-private-dev-with-production.md)): email
sign-in with an email-only profile and verification, mandatory acceptance of the terms of use, the
password, lockout, session and event policies, and the native BFF mapper. Accounts keep
their IDs, credentials and ratings, and existing usernames still sign in; client secrets,
redirects and SMTP stay intact. No Admin Console edits or data reset are needed.

For an already running matching BFF/Keycloak image, reconcile or inspect explicitly:

```bash
bash scripts/local-dependencies.sh configure-identity
bash scripts/local-dependencies.sh check-identity
```

Each changed apply saves a mode-0600 identity-policy snapshot outside the checkout,
under `${XDG_STATE_HOME:-$HOME/.local/state}/videogame-platform/keycloak-identity`.
Repeated applies with no drift do nothing. The command refuses to extend SSO if
the native mapper provider is absent: rebuild the shared Keycloak image first.
Restore a snapshot with `configure-keycloak-identity --restore <snapshot>`, using its
explicit `--origin`, `--admin-username` and protected `--admin-password-file` inputs.
Self-registration asks only for the email and acceptance of the terms; the password is chosen after
following the verification link that Mailpit captures. Avoid direct `docker compose up` for
setup: it bypasses this alignment.

1. In a clean normal browser profile, disable **restore previous session**, select
   **Iniciar sesión**, verify **Seguir conectado** starts unchecked, select it and
   sign in with the configured synthetic account.
2. Close every window and fully quit the browser process. Reopen the same profile
   and application. Anonymous display is expected until **Iniciar sesión** is
   selected; valid remembered SSO must then return without credentials. Closing
   only a tab does not test browser restart.
3. Repeat in a fresh profile without opting in: a full restart must require
   credentials. A private/new profile must also require them. Browser session
   restoration can retain ordinary cookies but cannot extend server bounds.
4. After BFF inactivity, sign in again and verify remembered re-entry works.
   **Cerrar sesión** appears only in an authenticated account menu. Logging out
   ends both that BFF and the browser's Keycloak session. If the BFF expires between
   displaying that menu and processing the logout click, complete Keycloak's
   confirmation when offered; no persistent 403 must remain. Once the application
   displays anonymous entry, it offers only **Iniciar sesión** and **Crear cuenta**.
   The next sign-in after explicit logout and browser restart must require
   credentials; another browser/account must remain signed in.

Inspect only cookie names/flags: the application cookie remains `HttpOnly`,
`SameSite=Lax` and session-only. Record browser, restore setting, prompts and result;
never collect cookies or tokens. Long boundaries use controlled-clock tests and
shortened disposable equivalents, never changes to a shared realm's clock:

```bash
PROBE_NATIVE_MAPPER=true bash scripts/probe-remember-me-trust.sh
bash scripts/validate-identity.sh
```

The first command checks signed claims. The second exercises the packaged BFF with
PostgreSQL, Keycloak, simulated browser restart and actual container restarts.
CI runs the complete gate. For focused local iteration after packaging the current
combined JAR with affected backend tests, use
`IDENTITY_REUSE_PACKAGE=true IDENTITY_REMEMBER_ME_ONLY=true bash scripts/validate-identity.sh`.
Never reuse a stale package after code or asset edits. For narrower diagnosis,
`IDENTITY_REMEMBER_ME_PHASE=continuity`, `renewal` or `idle` selects only that
remembered-session phase, and `core` runs the session, rating, recovery, revocation and
operator journeys with continuity but without the timed phases; the default runs them
all. CI runs `core`, `renewal` and `idle` as separate legs.

## Wishlist launch emails

Start the local packaged instance with
`WISHLIST_EMAIL_ENABLED=true bash scripts/local-dependencies.sh application`.
The opt-in is available in **Mi perfil**. The local application relay uses Mailpit.
For a real timed run, a disposable account must opt in and wish a game before the
Madrid day of its exact launch.

For immediate delivery to a separate local Mailpit inbox, run these commands from
the repository root with Docker available:

```bash
docker run --rm -d --name gameometro-wishlist-mail-smoke \
  -p 127.0.0.1:1026:1025 -p 127.0.0.1:8026:8025 \
  axllent/mailpit:v1.31.3 --disable-version-check --smtp-disable-rdns
WISHLIST_EMAIL_SMOKE_PORT=1026 ./mvnw -pl backend \
  '-Dtest=WishlistEmailIntegrationTest#deliversLaunchEmailToLocalMailpit' test
```

Open [the test inbox](http://127.0.0.1:8026) and look for the launch notice addressed to
`alice@example.test`. The test opts in a synthetic account, fixes the application
clock to launch day, and invokes the delivery job immediately against disposable
PostgreSQL. The links use `example.test` because the message belongs to the test data.
When finished, close the test inbox with `docker stop gameometro-wishlist-mail-smoke`.

## Password recovery and Mailpit

Keycloak's native reset-credentials flow sends its single-use, time-limited link
through Mailpit; no product form, API or external mail service takes part. The realm
import owns the SMTP target, sender and the `gameometro` email theme, so a fresh realm
is ready. Startup import ignores an existing realm: apply only those reviewed settings,
without touching accounts, clients or sessions, then verify:

```bash
bash scripts/local-dependencies.sh configure-mail
bash scripts/local-dependencies.sh verify
```

Open `http://127.0.0.1:8025` to read captured messages. To exercise the journey, open
the application's sign-in, choose **¿Has olvidado tu contraseña?**, enter the
email (the realm signs in by email, and existing usernames keep working), open the link
from Mailpit in the same browser and choose a new password; Keycloak then completes the
original sign-in and returns to the product. The response never reveals whether the
account exists. The link expires after Keycloak's default five
minutes and works once.

Mailpit keeps at most 100 messages for 24 hours in a temporary in-memory store, so
`down`, a container restart or `reset` discards them. Delete them earlier with the UI's
**Delete all** or `curl -X DELETE http://127.0.0.1:8025/api/v1/messages`. Diagnose
delivery with `bash scripts/local-dependencies.sh logs`: Keycloak logs a failed send as
`KC-SERVICES0026: Failed to send password reset email`, while Mailpit logs each
accepted message. Only this local
mail sink is configured; production delivery belongs to the
[public release gates](delivery-lifecycle.md#public-production-gates).

## Google and Microsoft sign-in

Optional ([ADR-0045](../decisions/0045-offer-google-and-microsoft-sign-in-through-keycloak-brokering.md)).
Without credentials nothing changes: the sign-in shows email and password only.

**Set up.** Exercise the real providers with your own *development* OAuth clients:

- a Google OAuth web client;
- a Microsoft Entra app for personal accounts with the delegated `User.Read` permission.

Their redirect URIs are `http://localhost:8180/realms/videogame-platform/broker/google/endpoint`
and `http://localhost:8180/realms/videogame-platform/broker/microsoft/endpoint`. Put each client ID
and secret, one line each, in the ignored `.local-secrets/social-sign-in/` directory as
`google-client-id`, `google-client-secret`, `microsoft-client-id` and `microsoft-client-secret`.
Then reconcile or inspect:

```bash
bash scripts/local-dependencies.sh configure-social-sign-in
bash scripts/local-dependencies.sh check-social-sign-in
```

The command adds the brokered-terms step, the reviewed first-broker-login flow and the providers
to the existing realm. It leaves accounts and other settings unchanged. A provider without both
files is disabled, never deleted. Rebuild the shared Keycloak image first if Keycloak reports that
the `gameometro-brokered-terms` authenticator is missing.

**What to expect.**
- A new provider account accepts the terms once.
- A Microsoft email is verified through Mailpit.
- Linking a provider to an existing email account asks for that account's password.

**Disposable proof.** `bash scripts/validate-social-sign-in.sh` proves the same journeys with
stand-in providers and no real credentials.

## Local catalogue translations

First install the pinned model using the
[backend model procedure](../../backend/README.md#catalogue-translation-runtime-and-models).
`CATALOGUE_TRANSLATION_MODEL_DIR` selects its immutable directory through the root
`.env` or a process environment override. The wrapper resolves relative mounts from
the repository, checks that installation exists and lets the helper verify its
checksums on startup. Startup never downloads models or launches a catalogue backfill.

For a backend running on the host/IDE, start just the helper:

```bash
bash scripts/local-dependencies.sh localization
bash scripts/local-dependencies.sh verify-localization
```

The helper is available through IPv4 loopback, matching the endpoint in
`backend/.env.example`. Keep using the normal backend development command and local
management backfill procedure in the
[operations runbook](operations-runbook.md#catalogue-localization).
`up --localization` also starts PostgreSQL and Keycloak for that development loop.

For the packaged application, include translation explicitly; it uses the helper's
container address. Both optional stacks can run together:

```bash
bash scripts/local-dependencies.sh application --localization
# Or include metrics and logs in the same foreground invocation:
bash scripts/local-dependencies.sh application --observability --localization
```

The overlay extends the [shared helper definition](../../tools/catalogue-localization/compose.yaml),
so build, loaded-model health check and resource/security bounds have one executable
owner. It retains the model mount read-only and publishes the helper only on
loopback. Helper health does not participate in application readiness; serving stays
PostgreSQL-only when the helper is stopped. An occupied helper port is a startup
conflict, never a reason to publish it elsewhere.

Default startup excludes the helper. `status`, `down` and `reset` include it even
when the selected model is absent. Normal stop/reset preserves installed weights,
manifests and ignored environment files. Update/rollback the model through the
backend procedure, then run `localization` again to rebuild/recreate the helper.

## Local metrics and logs

The overlay extends the [shared service definitions](../../deploy/private-dev/compose.observability.yaml),
so images, bounds, retention, Collector/Prometheus configuration and Grafana
provisioning have one executable owner. Alloy/Loki extend the
[shared log service definitions](../../deploy/private-dev/compose.logs.yaml), including
resource and retention bounds. The overlay adds local application wiring, loopback
OTLP/syslog ingress and the fixed `environment="local"` log label. Local telemetry
and credentials never use private-dev state; no Docker socket is mounted.

### Packaged application with metrics and logs

1. Start Docker Desktop with integration enabled for the WSL distribution, then run
   the prerequisite check above from the repository under `/home`.
2. Start the complete application and observability stack:

   ```bash
   bash scripts/local-dependencies.sh application --observability
   ```

   This creates missing ignored environment files and separate Grafana admin/database
   passwords, builds the packaged application and runs the stack in the foreground. Keep the terminal open.
   The opt-in overlay enables the existing ECS structured logging profile.
   Existing backend settings and secrets are preserved. No IGDB synchronization or
   data seeding is triggered by enabling observability.
3. Open the application at `http://localhost:8080` and Grafana at
   `http://127.0.0.1:3000`. Sign in to Grafana as `owner`, reading the password from
   `.local-secrets/grafana-admin-password` in a local editor. Do not paste it into
   issues or commit the file. Open the **VideoGame Platform** folder; both datasources
   and the [dashboards](observability.md#private-dev-dashboards) are already provisioned. After application migrations
   complete, enable SQL view access in a second terminal:

   ```bash
   bash scripts/provision-grafana-reader.sh --local .env
   ```
   When upgrading an already running observability stack, or when Docker Desktop
   reports a missing `/run/desktop/.../docker-desktop-bind-mounts/...` source after
   restarting WSL/Desktop, refresh the configuration mounts without deleting data:

   ```bash
   bash scripts/local-dependencies.sh observability --recreate
   ```

   This recreates only the five observability services and retains their named
   volumes and credentials. Then run the application command again.
4. Generate normal application traffic and wait a few export/scrape intervals. In a
   second terminal, check the stack:

   ```bash
   bash scripts/local-dependencies.sh status
   bash scripts/local-dependencies.sh verify-observability
   ```

   Verification checks running bounds, authentication, provisioning and query
   execution. It reports missing application data rather than inventing samples.
   Synchronization panels need a real, explicitly initiated synchronization; they
   may legitimately be empty. See [dashboard interpretation](observability.md#private-dev-dashboards)
   for counter, caching and product-learning limitations.
   To generate safe request-completion logs without catalogue fixtures, run:

   ```bash
   for n in 1 2 3; do
     curl --silent --output /dev/null --write-out '%{http_code}\n' \
       -H "X-Correlation-ID: local-log-check-$n" \
       http://localhost:8080/api/v1/session
   done
   ```

   In Grafana **Explore**, select **Platform logs**, choose **Last 15 minutes**, and run:

   ```logql
   {environment="local",service_name="application"} |= "HTTP request completed"
   {environment="local",service_name="application"} | json | correlationId="local-log-check-1"
   ```

   Expand a line to inspect its ECS fields. IDs remain fields, never indexed labels.
   Allow a few seconds for ingestion. See [log exploration and loss limits](observability.md)
   for filtering, retention and best-effort delivery. Only the packaged application
   stdout/stderr is forwarded; IDE/Maven process logs are not collected by this overlay.
5. Stop the foreground command with Ctrl+C, then stop/remove the local containers
   while retaining their volumes:

   ```bash
   bash scripts/local-dependencies.sh down
   ```

   Start again with the same command in step 2. Grafana provisioning and retained
   metrics and Loki history survive normal stop/start. Do not delete or regenerate the password file:
   Grafana's initialized database retains the original password.

   For a disposable reset, `bash scripts/local-dependencies.sh reset --yes` removes
   this local project's containers and volumes, including database, identity, metrics
   and Loki history. Ignored environment files and the Grafana password are preserved.

### Backend from an IDE or Maven

Start dependencies plus observability with `bash scripts/local-dependencies.sh up --observability`,
or add just the observability stack to already-running dependencies with
`bash scripts/local-dependencies.sh observability`.

For the existing [backend development command](../../backend/README.md), load
`backend/.env` as usual and then set `TELEMETRY_OTLP_METRICS_ENABLED=true` and
`TELEMETRY_OTLP_METRICS_ENDPOINT=http://localhost:4318/v1/metrics` in that process
(or its IDE run configuration). Keep the other backend configuration, including
migration and identity settings, as documented by the backend README. The packaged
application uses the internal Collector hostname automatically; host execution uses
loopback. Do not run both backends on port 8080 simultaneously.

Local `down`, `status` and `reset` include all optional observability services. Port 3000,
1514/UDP or 4318 already occupied means the local startup must resolve that conflict; it must
never silently fall back to a public bind. Access on private dev still uses the
[owner SSH tunnel](../../deploy/private-dev/README.md#metrics-dashboards).

## Disposable reset

The named PostgreSQL, Prometheus and Grafana volumes persist through normal
`down`/`up`. Reset only after
confirming it contains disposable project-local data:

```bash
bash scripts/local-dependencies.sh reset
```

`reset --yes` is reserved for an explicitly disposable non-interactive environment.
The wrapper validates the fixed Compose project name and removes only that project's
containers, networks, PostgreSQL volume and optional metrics/Grafana/Loki volumes; it does
not delete repository files, images, `.env` files, `.local-secrets`, unrelated volumes
or remote data.

Keycloak runs over loopback HTTP and uses a non-personal synthetic test account.
The local and private-dev images build the lightweight `gameometro` theme from
[`Dockerfile`](../../deploy/private-dev/keycloak/Dockerfile), copying brand, fonts and
art from their canonical frontend sources. `up` rebuilds that image from cached
layers, so theme changes recreate the Keycloak container; inherited Keycloak templates own credential
forms and validation. Existing realms are not overwritten by startup import. Set the
`gameometro` Login theme, `Gameómetro` display name and supported/default Spanish
locale in Realm Settings, run `configure-mail` for
[password recovery](#password-recovery-and-mailpit), or reset only a verified
disposable local database to re-import the configuration.
The shared imported realm contains environment-neutral identity/client policy; its
origins come from `APPLICATION_PUBLIC_ORIGIN`. A separate local-only user import adds
the synthetic account and is not mounted by private dev. The realm enables
Keycloak-hosted self-registration, so a new visitor can
create an account directly from the product header through the themed Keycloak
registration flow, or follow the registration link on its sign-in screen, without administrator provisioning;
the realm import owns this setting, so applying it to an already-provisioned instance
needs an explicit update in Realm Settings, or a reset of a disposable local database.
For `KEYCLOAK_BFF_CLIENT_SECRET`, the
realm keeps the secret it was imported with, so a regenerated `.env` (for example a
fresh worktree sharing the same Compose project) makes every login return to the game
as "not completed" until the stored secret and `.env` agree again; `verify` reports
this mismatch explicitly. Remote environments require private HTTPS, separate
secrets, backups, and the platform controls; local settings are not production
defaults.
