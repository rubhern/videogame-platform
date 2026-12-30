import { expect, test, type Page } from "@playwright/test";

import { analyzeAccessibility } from "./fixtures/accessibility";
import { reachHomeAfterSignIn } from "./fixtures/sign-in-destination";

const PS5 = { platformId: "10000000-0000-4000-8000-000000000001", name: "PlayStation 5" };
const PC = { platformId: "10000000-0000-4000-8000-000000000003", name: "Windows PC" };
const XBOX = { platformId: "10000000-0000-4000-8000-000000000004", name: "Xbox Series X|S" };
const WORLD = { regionId: "20000000-0000-4000-8000-000000000001", name: "Mundial" };
const LEAD = "Castlevania: Belmont's Curse of the Endless Night";

const fallbackCover = {
  kind: "fallback",
  url: "/assets/covers/fallback.svg",
  alternativeText: "Portada oficial no disponible",
  attribution: null,
};

function release(gameId: string, releaseDate: { precision: string; value: string }, review = false) {
  return {
    releaseId: `release-${gameId}`,
    stage: "full_release",
    gameId,
    platform: PS5,
    region: WORLD,
    releaseDate,
    status: "scheduled",
    provenance: { sourceKind: "external_provider", sourceName: "IGDB", sourceEntityType: "release_date" },
    verificationLevel: "provider_only",
    reviewStatus: review ? "required" : "not_required",
  };
}

/** A week with long titles, a subtitle, a month-precision release and a pending review. */
function featuredItem(id: string, title: string, day: string, extra: Record<string, unknown> = {}) {
  return {
    gameId: id,
    slug: id,
    canonicalTitle: title,
    primaryCover: fallbackCover,
    featuredImage: {
      kind: "fallback",
      presentation: "fill",
      url: "/assets/featured/fallback.svg",
      compactUrl: "/assets/featured/fallback.svg",
      alternativeText: `Imagen destacada no disponible de ${title}`,
      attribution: null,
    },
    releases: [{ ...release(id, { precision: "day", value: day }), platform: PS5 }, { ...release(`${id}-pc`, { precision: "day", value: day }), platform: PC }],
    genres: [{ genreId: "adventure", name: "Aventura" }, { genreId: "hack-and-slash-beat-em-up", name: "Hack and slash" }],
    ...extra,
  };
}

const featured = {
  granularity: "week",
  week: "2026-W44",
  evaluatedOn: "2026-10-28",
  window: { from: "2026-10-26", to: "2026-11-01" },
  navigation: { previous: "2026-W43", next: "2026-W45" },
  selection: { status: "ranked", popularityFreshness: "fresh", popularityObservedAt: "2026-10-27T05:00:00Z" },
  items: [
    featuredItem("lead", LEAD, "2026-10-29", {
      scores: {
        community: { status: "available", mean: 8.1, count: 3 },
        external: { source: "igdb", kind: "player", value: 8.7, scale: 10, count: 1234,
          attribution: { label: "Jugadores IGDB", sourceUrl: "https://www.igdb.com/games/lead" }, observedAt: "2026-10-20T08:00:00Z" },
      },
    }),
    featuredItem("wolf", "The Wolf Among Us Remastered: The Complete Collection Edition", "2026-10-29"),
    featuredItem("queen", "Queen's Domain", "2026-10-30"),
    featuredItem("lizards", "Terrible Lizards", "2026-10-29"),
    featuredItem("nun", "Remothered: Red Nun's Legacy", "2026-10-27"),
  ],
};

/** The month Destacados opens on; the same games as its last week. */
const featuredMonth = {
  ...featured,
  granularity: "month",
  week: undefined,
  month: "2026-10",
  window: { from: "2026-10-01", to: "2026-10-31" },
  navigation: { previous: "2026-09", next: "2026-11" },
};

const rolling = {
  evaluatedOn: featured.evaluatedOn,
  window: { from: "2026-10-29", to: "2026-11-27" },
  activeFilters: { platformIds: [], regionIds: [] },
  availableFilters: { platforms: [PS5, PC, XBOX], regions: [WORLD] },
  items: [
    ...featured.items.slice(0, 4),
    featuredItem("nun", "Remothered: Red Nun's Legacy", "2026-11-27"),
    featuredItem("phantom", "Phantom Blade Zero", "2026-11-05"),
    featuredItem("atmosfar", "Atmosfar", "2026-11-07"),
  ],
  page: { number: 1, size: 7, totalItems: 52, totalPages: 8 },
};

const arrivals = {
  ...rolling,
  window: { from: "2026-09-29", to: "2026-10-28" },
  items: ["Ori", "Avowed", "Keeper", "South of Midnight", "Hellblade II", "Pentiment"].map((title, index) => {
    const item = featuredItem("recent-" + index, title, "2026-10-" + (28 - index));
    return { ...item, releases: item.releases.map(release => ({ ...release, status: "released" })) };
  }),
  page: { number: 1, size: 13, totalItems: 6, totalPages: 1 },
};
const stateRead = "/api/v1/me/library/states?" + arrivals.items.map(({ gameId }) => "gameIds=" + gameId).join("&");

