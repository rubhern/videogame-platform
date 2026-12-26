# VideoGame Platform frontend

The frontend is a client-rendered React/TypeScript SPA for the approved same-origin
BFF/API. Its home at `/` (#382) composes previews of the features below. It implements the
complete MVP journey: `UC-001` release discovery, `UC-010` weekly, monthly and current-year
featured releases,
`UC-002` bounded catalogue search, `UC-003` public game details, the `UC-004`
same-origin authentication boundary (direct BFF/OIDC navigation to hosted identity screens,
anonymous account entry,
an authenticated header account control and CSRF-protected logout that continues through
Keycloak), the
`UC-005`–`UC-007` inline personal rating on the game page, `UC-008`
`/mis-puntuaciones`, the post-MVP `UC-015` personal statistics at
`/mis-puntuaciones/estadisticas`, the `UC-014` preferred platforms (the first-run `/bienvenida`,
`/mis-plataformas` and the **Mis plataformas** switch in Mi cuenta that applies them to
Destacados, the release explorer and the calendar), the post-MVP `UC-016` release calendar (**Calendario de lanzamientos**) at
`/lanzamientos/calendario`, the post-MVP `UC-018` player-rating ranking **TOPómetro** at
`/topometro` with an optional platform filter, the post-MVP `UC-029` **GOTY** at
`/goty` and `/goty/<year>`, the post-MVP `UC-020`
ranking **Próximos destacados** at `/lanzamientos/proximos` and `/plataformas/<plataforma>/proximos`,
with **Explorar catálogo** at `/lanzamientos/catalogo` and `/plataformas/<plataforma>/catalogo`, the
post-MVP `UC-030` section **Videojuegos españoles** at `/videojuegos-espanoles`, with `/proximos`,
`/lanzamientos`, `/catalogo` and `/topometro` beneath it, and
the operator-only `UC-011`–`UC-013`, `UC-031` and historical `UC-017` `/administracion/catalogo`. Behaviour is specified by the
[use cases](../docs/architecture/application/mvp-use-cases.md) and the
[frontend design guidelines](../docs/development/frontend-design.md); this README
owns only how to build, run, and organise it.

## Install and verify

Run from the repository root with Node.js 24 and npm 11:

```bash
npm ci
npm run frontend:verify
```

`frontend:verify` regenerates OpenAPI types, lints, type-checks, runs component tests,
builds production assets, and verifies that Playwright can discover the browser
tests. Exact dependency versions and scripts live in
[`package.json`](package.json) and the root lock file.

## Develop locally

Start the backend on port 8080, then:

```bash
npm run frontend:dev
```

Vite serves `http://localhost:5173` and proxies `/api`, `/auth`, `/login` and `/actuator` to
the backend. Those paths remain server-owned and must not become client routes.
Production assets are written to ignored `frontend/dist/`; build the deployable
same-origin JAR with `bash scripts/package-application.sh` and validate the packaged
browser path with `bash scripts/validate-browser.sh`.

The Vite development proxy targets the local BFF. Set GAMEOMETRO_DEV_BACKEND when the
local BFF runs on another port.

To preview the [navigation loading indicator](../docs/development/frontend-design.md#navigation-and-scroll-position),
open [the local demo](http://localhost:5173/__dev/navegacion) in Vite and select
**Abrir una página que tarda 5 segundos**. The demo works without a backend.

## Public legal pages

`/privacidad`, `/condiciones`, `/aviso-legal` and `/cookies` are anonymous routes in
local, private-dev and production builds, linked from the shared footer. The [approved Spanish source](../docs/legal/public-texts-es.md) owns
all public wording. After an approved source change, run
`node scripts/prepare-legal-content.mjs` from the repository root. Build/tests check
the generated safe React data and registration localization in both realm imports.
Only public sections enter the application; editorial metadata and the administrative
template stay in documentation. The only consent control is the optional analytics notice
below.
Text approval and build availability do not authorize a public production deployment;
the [release gates](../docs/development/delivery-lifecycle.md#public-production-gates)
remain separate. Existing realms require explicit operator reconciliation because
startup import does not update them; see [product integration](../docs/development/data-protection.md#publication-and-product-integration).

## Product analytics

`src/features/analytics/` owns consent-gated GA4 (#507,
[ADR-0038](../docs/decisions/0038-measure-product-use-with-consent-gated-ga4.md)). The shell
reads the public `/web-analytics` configuration; without a measurement ID nothing is shown or
loaded. With one, the notice asks once and the footer's **Configurar cookies** reopens it. Only
acceptance loads Google's tag, and only route templates from `route-names.ts` and the typed,
bounded dictionary in `events.ts` are sent. Features report through `trackEvent`, which does
nothing without consent; URL-state changes (Destacados's period, the calendar, the explorer's
filters) are read centrally by `url-signals.ts`, and ranked lists mark their links with
`data-analytics-list` and `data-analytics-position`. Never add a query string, search term,
score, game or account identifier, email or free text to an event.

## Structure and ownership

| Path | Responsibility |
|---|---|
| `src/app/` | Providers, router, query client, and application shell |
| `src/features/` | Product capabilities and their API/view-model/UI code |
| `src/pages/` | Route-level composition |
| `src/shared/api/` | Generated contract and product-facing transport boundary |
| `src/shared/brand/` | Canonical Gameómetro standalone mark and shared lockup SVGs and their inline components |
| `src/shared/catalogue/` | Catalogue presentation shared by release browsing and search |
| `src/shared/score/` | Score temperature bands and the G-meter shared by the game page and personal ratings; the external player score check shared by discovery and the game page; the compact score readings shared by release discovery, search results and personal ratings |
| `src/shared/share-image/` | Canvas drawing kit for exported PNG images, shared by the weekly and monthly social carousels and the public profile image |
| `src/shared/ui/` | UI patterns with demonstrated cross-feature reuse |
| `src/styles/` | Global Tailwind entry and shared visual foundations |
| `src/test/` | Shared component-test setup |
| `tests/` | Packaged browser journeys |

Keep feature behaviour close to its feature. Do not create a design system, global
state store, or generic abstraction without demonstrated reuse or ownership value.

## Deployed build identity

Each document startup writes one developer-console info message:
`Gameómetro <application-version> — revision <source-sha-prefix>`.
It stays outside React rendering and does not repeat during client navigation.
Packaged builds inject the same application version/source revision used for the
Maven build information and OCI labels; the Dockerfile and packaging script own
that wiring. Standalone Vite uses the frontend package version and
`local-development` unless build metadata is injected. No second version constant,
browser secret or public metadata endpoint is added.

After private-dev promotion, open DevTools **Console**, enable info messages and
reload the application with the network cache disabled. Compare its version and
12-character SHA with the selected publication/deployment receipt. Deployment smoke
checks that message against the candidate's expected metadata. A browser still
holding an earlier document can retain the earlier bundle until reloaded.

## API, routing, and state

[`openapi.yaml`](../docs/architecture/api/openapi.yaml) is the wire contract.
`openapi-typescript` generates `src/shared/api/generated/schema.d.ts`; never edit it.
`openapi-fetch` stays behind product-facing API functions and hooks so generated
transport types do not spread through components. Follow the
[OpenAPI workflow](../docs/development/openapi.md).

Each route's page is its own chunk: [`router.tsx`](src/app/router.tsx) declares it with React
Router's `lazy`, so a first visit downloads the shell and that page, fetched in parallel with the
route's data read (#656). [`render-app.tsx`](src/test/render-app.tsx) resolves every chunk before
the tests render. A chunk that fails to load is asked for twice more
([`load-module.ts`](src/shared/browser/load-module.ts)); after that the route shows
[`route-error.tsx`](src/app/route-error.tsx), whose ways out load a new document, because a
release removes the previous one's chunks. The image that opens a page (a featured hero, the TOPómetro podium, the first
release row, a game's cover) is fetched first and never deferred; every other image loads lazily.
The server preloads the same images from the document head on those routes' plain paths
([ADR-0049](../docs/decisions/0049-insert-link-preview-metadata-into-the-served-entry-point.md#first-paint-image-preloads-656)),
so a change to which images a page marks high priority, or to their renditions, changes the
backend's `FirstPaintImages` in the same change. [`index.html`](index.html) also preloads the
`/web-analytics` configuration and the `/session` read, which the first paint and discovery's
reads wait for (#668). A preload must keep the exact URL and the same-origin `fetch` the app
sends, or the browser fetches twice. Page openings fade in from a faint start, never from
transparent, so the browser counts their first paint
([depth and motion](../docs/development/frontend-design.md#depth-and-motion)).

React Router owns navigation. TanStack Query owns server state, caching, loading, and
invalidation. Component state owns transient interaction state; URL parameters own
navigable/shareable state when safe (the featured week or month, release view and filters,
search query and page). The canonical featured destination is `/lanzamientos/destacados`; `week`, `month` and
`granularity` keep the existing weekly/monthly URL state. `/` is the home (#382), whose
previews live in the home feature. The [home design](../docs/development/frontend-design.md#home)
describes its navigation and context. A game opened from the home returns to that selection
with **Volver al inicio**. The **Lanzamientos** disclosure
links to **Destacados**, **Explorar** (`/lanzamientos`) and **Calendario**
(`/lanzamientos/calendario`). **Lo mejor** opens [TOPómetro](../docs/development/frontend-design.md#topómetro)
(`/topometro`). Its URL carries the selected source, platform, genre and year. Loaded pages stay
in the document's query cache for Back and the game page's return link.
**Plataformas** (`/plataformas`) holds only the open other platform (`plataforma=<platformId>`).
The platform contexts, catalogue and upcoming highlights links, and shared contextual navigation
live in `src/features/platforms/`.
The header's desktop disclosure and compact menu share `app/platform-shortcuts.tsx`; the
[frontend design guidelines](../docs/development/frontend-design.md#shared-platform-navigation)
own their interaction and visual rules. The glossary owns their [product meanings](../docs/product/glossary.md#user-facing-terms). Values outside the contract shape
fall back to a safe default before reaching the API. Personal filters live only in
component state and personal query data is discarded when the page unmounts. OAuth
tokens and personal responses are never stored in browser storage; same-origin
requests preserve the BFF cookie and CSRF contract.

Game links use `/games/{gameId}/{slug}`; the slug is descriptive and the internal ID
alone drives the API read. Personal rating mutations never retry: a conflict re-reads
the personal rating, an authentication or CSRF rejection re-reads the session, and an
ambiguous transport failure keeps the last valid state and offers an explicit re-read.
An anonymous rating press starts authentication through the BFF `/auth/rating-intent`
routes; the single-use recovered value is persisted once on return.

## Accessibility and testing

Every implemented state must be usable with semantic HTML, keyboard navigation,
visible focus, accessible names, and understandable loading/empty/error feedback.
Component tests use Vitest and React Testing Library; Playwright owns complete
packaged journeys and axe checks. Test observable behaviour rather than component
internals.

The project-specific frontend skill and
[ADR-0012](../docs/decisions/0012-use-react-typescript-and-vite-for-the-web-frontend.md)
define the approved framework boundary. Next.js, SSR, React Server Components,
another state library, and a component library remain deferred until a concrete need
is approved.
