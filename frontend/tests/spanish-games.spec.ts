import { expect, test, type Page } from "@playwright/test";

import { analyzeAccessibility } from "./fixtures/accessibility";
import { cdn, featuredItem, featuredReleases, landscapeMedia, releasePage } from "./fixtures/releases";

const PS5 = "10000000-0000-4000-8000-000000000001";
const directory = [
  { platformId: PS5, name: "PlayStation 5" },
  { platformId: "10000000-0000-4000-8000-000000000003", name: "Windows PC" },
];
const genres = [{ genreId: "adventure", name: "Aventura" }, { genreId: "role-playing-rpg", name: "Rol (RPG)" }];
const cover = { kind: "fallback", url: "/assets/covers/fallback.svg", alternativeText: "Portada oficial no disponible", attribution: null };

const views = [
  { label: "Destacados", path: "/videojuegos-espanoles", title: /^Videojuegos españoles de \d{4}$/ },
  { label: "Próximos", path: "/videojuegos-espanoles/proximos", title: "Próximos videojuegos españoles" },
  { label: "Lanzamientos", path: "/videojuegos-espanoles/lanzamientos", title: "Lanzamientos de videojuegos españoles" },
  { label: "Catálogo", path: "/videojuegos-espanoles/catalogo", title: "Catálogo de videojuegos españoles" },
  { label: "TOPómetro", path: "/videojuegos-espanoles/topometro", title: "Mejores videojuegos españoles" },
] as const;

function listed(index: number) {
  return {
    gameId: `game-${index}`,
    slug: `game-${index}`,
    canonicalTitle: index % 4 === 1 ? `Una aventura española con un título muy largo número ${index}` : `Juego ${index}`,
    primaryCover: cover,
    genres,
    platformRelease: {
      platform: directory[0],
      region: { regionId: "world", name: "Mundial" },
      releaseDate: { precision: "month", value: "2027-02" },
      status: "scheduled",
    },
  };
}

function igdbScore(index: number) {
  return {
    source: "igdb", kind: "player", value: 9 - index * 0.1, scale: 10, count: 1100 * index,
    attribution: { label: "Jugadores IGDB", sourceUrl: `https://www.igdb.com/games/game-${index}` },
    observedAt: "2026-10-20T08:00:00Z",
  };
}