function ranking(source: string) {
  const titles = ["The Witcher 3: Wild Hunt", "The Legend of Zelda: Breath of the Wild", "Hollow Knight: Silksong"];
  return {
    source,
    items: titles.map((title, index) => ({
      position: index + 1,
      gameId: `ranked-${index + 1}`,
      slug: `ranked-${index + 1}`,
      canonicalTitle: title,
      primaryCover: fallbackCover,
      genres: [{ genreId: "rpg", name: "Rol" }],
      releaseSummary: { platforms: [PS5, PC, XBOX], totalPlatforms: 6, earliestKnownYear: 2015, latestKnownYear: 2026 },
      score: source === "igdb_players"
        ? { source: "igdb", kind: "player", value: 9.4 - index / 10, scale: 10, count: 5494 - index * 1000,
          attribution: { label: "Jugadores IGDB", sourceUrl: `https://www.igdb.com/games/ranked-${index + 1}` }, observedAt: "2026-10-20T08:00:00Z" }
        : { source: "gameometro", kind: "community", value: 10 - index, scale: 10, count: 1 },
    })),
    page: { number: 1, size: 20, totalItems: 3, totalPages: 1 },
  };
}

const directory = [PS5, PC, XBOX, { platformId: "10000000-0000-4000-8000-000000000002", name: "Nintendo Switch 2" },
  { platformId: "ps4-id", name: "PlayStation 4" }, { platformId: "android-id", name: "Android" }];

const playing = (gameId: string, canonicalTitle: string, stateChangedAt: string) =>
  ({ gameId, slug: gameId, canonicalTitle, primaryCover: fallbackCover, state: "playing", stateChangedAt, released: true });

/** The first page of each private read the signed-in corner composes: Jugando with every state's count. */
const library = {
  items: [playing("hades-ii", "Hades II", "2026-11-12T10:00:00Z"), playing("balatro", "Balatro", "2026-09-02T10:00:00Z")],
  counts: { wished: 17, backlog: 22, playing: 2, completed: 128, abandoned: 1, total: 170 },
  page: { number: 1, size: 3, totalItems: 2, totalPages: 1 },
  ratedWithoutState: 0,
};

const wished = (gameId: string, canonicalTitle: string, timing: string, releaseDate: { precision: string; value: string | null }) =>
  ({ gameId, slug: gameId, canonicalTitle, primaryCover: fallbackCover, timing, releaseDate });

const wishlist = {
  items: [
    wished("gta-vi", "Grand Theft Auto VI", "upcoming", { precision: "day", value: "2027-05-26" }),
    wished("silksong", "Hollow Knight: Silksong", "released", { precision: "day", value: "2025-09-04" }),
    wished("witcher-4", "The Witcher IV", "undated", { precision: "unknown", value: null }),
  ],
  page: { number: 1, size: 3, totalItems: 17, totalPages: 6 },
};

const ratings = { items: [], page: { number: 1, size: 1, totalItems: 312, totalPages: 312 } };

/** Exact paths, so the wishlist read never answers the hearts' status read beside it. */
const apiPath = (path: string) => (url: URL) => url.pathname === path;

const isWeek = (url: string) => {
  const params = new URL(url).searchParams;
  return params.has("week") || params.get("granularity") === "week";
};

/** Every read the home composes, from fixtures; one can be replaced to fail. */
async function stubHome(page: Page, options: { session?: object; failFeatured?: boolean } = {}) {
  const requests: string[] = [];
  page.on("request", (request) => {
    const url = new URL(request.url());
    if (url.pathname.startsWith("/api/")) requests.push(url.pathname + url.search);
  });
  await page.route("**/api/v1/web-analytics", (route) => route.fulfill({ json: {} }));
  await page.route("**/api/v1/home-rankings/*", (route) => route.fulfill({ json: { items: [] } }));
  await page.route("**/api/v1/session", (route) => route.fulfill({ json: options.session ?? { authenticated: false } }));
  await page.route("**/api/v1/me/platform-preferences", (route) => route.fulfill({ json: { configured: true, platforms: [] } }));
  await page.route("**/api/v1/me/wishlist/status?*", (route) => route.fulfill({ json: { gameIds: [] } }));
  await page.route(apiPath("/api/v1/me/library"), (route) => route.fulfill({ json: library }));
  await page.route(apiPath("/api/v1/me/wishlist"), (route) => route.fulfill({ json: wishlist }));
  await page.route(apiPath("/api/v1/me/ratings"), (route) => route.fulfill({ json: ratings }));
  await page.route(apiPath("/api/v1/me/notifications"), (route) => route.fulfill({ json: { items: [] } }));
  await page.route("**/api/v1/featured-releases*", (route) =>
    options.failFeatured
      ? route.fulfill({ status: 500, json: { code: "INTERNAL_ERROR", correlationId: "home-featured" } })
      : route.fulfill({ json: isWeek(route.request().url()) ? featured : featuredMonth }));
  await page.route("**/api/v1/release-calendar?*", (route) => route.fulfill({ status: 503, json: { code: "CATALOGUE_NOT_READY" } }));
  await page.route("**/api/v1/releases?*", (route) => {
    const params = new URL(route.request().url()).searchParams;
    if (!params.has("includeFeaturedMedia")) return route.fulfill({ json: arrivals });
    return options.failFeatured
      ? route.fulfill({ status: 500, json: { code: "INTERNAL_ERROR", correlationId: "home-featured" } })
      : route.fulfill({ json: rolling });
  });
  await page.route("**/api/v1/me/library/states?*", route => route.fulfill({ json: { entries: [] } }));
  await page.route("**/api/v1/game-rankings?*", (route) =>
    route.fulfill({ json: ranking(new URL(route.request().url()).searchParams.get("source") ?? "igdb_players") }));
  await page.route("**/api/v1/platforms", (route) => route.fulfill({ json: { items: directory } }));
  return requests;
}

test("saves the lead and release cards from home and Destacados", async ({ page }) => {
  await stubHome(page, { session: { authenticated: true, csrfToken: "wishlist-proof" } });
  const saved = new Set<string>();
  await page.route("**/api/v1/me/wishlist/status?*", (route) => {
    const ids = new URL(route.request().url()).searchParams.getAll("gameIds");
    return route.fulfill({ json: { gameIds: ids.filter((id) => saved.has(id)) } });
  });
  await page.route("**/api/v1/me/wishlist/games/*", async (route) => {
    const method = route.request().method();
    expect(["PUT", "DELETE"]).toContain(method);
    const id = new URL(route.request().url()).pathname.split("/").at(-1) ?? "";
    if (method === "PUT") saved.add(id);
    else saved.delete(id);
    await route.fulfill({ status: 204 });
  });
  await page.goto("/");
  const releases = page.getByRole("region", { name: "Lanzamientos" });
  const lead = releases.getByRole("button", { name: `La quiero: ${LEAD}` });
  await expect(lead).toHaveAttribute("aria-pressed", "false");
  await expect(lead).toHaveCSS("border-top-width", "1px");
  await expect(releases.locator(".home-feature-facts").getByRole("button", { name: /La quiero/ })).toBeVisible();
  await lead.click();
  await expect(lead).toHaveAttribute("aria-pressed", "true");
  await releases.locator(".home-feature").screenshot({ path: test.info().outputPath("home-hero-wishlist.png") });

  const next = releases.getByRole("button", { name: "La quiero: Queen's Domain" });
  await expect(next).toHaveAttribute("aria-pressed", "false");
  await next.click();
  await expect(next).toHaveAttribute("aria-pressed", "true");

  await releases.getByRole("button", { name: /5 nov · Phantom Blade Zero/ }).click();
  const fromDay = releases.getByRole("button", { name: "La quiero: Phantom Blade Zero" });
  await expect(fromDay).toHaveAttribute("aria-pressed", "false");
  await fromDay.click();
  await expect(fromDay).toHaveAttribute("aria-pressed", "true");
  await expect(page).toHaveURL(/\?juego=phantom$/);

  await releases.getByRole("link", { name: "Ver destacados" }).click();
  const featuredLead = page.locator(".featured-hero-section").getByRole("button", { name: `La quiero: ${LEAD}` });
  await expect(featuredLead).toHaveAttribute("aria-pressed", "true");
  expect(await featuredLead.evaluate((heart) => parseFloat(getComputedStyle(heart).borderTopWidth))).toBeGreaterThan(0);
  await expect(page.locator(".wishlist-hero-facts").getByRole("button", { name: /La quiero/ })).toBeVisible();
  await featuredLead.click();
  await expect(featuredLead).toHaveAttribute("aria-pressed", "false");
  await page.locator(".featured-hero-section").screenshot({ path: test.info().outputPath("featured-hero-wishlist.png") });
  const cardName = { name: "La quiero: Terrible Lizards" };
  const featuredCard = page.getByRole("region", { name: "Más lanzamientos destacados" }).getByRole("button", cardName);
  const indieCard = page.getByRole("region", { name: "Destacados indie" }).getByRole("button", cardName);
  await expect(featuredCard).toHaveAttribute("aria-pressed", "false");
  await expect(indieCard).toHaveAttribute("aria-pressed", "false");
  await featuredCard.click();
  await expect(featuredCard).toHaveAttribute("aria-pressed", "true");
  await expect(indieCard).toHaveAttribute("aria-pressed", "true");
  await expect(page).toHaveURL(/\/lanzamientos\/destacados/);
  expect([...saved]).toEqual(["queen", "phantom", "lizards"]);
});