/** Serves every read of the section and records it; `empty` answers as a scope without games. */
async function stubSection(page: Page, { empty = false } = {}) {
  const requested: URL[] = [];
  const numbers = empty ? [] : Array.from({ length: 12 }, (_, index) => index + 1);
  const pageOf = (size: number) => ({ number: 1, size, totalItems: numbers.length, totalPages: empty ? 0 : 1 });
  await page.route("https://images.igdb.com/**", (route) => route.fulfill({
    contentType: "image/svg+xml",
    body: "<svg xmlns='http://www.w3.org/2000/svg' width='1920' height='1080'><rect width='100%' height='100%' fill='#5d7f90'/></svg>",
  }));
  await page.route("**/api/v1/**", (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.replace("/api/v1", "");
    if (url.searchParams.has("spanishOnly")) requested.push(url);
    switch (path) {
      case "/session": return route.fulfill({ json: { authenticated: false } });
      case "/web-analytics": return route.fulfill({ json: {} });
      case "/platforms": return route.fulfill({ json: { items: directory, genres } });
      case "/featured-releases/current-year":
      case "/featured-releases": {
        const month = url.searchParams.get("month") ?? "2026-08";
        const items = [
          featuredItem(1, "Una aventura española extraordinariamente larga", { precision: "day", value: "2026-08-20" }, undefined, landscapeMedia("artwork", "arlead", "Una aventura")),
          ...[2, 3, 4, 5, 6].map((number) => featuredItem(number, `Destacado ${number}`, { precision: "month", value: "2026-08" }, undefined, landscapeMedia("artwork", `ar${number}`, `Destacado ${number}`))),
        ];
        const selection = empty ? { status: "no_qualifying_releases" as const } : featuredReleases().selection;
        const body = featuredReleases({ month, window: { from: `${month}-01`, to: `${month}-28` }, items: empty ? [] : items, selection });
        return route.fulfill({
          json: path.endsWith("current-year")
            ? { evaluatedOn: "2026-08-13", window: { from: "2026-01-01", to: "2026-12-31" }, selection, items: body.items }
            : body,
        });
      }
      case "/platform-upcoming-highlights": return route.fulfill({ json: {
        platforms: [], evaluatedOn: "2026-08-13", window: { from: "2026-08-13", to: "2027-02-12" },
        selection: empty ? { status: "no_qualifying_releases" } : { status: "ranked", popularityFreshness: "fresh", popularityObservedAt: "2026-08-12T05:00:00Z" },
        items: numbers.slice(0, 10).map((index) => ({
          ...listed(index), position: index,
          featuredImage: { ...cover, presentation: "fill", url: "/assets/featured/fallback.svg", compactUrl: "/assets/featured/fallback.svg" },
        })),
      } });
      case "/releases": return route.fulfill({ json: releasePage({
        window: { from: url.searchParams.get("from") ?? "", to: url.searchParams.get("to") ?? "" },
        ...(empty ? { items: [], page: pageOf(24) } : {}),
      }) });
      case "/platform-games": return route.fulfill({ json: {
        platforms: [], availableFilters: { genres, earliestYear: 1992, latestYear: 2027 },
        items: numbers.map(listed), page: pageOf(24),
      } });
      case "/game-rankings": return route.fulfill({ json: {
        source: "igdb_players", minimumRatings: 50, page: pageOf(20),
        items: numbers.map((index) => ({
          ...listed(index), position: index, score: igdbScore(index),
          releaseSummary: { platforms: directory, totalPlatforms: 2, earliestKnownYear: 2018, latestKnownYear: 2023 },
        })),
      } });
      default: return route.fulfill({ status: 404, json: {} });
    }
  });
  return requested;
}

async function expectNoOverflow(page: Page) {
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
}

for (const width of [1320, 834, 390, 320]) {
  for (const view of views) {
    test(`${view.label} is accessible, complete and fits ${width}px`, async ({ page }, testInfo) => {
      const requested = await stubSection(page);
      await page.setViewportSize({ width, height: 900 });
      await page.goto(view.path);

      await expect(page.getByRole("heading", { level: 1, name: view.title })).toBeVisible();
      await expect(page.getByRole("main").getByRole("link", { name: /aventura española|Pragmata/ }).first()).toBeVisible();
      const navigation = page.getByRole("navigation", { name: "Videojuegos españoles", exact: true });
      await expect(navigation.getByRole("link")).toHaveText(views.map(({ label }) => label));
      const current = navigation.locator("[aria-current=page]");
      await expect(current).toHaveText(view.label);
      // The open view is always in sight, even when the row scrolls on a phone.
      await expect(current).toBeInViewport({ ratio: 1 });
      for (const link of await navigation.getByRole("link").all()) {
        expect(Math.round((await link.boundingBox())?.height ?? 0)).toBeGreaterThanOrEqual(44);
      }
      expect(requested.length).toBeGreaterThan(0);
      expect(requested.every((url) => url.searchParams.get("spanishOnly") === "true")).toBe(true);

      await expectNoOverflow(page);
      expect((await analyzeAccessibility(page)).violations).toEqual([]);
      await page.screenshot({ path: testInfo.outputPath(`${view.label}-${width}.png`), fullPage: true });

      const criteria = page.getByText("¿Qué es un videojuego español para Gameómetro?");
      await criteria.focus();
      await page.keyboard.press("Enter");
      await expect(page.getByText(/al menos un estudio de España/)).toBeVisible();
      await expectNoOverflow(page);
      expect((await analyzeAccessibility(page)).violations).toEqual([]);
    });
  }
}