test("the six arrivals share a state read and offer a choice without assuming a state", async ({ page }) => {
  const requests = await stubHome(page, { session: { authenticated: true, csrfToken: "state-proof" } });
  await page.route("**/api/v1/me/library/games/recent-0", async route => {
    expect(route.request().method()).toBe("PUT");
    expect(route.request().postDataJSON()).toEqual({ state: "playing" });
    await route.fulfill({ status: 204 });
  });
  await page.goto("/");
  const recent = page.getByRole("region", { name: "Recién llegados" });
  await expect(recent.getByRole("article")).toHaveCount(6);
  await recent.getByRole("button", { name: "Añadir Ori a Mis juegos" }).click();
  const picker = page.getByRole("dialog");
  await picker.getByRole("button", { name: "Jugando" }).click();
  await expect(recent.getByRole("button", { name: "Jugando: cambiar el estado de Ori" })).toBeVisible();
  expect(requests.filter(path => path.startsWith("/api/v1/me/library/states?"))).toEqual([stateRead]);
});

const pageFits = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth);

/** No element inside a preview is wider than the page's own column (clipping would hide it). */
const clipped = (page: Page) => page.evaluate(() => [...document.querySelectorAll(".home-page section, .home-page article")]
  .filter((element) => element.getBoundingClientRect().right > innerWidth + 0.5 || element.getBoundingClientRect().left < -0.5)
  .filter((element) => !element.closest(".home-more-list"))
  .map((element) => element.className || element.tagName));

for (const width of [320, 390, 834, 1320]) {
  test(`the home composes every preview without page overflow at ${width}px`, async ({ page }, testInfo) => {
    await page.setViewportSize({ width, height: 900 });
    await page.emulateMedia({ reducedMotion: "reduce" });
    await stubHome(page);
    const socialRequests: string[] = [];
    const socialHosts = /(^|\.)(instagram\.com|x\.com|twitter\.com)$/;
    page.on("request", (request) => {
      if (socialHosts.test(new URL(request.url()).hostname)) socialRequests.push(request.url());
    });
    await page.goto("/");

    await expect(page.getByRole("heading", { level: 1, name: "Descubre tu próximo juego" })).toBeVisible();
    await expect(page).toHaveTitle("Gameómetro – Lanzamientos y ranking de videojuegos");
    const lead = page.getByRole("article", { name: LEAD });
    await expect(lead.getByRole("heading", { level: 2 })).toHaveAccessibleName(LEAD);
    for (const region of ["Lanzamientos", "TOPómetro", "Explora por plataforma", "Tu criterio. Tu historia.", "Pulso de la semana"]) {
      await expect(page.getByRole("region", { name: region })).toBeAttached();
    }
    await expect(page.getByRole("list", { name: "Podio de Jugadores IGDB" }).getByRole("article")).toHaveCount(3);
    await expect(page.getByRole("list", { name: "Próximos lanzamientos" }).getByRole("article")).toHaveCount(6);
    await expect(lead.getByRole("link", { name: LEAD, exact: true })).toBeInViewport();
    await page.getByRole("button", { name: "Rechazar todo" }).click();
    await expect(page.getByRole("link", { name: "Ver destacados" })).toBeInViewport();
    await expect(lead.locator(".home-feature-art")).toBeVisible();
    await expect(lead.locator(".home-feature-art img")).toHaveCSS("object-fit", "cover");
    if (width >= 720) {
      await expect(lead.locator(".home-feature-art img")).toHaveCSS("object-position", "50% 0%");
      const frame = await lead.locator(".home-feature-art").boundingBox();
      expect(Math.abs(frame?.y ?? Infinity)).toBeLessThan(3);
    }
    if (width === 1320) {
      // The artwork leads the first view while the calendar and more games remain discoverable.
      const hero = await lead.boundingBox();
      expect(hero?.y ?? Infinity).toBeLessThan(285);
      expect(hero?.height ?? 0).toBeGreaterThanOrEqual(500);
      await expect(page.getByRole("list", { name: "Fechas de lanzamiento" }).getByRole("button").last())
        .toBeInViewport({ ratio: 1 });
      await expect(page.getByRole("list", { name: "Próximos lanzamientos" }).locator(".home-more-media").first())
        .toBeInViewport({ ratio: 0.25 });
    }
    const podiums = page.locator(".home-podium-source");
    const first = await podiums.nth(0).boundingBox();
    const second = await podiums.nth(1).boundingBox();
    expect(first).not.toBeNull();
    if (width >= 761) {
      expect(second?.y).toBe(first?.y);
      await expect(page.getByRole("group", { name: "Puntuaciones del TOPómetro" })).toBeHidden();
    } else {
      expect(second).toBeNull();
    }
    expect(await pageFits(page)).toBe(true);
    expect(await clipped(page)).toEqual([]);
    const product = page.getByRole("contentinfo").getByRole("navigation", { name: "Gameómetro" });
    const social = product.getByRole("group", { name: "Redes sociales de Gameómetro" });
    const instagram = social.getByRole("link", { name: "Gameómetro en Instagram (se abre en otra pestaña)" });
    const tiktok = social.getByRole("link", { name: "Gameómetro en TikTok (se abre en otra pestaña)" });
    const youtube = social.getByRole("link", { name: "Gameómetro en YouTube (se abre en otra pestaña)" });
    const x = social.getByRole("link", { name: "Gameómetro en X (se abre en otra pestaña)" });
    const profiles = [instagram, tiktok, youtube, x];
    await expect(social.getByRole("link")).toHaveCount(4);
    await expect(instagram).toHaveAttribute("href", "https://www.instagram.com/gameometro/");
    await expect(tiktok).toHaveAttribute("href", "https://www.tiktok.com/@gameometro");
    await expect(youtube).toHaveAttribute("href", "https://www.youtube.com/@gameometro");
    await expect(x).toHaveAttribute("href", "https://x.com/gameometro");
    await social.scrollIntoViewIfNeeded();
    for (const link of profiles) await expect(link).toBeInViewport({ ratio: 1 });
    for (const link of profiles) {
      await expect(link).toHaveAttribute("target", "_blank");
      await expect(link).toHaveAttribute("rel", "noopener");
      await expect(link).toHaveText("");
      await expect(link).toHaveCSS("width", "44px");
      await expect(link).toHaveCSS("height", "44px");
      await expect.poll(() => link.locator("img").evaluate((img: HTMLImageElement) => img.naturalWidth))
        .toBeGreaterThan(0);
    }
    await product.getByRole("link", { name: "Contacto y sugerencias" }).focus();
    await page.keyboard.press("Tab");
    for (const link of profiles) {
      await expect(link).toBeFocused();
      if (link !== x) await page.keyboard.press("Tab");
    }
    await expect(x).toHaveCSS("outline-style", "solid");

    const siteData = await page.locator('script[type="application/ld+json"]').evaluate(
      (script) => JSON.parse(script.textContent ?? ""),
    );
    expect(siteData).toMatchObject({
      "@context": "https://schema.org",
      "@graph": [
        {
          "@type": "Organization",
          name: "Gameómetro",
          url: "https://gameometro.com/",
          logo: "https://gameometro.com/apple-touch-icon.png",
          sameAs: await social.getByRole("link").evaluateAll((links) => links.map((link) => link.getAttribute("href"))),
        },
        { "@type": "WebSite", name: "Gameómetro", alternateName: "Gameometro", url: "https://gameometro.com/" },
      ],
    });
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
    expect(socialRequests).toEqual([]);
    expect((await page.context().cookies()).filter(({ domain }) => socialHosts.test(domain))).toEqual([]);
    await page.screenshot({ path: testInfo.outputPath(`home-${width}.png`), fullPage: true });
  });
}

for (const width of [320, 390]) {
  test(`the consent notice stays above the home stage's light at ${width}px`, async ({ page }, testInfo) => {
    await page.setViewportSize({ width, height: 900 });
    await stubHome(page);
    await page.route("**/api/v1/web-analytics", (route) =>
      route.fulfill({ json: { googleAnalytics: { measurementId: "G-TEST1234" } } }));
    await page.goto("/");

    await expect(page.getByRole("heading", { level: 1, name: "Descubre tu próximo juego" })).toBeVisible();
    const notice = page.getByRole("region", { name: "¿Nos ayudas a mejorar Gameómetro?" });
    // The featured release brings the stage's art and light; probe once they are rendered.
    await expect(page.getByRole("article", { name: LEAD }).getByRole("heading", { level: 2 })).toBeVisible();
    // The stage's light rises behind the compact header; it must never paint over the choices.
    // Decorative layers ignore the pointer, so make every layer hit-testable for this probe. The
    // CSP refuses an injected stylesheet; CSSOM changes are allowed.
    await page.evaluate(() => {
      for (const element of document.querySelectorAll<HTMLElement | SVGElement>("*")) {
        element.style.setProperty("pointer-events", "auto", "important");
      }
    });
    for (const name of ["Rechazar todo", "Aceptar todo"]) {
      const box = await notice.getByRole("button", { name }).boundingBox();
      if (box === null) throw new Error(`${name} has no box`);
      const topmost = await page.evaluate(({ x, y }) => document.elementFromPoint(x, y)?.closest("button")?.textContent?.trim() ?? null,
        { x: box.x + box.width / 2, y: box.y + box.height - 2 });
      expect(topmost).toBe(name);
    }
    await page.screenshot({ path: testInfo.outputPath(`home-consent-${width}.png`), clip: { x: 0, y: 0, width, height: 420 } });
  });
}