test("the five views are reached by keyboard from the header and each keeps its own address", async ({ page }) => {
  await stubSection(page);
  await page.setViewportSize({ width: 1320, height: 900 });
  await page.goto("/videojuegos-espanoles?month=2026-06&genreId=adventure");
  await expect(page.getByRole("heading", { level: 1, name: "Videojuegos españoles de junio de 2026" })).toBeVisible();

  const header = page.getByRole("navigation", { name: "Principal" });
  const trigger = page.getByRole("button", { name: "Menú" });
  await trigger.focus();
  await page.keyboard.press("Enter");
  await expect(header.getByRole("heading", { name: "Videojuegos españoles" })).toHaveAttribute("aria-current", "true");
  await expect(header.getByRole("list", { name: "Videojuegos españoles" }).getByRole("link")).toHaveCount(5);
  await header.getByRole("link", { name: "Ver todas las plataformas" }).focus();
  await page.keyboard.press("Tab");
  await expect(header.getByRole("link", { name: "Destacados de videojuegos españoles" })).toBeFocused();
  await page.keyboard.press("Tab");
  await page.keyboard.press("Enter");
  await expect(page).toHaveURL("/videojuegos-espanoles/proximos");
  await expect(page).toHaveTitle("Próximos videojuegos españoles · Gameómetro");

  const navigation = page.getByRole("navigation", { name: "Videojuegos españoles", exact: true });
  await navigation.getByRole("link", { name: "TOPómetro" }).focus();
  await page.keyboard.press("Enter");
  await expect(page).toHaveURL("/videojuegos-espanoles/topometro");
  // Back restores the exact month and genre the visitor left.
  await page.goBack();
  await page.goBack();
  await expect(page).toHaveURL("/videojuegos-espanoles?month=2026-06&genreId=adventure");
  await expect(page.getByRole("combobox", { name: /Género/ })).toContainText("Aventura");
});

test("Lanzamientos combines month, year, platform and genre in one shareable address", async ({ page }) => {
  const requested = await stubSection(page);
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/videojuegos-espanoles/lanzamientos?month=2026-08");
  const periods = page.getByRole("navigation", { name: "Mes y año de los lanzamientos" });
  await expect(periods.getByRole("link", { name: "Agosto 2026" })).toBeInViewport();
  await periods.getByRole("link", { name: "Mes siguiente: Septiembre 2026" }).click();
  await expect(page).toHaveURL("/videojuegos-espanoles/lanzamientos?month=2026-09");

  await page.goto("/videojuegos-espanoles/lanzamientos?year=1998&genreId=adventure&platformIds=windows-pc");
  await expect(periods.getByRole("link", { name: "Todo 1998" })).toHaveAttribute("aria-current", "true");
  await expect.poll(() => requested.filter((url) => url.pathname.endsWith("/releases")).at(-1)?.search ?? "")
    .toContain("from=1998-01-01&to=1998-12-31");
  const last = requested.filter((url) => url.pathname.endsWith("/releases")).at(-1);
  expect(last?.searchParams.get("genreId")).toBe("adventure");
  expect(last?.searchParams.getAll("platformIds")).toEqual(["windows-pc"]);
  await expectNoOverflow(page);
});

for (const width of [1320, 320]) {
  test(`every view explains an empty scope at ${width}px`, async ({ page }) => {
    await stubSection(page, { empty: true });
    await page.setViewportSize({ width, height: 900 });
    for (const view of views) {
      await page.goto(view.path);
      await expect(page.getByRole("heading", { level: 1, name: view.title })).toBeVisible();
      await expect(page.getByRole("main")).toContainText(/español/);
      await expect(page.getByRole("main").getByRole("link", { name: /Juego \d/ })).toHaveCount(0);
      await expectNoOverflow(page);
      expect((await analyzeAccessibility(page)).violations).toEqual([]);
    }
  });
}

test("the covers and art of the first view use the provider's sized images", async ({ page }) => {
  await stubSection(page);
  const art = page.waitForRequest(cdn("t_1080p", "arlead"));
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/videojuegos-espanoles");
  await art;
});