test("a cold load keeps the home's own loading surface while its reads are pending", async ({ page }) => {
  await page.setViewportSize({ width: 1320, height: 900 });
  await stubHome(page);
  await page.route("**/api/v1/releases?*", () => undefined);
  await page.goto("/");

  await expect(page.getByRole("status")).toHaveText("Cargando Gameómetro…");
  await expect(page.getByRole("heading", { level: 1, name: "Descubre tu próximo juego" })).toBeVisible();
  // Never Destacados's surface, and no preview presents data it has not read.
  await expect(page.getByRole("heading", { name: "Destacados de la semana", level: 1 })).toHaveCount(0);
  await expect(page.getByRole("article")).toHaveCount(0);
});

test("sign-in destination waits through the home loading surface and first-run welcome", async ({ page }) => {
  await stubHome(page, { session: { authenticated: true, csrfToken: "csrf", capabilities: [] } });
  let configured = false;
  const preferencesReady = Promise.withResolvers<undefined>();
  await page.route("**/api/v1/me/platform-preferences", async (route) => {
    if (route.request().method() === "PUT") configured = true;
    await preferencesReady.promise;
    await route.fulfill({ json: { configured, platforms: [] } });
  });
  await page.goto("/");

  await expect(page.getByRole("status").filter({ hasText: "Cargando Gameómetro…" })).toBeAttached();
  let entered = false;
  const destination = reachHomeAfterSignIn(page, new URL(page.url()).origin).then(() => { entered = true; });
  try {
    // Keep the first read pending through a rendered loading frame: its title cannot finish sign-in.
    await page.evaluate(() => new Promise<void>(resolve => requestAnimationFrame(() => requestAnimationFrame(() => resolve()))));
    expect(entered).toBe(false);
  } finally {
    preferencesReady.resolve(undefined);
  }
  await destination;

  expect(configured).toBe(true);
  await expect(page.getByRole("region", { name: "Tu criterio. Tu historia." })).toBeVisible();
  // A later sign-in on a configured account returns directly, without a welcome choice.
  await page.reload();
  await reachHomeAfterSignIn(page, new URL(page.url()).origin);
});

test("keyboard reaches the featured release, chooses a calendar day and reaches both TOPómetro podiums", async ({ page }) => {
  await page.setViewportSize({ width: 1320, height: 900 });
  await page.emulateMedia({ reducedMotion: "reduce" });
  const requests = await stubHome(page);
  await page.goto("/");

  const primary = page.getByRole("link", { name: LEAD, exact: true });
  await primary.focus();
  await expect(page.getByRole("article", { name: LEAD })).toHaveCSS("outline-style", "solid");

  const releases = page.getByRole("region", { name: "Lanzamientos" });
  const platform = releases.getByRole("button", { name: "Plataforma Todas" });
  await platform.focus();
  await page.keyboard.press("Enter");
  await expect(releases.getByRole("button", { name: "Mis plataformas" })).toBeDisabled();
  await page.keyboard.press("Escape");
  await expect(platform).toBeFocused();
  const reads = () => requests.filter(path => path.startsWith("/api/v1/releases?"));
  const initial = reads();
  const day = releases.getByRole("button", { name: /The Wolf Among/ });
  await day.focus();
  await expect(day).toHaveCSS("outline-style", "solid");
  await page.keyboard.press("Enter");
  await expect(day).toHaveAttribute("aria-pressed", "true");
  await expect(releases.getByRole("heading", { name: /The Wolf Among/ })).toBeVisible();
  await expect(page).toHaveURL(/\?juego=wolf$/);
  await releases.getByRole("button", { name: "Juego anterior" }).click();
  await expect(releases.getByRole("heading", { name: LEAD })).toBeVisible();
  expect(reads()).toEqual(initial);

  const topometro = page.getByRole("region", { name: "TOPómetro" });
  await topometro.getByRole("link", { name: "Ver TOPómetro de Comunidad Gameómetro" }).focus();
  await expect(topometro.getByRole("list", { name: "Podio de Comunidad Gameómetro" })).toBeVisible();
  await expect(topometro.getByText("1 puntuación").first()).toBeVisible();

  // A game opened from the home names the home as its way back.
  await topometro.getByRole("list", { name: "Podio de Jugadores IGDB" }).getByRole("link", { name: "Puesto 1: The Witcher 3: Wild Hunt" }).focus();
  await expect(page.locator(".home-rank").first()).toBeVisible();
});

test("phone swipes across releases, filters platforms and switches podiums", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await stubHome(page);
  await page.goto("/");
  await page.getByRole("button", { name: "Rechazar todo" }).click();
  const hero = page.getByRole("article", { name: LEAD });
  await hero.dispatchEvent("touchstart", { touches: [{ identifier: 1, clientX: 285, clientY: 190 }] });
  await hero.dispatchEvent("touchend", { changedTouches: [{ identifier: 1, clientX: 60, clientY: 200 }] });
  await expect(page.getByRole("article", { name: /The Wolf Among/ })).toBeVisible();
  await expect(page.getByRole("list", { name: "Fechas de lanzamiento" }).getByRole("button")).toHaveCount(7);
  const platform = page.getByRole("button", { name: "Plataforma Todas" });
  await platform.click();
  await expect(platform).toHaveAttribute("aria-expanded", "true");
  const releases = page.getByRole("region", { name: "Lanzamientos" });
  await releases.getByRole("link", { name: "PlayStation 5", exact: true }).click();
  await expect(page.getByRole("button", { name: "Plataforma PlayStation 5" })).toHaveAttribute("aria-expanded", "false");
  await expect(page.getByRole("link", { name: "Ver todos los lanzamientos" })).toHaveCount(0);
  const recent = page.getByRole("region", { name: "Recién llegados" });
  const calendar = recent.getByRole("link", { name: "Ver calendario" });
  await expect(calendar).toHaveAttribute("href", "/lanzamientos/calendario?platformIds=" + PS5.platformId);
  await expect(recent.getByRole("link", { name: "Ori", exact: true })).toBeVisible();
  expect(await pageFits(page)).toBe(true);

  const topometro = page.getByRole("region", { name: "TOPómetro" });
  const igdb = topometro.getByRole("button", { name: "Jugadores IGDB" });
  const community = topometro.getByRole("button", { name: "Comunidad Gameómetro" });
  await expect(igdb).toHaveAttribute("aria-pressed", "true");
  await expect(topometro.getByRole("list", { name: "Podio de Jugadores IGDB" })).toBeVisible();
  await community.focus();
  await page.keyboard.press("Space");
  await expect(community).toHaveAttribute("aria-pressed", "true");
  await expect(topometro.getByRole("list", { name: "Podio de Comunidad Gameómetro" })).toBeVisible();
  await expect(topometro.getByRole("list", { name: "Podio de Jugadores IGDB" })).toBeHidden();
  await expect(topometro.getByRole("link", { name: "Ver TOPómetro", exact: true })).toHaveAttribute("href", "/topometro?source=gameometro");
});

test("the artwork and open space in the hero link to the game", async ({ page }) => {
  await stubHome(page);
  await page.goto("/");
  const lead = page.getByRole("article", { name: LEAD });
  await expect(lead).toBeVisible();
  // Even a release with both community and external scores keeps the upcoming strip score-free.
  const discovery = page.getByRole("region", { name: "Lanzamientos", exact: true });
  await expect(discovery.getByRole("list", { name: /^Puntuaciones de / })).toHaveCount(0);
  const art = await lead.locator(".home-feature-art").boundingBox();
  expect(art).not.toBeNull();
  if (art === null) return;
  await page.mouse.click(art.x + art.width - 25, art.y + art.height / 2);
  await expect(page).toHaveURL(/\/games\/lead\/lead$/);
});

test("nothing moves under reduced motion and only one entrance runs otherwise", async ({ page }) => {
  await page.setViewportSize({ width: 1320, height: 900 });
  await stubHome(page);
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/");
  await expect(page.getByRole("article", { name: LEAD })).toBeVisible();
  expect(await page.evaluate(() => document.getAnimations().length)).toBe(0);

  await page.emulateMedia({ reducedMotion: "no-preference" });
  await page.reload();
  await expect(page.getByRole("article", { name: LEAD })).toBeVisible();
  // The entrance is finite: no decorative layer animates perpetually (#209).
  const perpetual = await page.evaluate(() => document.getAnimations()
    .filter((animation) => !(animation.effect?.target instanceof Element && animation.effect.target.classList.contains("skeleton")))
    .filter((animation) => animation.effect?.getComputedTiming().iterations === Infinity).length);
  expect(perpetual).toBe(0);
});

test("one failed preview leaves the rest of the home usable, also in forced colours", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.emulateMedia({ reducedMotion: "reduce" });
  await stubHome(page, { failFeatured: true });
  await page.goto("/");

  const alert = page.getByRole("region", { name: "Lanzamientos" }).getByRole("alert");
  await expect(alert).toContainText("Los lanzamientos se han tomado un respiro");
  await expect(alert).toContainText("home-featured");
  await expect(page.getByRole("list", { name: "Podio de Jugadores IGDB" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Ver calendario" })).toBeVisible();
  // As in the other journeys, measure normal-palette contrast before testing forced colours.
  expect((await analyzeAccessibility(page)).violations).toEqual([]);

  await page.emulateMedia({ reducedMotion: "reduce", forcedColors: "active" });
  expect(await pageFits(page)).toBe(true);
  expect(await clipped(page)).toEqual([]);
});

/** How many distinct columns a set of elements occupies, by their rounded left edges. */
const columns = (locator: ReturnType<Page["locator"]>) =>
  locator.evaluateAll((elements) => new Set(elements.map((element) => Math.round(element.getBoundingClientRect().left))).size);

test("a signed-in player gets their own activity and no sign-in invitation", async ({ page }) => {
  await page.setViewportSize({ width: 1320, height: 900 });
  await page.emulateMedia({ reducedMotion: "reduce" });
  const requests = await stubHome(page, { session: { authenticated: true, csrfToken: "csrf", capabilities: [] } });
  await page.goto("/");

  const personal = page.getByRole("region", { name: "Tu criterio. Tu historia." });
  const tally = personal.getByRole("list", { name: "Tu actividad en cifras" }).getByRole("link");
  await expect(tally).toHaveText(["312 Puntuados", "2 Jugando", "128 Completados", "17 Deseados"]);
  await expect(personal.getByRole("link", { name: /^Ver tus estadísticas/ })).toHaveAttribute("href", "/mis-puntuaciones/estadisticas");
  const shelves = personal.getByRole("region");
  await expect(shelves).toHaveCount(2);
  const playingNow = personal.getByRole("region", { name: "Jugando ahora" });
  await expect(playingNow.getByRole("link", { name: "Hades II", exact: true })).toHaveAttribute("href", "/games/hades-ii/hades-ii");
  await expect(playingNow).toContainText("Desde el 12 de noviembre de 2026");
  const awaited = personal.getByRole("region", { name: "Lo que más esperas" });
  await expect(awaited.getByRole("listitem")).toHaveCount(3);
  await expect(awaited.getByRole("link", { name: /^Puesto 1\.\s*Grand Theft Auto VI$/ })).toBeVisible();
  await expect(awaited).toContainText("Fecha por confirmar");
  await expect(personal.getByRole("link", { name: "Crear cuenta" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: `La quiero: ${LEAD}` }))
    .toHaveAttribute("aria-pressed", "false");

  await expect(page.getByRole("button", { name: "Añadir Ori a Mis juegos" })).not.toHaveAttribute("aria-disabled", "true");
  // Three bounded first pages, the shared inbox, the header avatar and both batches of card actions.
  const personalReads = requests
    .map((path) => new URL(path, "https://gameometro.test"))
    .filter((url) => url.pathname.startsWith("/api/v1/me/") && url.pathname !== "/api/v1/me/platform-preferences");
  expect(personalReads.map((url) => url.pathname + url.search).filter((read) => !read.startsWith("/api/v1/me/wishlist/status")).sort())
    .toEqual([
      stateRead,
      "/api/v1/me/library?state=playing&page=1&pageSize=3",
      "/api/v1/me/notifications",
      "/api/v1/me/public-profile",
      "/api/v1/me/ratings?page=1&pageSize=1",
      "/api/v1/me/wishlist?page=1&pageSize=3",
    ]);
  const status = personalReads.find((url) => url.pathname === "/api/v1/me/wishlist/status");
  expect(status?.searchParams.getAll("gameIds")).toEqual(rolling.items.map((item) => item.gameId));
  expect((await analyzeAccessibility(page)).violations).toEqual([]);

  // Figures four in a row and two by two on phones; shelves side by side from tablet width.
  for (const [width, figures, shelfColumns] of [[1320, 4, 2], [834, 4, 2], [390, 2, 1], [320, 2, 1]] as const) {
    await page.setViewportSize({ width, height: 900 });
    expect(await columns(tally)).toBe(figures);
    expect(await columns(shelves)).toBe(shelfColumns);
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    await personal.screenshot({ path: test.info().outputPath(`home-personal-${width}.png`) });
  }
});

test("a signed-in player whose activity cannot be read keeps every personal page and can retry", async ({ page }) => {
  await page.setViewportSize({ width: 834, height: 900 });
  await page.emulateMedia({ reducedMotion: "reduce" });
  await stubHome(page, { session: { authenticated: true, csrfToken: "csrf", capabilities: [] } });
  let available = false;
  await page.route(apiPath("/api/v1/me/library"), (route) =>
    available
      ? route.fulfill({ json: library })
      : route.fulfill({ status: 500, json: { code: "INTERNAL_ERROR", correlationId: "home-library" } }));
  await page.goto("/");

  const personal = page.getByRole("region", { name: "Tu criterio. Tu historia." });
  await expect(personal.getByRole("alert")).toContainText("No se pudo cargar tu actividad");
  // The four pages of the account menu's Tu actividad: two columns from tablet width, one on phones.
  const tiles = personal.getByRole("list", { name: "Tu espacio en Gameómetro" }).getByRole("link");
  await expect(tiles).toHaveCount(4);
  expect(await columns(tiles)).toBe(2);
  expect((await analyzeAccessibility(page)).violations).toEqual([]);
  await page.setViewportSize({ width: 390, height: 900 });
  expect(await columns(tiles)).toBe(1);
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);

  available = true;
  await personal.getByRole("button", { name: "Reintentar" }).click();
  await expect(personal.getByRole("list", { name: "Tu actividad en cifras" })).toBeVisible();
  await expect(tiles).toHaveCount(0);
});
