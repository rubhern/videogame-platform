import { expect, test, type Locator, type Page } from "@playwright/test";

import { analyzeAccessibility } from "./fixtures/accessibility";

type Source = "igdb_players" | "gameometro_community";

const TITLES = [
  "The Legend of Zelda: Tears of the Kingdom",
  "Hades",
  "Persona 5 Royal",
  "Metaphor: ReFantazio",
  "Outer Wilds",
];
const TOTAL = 45;

/** A fixture ranking: 45 games, long titles, one-vote and thousands-of-votes samples. */
function rankingPage(source: Source, page: number, size: number) {
  const first = (page - 1) * size + 1;
  const items = [];
  for (let position = first; position < first + size && position <= TOTAL; position++) {
    const value = Math.round((9.8 - position * 0.12) * 10) / 10;
    const count = position % 4 === 1 ? 1 : 1234 * position;
    items.push({
      position,
      gameId: `game-${position}`,
      slug: `game-${position}`,
      canonicalTitle: `${TITLES[position % TITLES.length]} ${position}`,
      primaryCover: {
        kind: "fallback",
        url: "/assets/covers/fallback.svg",
        alternativeText: "Portada oficial no disponible",
        attribution: null,
      },
      genres: [{ genreId: "rpg", name: "Rol" }, { genreId: "adventure", name: "Aventura" }],
      releaseSummary: {
        platforms: [
          { platformId: "10000000-0000-4000-8000-000000000001", name: "PlayStation 5" },
          { platformId: "10000000-0000-4000-8000-000000000003", name: "Windows PC" },
          { platformId: "10000000-0000-4000-8000-000000000004", name: "Xbox Series X|S" },
        ],
        totalPlatforms: 5,
        earliestKnownYear: 2017,
        latestKnownYear: 2023,
      },
      score: source === "igdb_players"
        ? {
          source: "igdb", kind: "player", value, scale: 10, count,
          attribution: { label: "Jugadores IGDB", sourceUrl: `https://www.igdb.com/games/game-${position}` },
          observedAt: "2026-10-20T08:00:00Z",
        }
        : { source: "gameometro", kind: "community", value: Math.max(1, value - 1), scale: 10, count },
    });
  }
  return {
    source,
    minimumRatings: source === "igdb_players" ? 50 : 1,
    items,
    page: { number: page, size, totalItems: TOTAL, totalPages: Math.ceil(TOTAL / size) },
  };
}

async function stubRanking(page: Page) {
  const requested: string[] = [];
  await page.route("**/api/v1/platforms", route => route.fulfill({ json: {
    items: [], genres: [{ genreId: "racing", name: "Carreras" }, { genreId: "indie", name: "Indie" }],
  } }));
  await page.route("**/api/v1/session", route => route.fulfill({ json: { authenticated: false } }));
  await page.route("**/api/v1/game-rankings?*", route => {
    const params = new URL(route.request().url()).searchParams;
    const source = (params.get("source") ?? "igdb_players") as Source;
    requested.push(`${source}:${params.get("page")}`);
    return route.fulfill({ json: rankingPage(source, Number(params.get("page")), Number(params.get("pageSize"))) });
  });
  return requested;
}

test("uses the TOPómetro hearts without opening the game", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await stubRanking(page);
  await page.route("**/api/v1/session", (route) => route.fulfill({
    json: { authenticated: true, csrfToken: "wishlist-proof" },
  }));
  await page.route("**/api/v1/me/wishlist/status?*", (route) => route.fulfill({ json: { gameIds: [] } }));
  await page.route("**/api/v1/me/ratings?*", (route) => route.fulfill({ json: { items: [] } }));
  const commands: string[] = [];
  await page.route("**/api/v1/me/wishlist/games/*", async (route) => {
    expect(route.request().method()).toBe("PUT");
    expect(route.request().headers()["x-csrf-token"]).toBe("wishlist-proof");
    commands.push(new URL(route.request().url()).pathname.split("/").at(-1) ?? "");
    await route.fulfill({ status: 204 });
  });

  await page.goto("/topometro");
  const podium = page.getByRole("button", { name: "La quiero: Hades 1", exact: true });
  const row = page.getByRole("button", { name: "La quiero: Outer Wilds 4", exact: true });
  await expect(row).toHaveAttribute("aria-pressed", "false");
  await expect(row).toHaveCSS("border-top-width", "0px");
  await row.click();
  await expect(row).toHaveAttribute("aria-pressed", "true");

  await expect(podium).toHaveAttribute("aria-pressed", "false");
  await podium.click();
  await expect(podium).toHaveAttribute("aria-pressed", "true");
  await expect(page).toHaveURL(/\/topometro$/);
  expect(commands).toEqual(["game-4", "game-1"]);
});

for (const width of [320, 390, 619, 620, 834, 1320]) {
  test(`podium, ledger and header reflow without overflow at ${width}px`, async ({ page }, testInfo) => {
    await page.setViewportSize({ width, height: 900 });
    await stubRanking(page);
    await page.goto("/topometro");

    await expect(page).toHaveTitle("TOPómetro · Gameómetro");
    const podium = page.getByRole("list", { name: "Podio" });
    await expect(podium.locator(":scope > li")).toHaveCount(3);
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.evaluate(() => document.fonts.ready);
    const covers = podium.locator(".cover-figure");
    const boxes = await covers.evaluateAll(items => items.map(item => item.getBoundingClientRect()));
    const [first, second, third] = boxes;
    if (!first || !second || !third) throw new Error("The podium lost a place");
    // The winner stands between its followers and is the widest place.
    expect(second.x).toBeLessThan(first.x);
    expect(first.x).toBeLessThan(third.x);
    expect(first.width).toBeGreaterThan(second.width);
    expect(first.y).toBeLessThan(second.y);
    expect(second.y).toBeLessThan(third.y);
    const steps = await podium.locator(".podium-step").evaluateAll(items =>
      items.map(item => Math.round(item.getBoundingClientRect().bottom)));
    expect(new Set(steps).size).toBe(1);
    if (width < 620) {
      const records = await podium.locator(".podium-record").evaluateAll(items =>
        items.map(item => item.getBoundingClientRect()));
      const stage = await podium.boundingBox();
      expect(Math.round(records[0]?.y ?? 0)).toBe(steps[0]);
      for (const [index, record] of records.entries()) {
        expect(record.width).toBe(stage?.width);
        expect(record.y).toBeGreaterThanOrEqual(records[index - 1]?.bottom ?? 0);
      }
      await expect(podium.locator(".podium-rank")).toHaveText(["1", "2", "3"]);
    } else {
      await expect(podium.locator(".podium-rank")).toHaveCount(0);
      await expect(podium.locator(".platform-marks")).toHaveCount(3);
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    // Each record fits its column on desktop or its full row on a phone.
    const spills = await podium.locator(".podium-record").evaluateAll(items => items.flatMap(item => {
      const box = item.getBoundingClientRect();
      return [...item.querySelectorAll(".ranking-reading, .podium-title, .platform-marks, .quick-rate-stamp")]
        .map(child => child.getBoundingClientRect())
        .filter(child => child.left < box.left - 1 || child.right > box.right + 1);
    }));
    expect(spills).toEqual([]);
    // TOPómetro is the current page inside Lo mejor: in the Menú sheet on phones (#358), in its
    // own dropdown from tablet width.
    await page.getByRole("button", { name: width < 720 ? "Menú" : "Lo mejor" }).click();
    await expect(page.getByRole("navigation", { name: "Principal" }).getByRole("link", { name: "TOPómetro", exact: true }))
      .toHaveAttribute("aria-current", "page");
    await page.keyboard.press("Escape");
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
    await page.screenshot({ path: testInfo.outputPath(`topometro-${width}.png`), fullPage: true });
  });
}

for (const width of [382, 1320]) {
  test(`a long second title never displaces a podium cover at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await page.emulateMedia({ reducedMotion: "reduce" });
    await stubRanking(page);
    await page.route("**/api/v1/games/game-2", route => route.fulfill({ status: 404, json: { code: "GAME_NOT_FOUND" } }));
    await page.goto("/topometro");
    const podium = page.getByRole("list", { name: "Podio" });
    const covers = podium.locator(".cover-figure");
    await expect(covers).toHaveCount(3);
    await page.evaluate(() => document.fonts.ready);
    const positions = () => covers.evaluateAll(items => items.map(item => item.getBoundingClientRect().y));
    const before = await positions();
    const title = podium.locator(".podium-title a").nth(1);
    await title.evaluate(link => {
      link.append(" Zero Escape: Virtue’s Last Reward".repeat(4));
    });
    expect(await positions()).toEqual(before);
    // On wide screens the title link stretches over the cover. Click where the visitor does.
    const cover = covers.nth(1);
    await cover.scrollIntoViewIfNeeded();
    const box = await cover.boundingBox();
    if (!box) throw new Error("Missing cover");
    await page.mouse.click(box.x + box.width / 2, box.y + box.height / 2);
    await expect(page).toHaveURL(/\/games\/game-2\/game-2$/);
  });
}

test("mobile podium opens only the requested platform list and reuses the loaded game", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await stubRanking(page);
  const reads: string[] = [];
  await page.route("**/api/v1/games/*", route => {
    reads.push(new URL(route.request().url()).pathname);
    const platforms = ["PlayStation 5", "Windows PC", "Xbox Series X|S", "Linux", "Nintendo Switch"];
    return route.fulfill({ json: {
      releases: [...platforms, "Linux"].map(name => ({ platform: { platformId: name, name } })),
    } });
  });
  await page.goto("/topometro");
  const button = page.getByRole("button", { name: "5 plataformas de Hades 1" });
  await expect(button).toHaveAttribute("aria-expanded", "false");
  expect(reads).toEqual([]);
  await button.click();
  const names = page.getByText("PlayStation 5 · Windows PC · Xbox Series X|S · Linux · Nintendo Switch");
  await expect(names).toBeVisible();
  await button.press("Enter");
  await expect(names).toBeHidden();
  await button.press("Space");
  await expect(names).toBeVisible();
  expect(reads).toEqual(["/api/v1/games/game-1"]);
});

for (const places of [1, 2]) {
  test(`mobile podium with ${places} ranked games shows known platforms without a game request`, async ({ page }) => {
    await page.setViewportSize({ width: 320, height: 800 });
    await page.emulateMedia({ reducedMotion: "reduce" });
    await stubRanking(page);
    const fixture = rankingPage("igdb_players", 1, places);
    for (const item of fixture.items) item.releaseSummary.totalPlatforms = item.releaseSummary.platforms.length;
    await page.route("**/api/v1/game-rankings?*", route => route.fulfill({ json: {
      ...fixture, page: { number: 1, size: 20, totalItems: places, totalPages: 1 },
    } }));
    const reads: string[] = [];
    page.on("request", request => {
      if (request.url().includes("/api/v1/games/")) reads.push(request.url());
    });
    await page.goto("/topometro");
    const podium = page.getByRole("list", { name: "Podio" });
    await expect(podium.getByRole("listitem")).toHaveCount(places);
    await expect(podium.locator(".podium-step")).toHaveCount(places);
    await expect(page.getByRole("list", { name: "Clasificación desde el cuarto puesto" })).toHaveCount(0);
    await podium.getByRole("button", { name: "3 plataformas de Hades 1" }).click();
    await expect(podium.getByRole("listitem").first().getByText("PlayStation 5 · Windows PC · Xbox Series X|S")).toBeVisible();
    expect(reads).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(320);
  });
}

test("the mobile platform disclosure keeps known names and can retry a failed lookup", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await stubRanking(page);
  let attempts = 0;
  await page.route("**/api/v1/games/game-1", route => {
    if (++attempts === 1) return route.fulfill({ status: 503, json: { code: "CATALOGUE_NOT_READY" } });
    const names = ["PlayStation 5", "Windows PC", "Xbox Series X|S", "Linux", "Nintendo Switch"];
    return route.fulfill({ json: { releases: names.map(name => ({ platform: { platformId: name, name } })) } });
  });
  await page.goto("/topometro");
  await page.getByRole("button", { name: "5 plataformas de Hades 1" }).click();
  const list = page.locator(".podium-platform-list").first();
  await expect(list).toContainText("No se pudieron cargar todas");
  await expect(list).toContainText("Windows PC");
  await list.getByRole("button", { name: "Reintentar" }).click();
  await expect(list).toContainText("Nintendo Switch");
  await expect(list).not.toContainText("Reintentar");
  expect(attempts).toBe(2);
});

test("loads further places only on request, with keyboard focus on the first new game", async ({ page }) => {
  await page.setViewportSize({ width: 1320, height: 900 });
  const requested = await stubRanking(page);
  await page.goto("/topometro");

  const ledger = page.getByRole("list", { name: "Clasificación desde el cuarto puesto" });
  await expect(ledger.locator(":scope > li")).toHaveCount(17);
  const more = page.getByRole("button", { name: "Cargar más juegos" });
  // Reaching the end of the list never reads a page by itself.
  await more.scrollIntoViewIfNeeded();
  await page.mouse.wheel(0, 4000);
  await expect(more).toContainText("Puestos 21–40");
  expect(requested).toEqual(["igdb_players:1"]);

  await more.focus();
  await page.keyboard.press("Enter");
  await expect(ledger.locator(":scope > li")).toHaveCount(37);
  await expect(page.getByRole("link", { name: "Puesto 21: Hades 21" })).toBeFocused();
  await expect(page.getByRole("status").filter({ hasText: "Mostrando" })).toHaveText("Mostrando 40 de 45 juegos");
  await expect(more).toContainText("Puestos 41–45");

  await more.click();
  await expect(ledger.locator(":scope > li")).toHaveCount(42);
  await expect(page.getByText("Has llegado al final del TOPómetro")).toBeVisible();
  await expect(more).toHaveCount(0);
  expect(requested).toEqual(["igdb_players:1", "igdb_players:2", "igdb_players:3"]);
});

test("switches source through the URL, restarts at the podium and keeps history", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const requested = await stubRanking(page);
  await page.goto("/topometro");
  await expect(page.getByRole("list", { name: "Podio" })).toBeVisible();

  await page.getByRole("link", { name: "Comunidad Gameómetro" }).click();
  await expect(page).toHaveURL(/\/topometro\?source=gameometro$/);
  await expect(page.getByRole("link", { name: "Comunidad Gameómetro" })).toHaveAttribute("aria-current", "true");
  await expect(page.getByRole("list", { name: "Podio" }).getByText("Ardiendo").first()).toBeVisible();
  await expect(page.getByRole("list", { name: "Podio" }).getByRole("link", { name: /Jugadores IGDB/ })).toHaveCount(0);
  await page.goBack();
  await expect(page).toHaveURL(/\/topometro$/);
  await expect(page.getByRole("link", { name: "Jugadores IGDB", exact: true })).toHaveAttribute("aria-current", "true");
  expect(requested).toEqual(["igdb_players:1", "gameometro_community:1"]);
});

test("returns from a game page to the same loaded places and reading position", async ({ page }) => {
  await page.setViewportSize({ width: 1320, height: 900 });
  await stubRanking(page);
  await page.route("**/api/v1/games/game-30", route => route.fulfill({ status: 404, json: { code: "GAME_NOT_FOUND" } }));
  await page.goto("/topometro");
  await page.getByRole("button", { name: "Cargar más juegos" }).click();
  const target = page.getByRole("link", { name: /^Puesto 30: / });
  await target.scrollIntoViewIfNeeded();
  const before = await page.evaluate(() => scrollY);
  await target.click();
  await expect(page).toHaveURL(/\/games\/game-30\/game-30$/);
  await page.getByRole("link", { name: "Volver al TOPómetro" }).click();
  await expect(page).toHaveURL(/\/topometro$/);
  await expect(page.getByRole("link", { name: /^Puesto 30: / })).toBeVisible();
  expect(Math.abs((await page.evaluate(() => scrollY)) - before)).toBeLessThan(80);
});

test("reduced motion keeps the podium still and forced colours keep the places", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce", forcedColors: "active" });
  await page.setViewportSize({ width: 834, height: 1112 });
  await stubRanking(page);
  await page.goto("/topometro");
  await expect(page.getByRole("list", { name: "Podio" })).toBeVisible();
  expect(await page.evaluate(() => document.getAnimations().length)).toBe(0);
  await expect(page.locator(".podium-numeral").first()).toBeVisible();
  await expect(page.locator(".ranking-podium .podium-step").first()).toHaveCSS("border-top-style", "solid");
});

/** A signed-in player who has rated the second game; saves answer as the API would (#574). */
async function stubPlayer(page: Page) {
  const saved = new Map<string, number>([["game-2", 7]]);
  const personal = (gameId: string, value: number) => ({
    gameId, mode: "direct", value, contribution: value, platforms: [],
    createdAt: "2026-11-01T10:00:00Z", updatedAt: "2026-11-01T10:00:00Z", entityTag: `"${gameId}-${value}"`,
  });
  await stubRanking(page);
  await page.route("**/api/v1/session", route => route.fulfill({ json: { authenticated: true, csrfToken: "csrf" } }));
  await page.route("**/api/v1/me/ratings?*", route => {
    const ids = new URL(route.request().url()).searchParams.getAll("gameIds");
    const items = ids.filter(gameId => saved.has(gameId)).map(gameId => ({
      game: {
        gameId, slug: gameId, canonicalTitle: gameId,
        primaryCover: { kind: "fallback", url: "/assets/covers/fallback.svg", alternativeText: "Portada", attribution: null },
      },
      personalRating: personal(gameId, saved.get(gameId) ?? 1),
      genres: [],
      ratingSummary: { status: "unavailable" },
    }));
    return route.fulfill({ json: { items, page: { number: 1, size: ids.length, totalItems: items.length, totalPages: 1 } } });
  });
  await page.route("**/api/v1/me/ratings/*", async route => {
    const gameId = new URL(route.request().url()).pathname.split("/").at(-1) ?? "";
    const { value } = route.request().postDataJSON() as { value: number };
    saved.set(gameId, value);
    return route.fulfill({
      json: {
        personalRating: personal(gameId, value),
        ratingStatistics: { status: "available", mean: value, count: 1, distribution: {}, platforms: [] },
      },
    });
  });
}

/** The dialog fits the screen and the page never scrolls sideways; phones rest it on the bottom edge. */
async function expectFits(page: Page, dialog: Locator, width: number) {
  const box = await dialog.boundingBox();
  if (box === null) throw new Error("The dialog has no box");
  expect(box.x).toBeGreaterThanOrEqual(0);
  expect(box.x + box.width).toBeLessThanOrEqual(width + 0.5);
  if (width < 620) expect(Math.round(box.y + box.height)).toBe(800);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  return box;
}

for (const width of [320, 390, 1320]) {
  test(`scores a game in one press from its stamp at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 800 });
    // Measure the settled card, not its entrance.
    await page.emulateMedia({ reducedMotion: "reduce" });
    await stubPlayer(page);
    await page.goto("/topometro?source=gameometro");

    await expect(page.getByText("Juegos ya lanzados con al menos 1 puntuación de la comunidad.")).toBeVisible();
    await expect(page.getByRole("button", { name: /Tu puntuación de Persona 5 Royal 2: .*7\/10/ })).toBeVisible();
    const stamp = page.getByRole("button", { name: /^Puntuar Hades 1$/ });
    await stamp.click();

    const card = page.getByRole("dialog", { name: "Hades 1" });
    await expect(card).toBeVisible();
    const box = await expectFits(page, card, width);
    if (width >= 620) {
      // Wide up the card stands beside the stamp that opened it, on the same line.
      const anchor = await stamp.boundingBox();
      if (anchor === null) throw new Error("The stamp has no box");
      expect(box.x + box.width).toBeLessThanOrEqual(anchor.x);
      expect(box.y).toBeLessThan(anchor.y + anchor.height / 2);
      expect(box.y + box.height).toBeGreaterThan(anchor.y + anchor.height / 2);
    }
    await expect(card.getByRole("button", { name: "1", exact: true })).toBeFocused();
    expect((await analyzeAccessibility(page)).violations).toEqual([]);

    // One press saves and closes: the stamp holds the score and takes focus back.
    await card.getByRole("button", { name: "9", exact: true }).click();
    await expect(page.getByRole("dialog")).toHaveCount(0);
    await expect(page.getByRole("button", { name: /Tu puntuación de Hades 1: .*9\/10/ })).toBeFocused();
  });

  test(`rates a run of games from the list without leaving it at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 800 });
    await page.emulateMedia({ reducedMotion: "reduce" });
    await stubPlayer(page);
    await page.goto("/topometro?source=gameometro");

    await expect(page.getByRole("button", { name: /Tu puntuación de Persona 5 Royal 2: .*7\/10/ })).toBeVisible();
    await page.getByRole("button", { name: "Puntuar varios" }).click();

    const sheet = page.getByRole("dialog", { name: "Hades 1" });
    await expect(sheet).toBeVisible();
    await expectFits(page, sheet, width);
    await expect(sheet.getByRole("button", { name: "1", exact: true })).toBeFocused();
    expect((await analyzeAccessibility(page)).violations).toEqual([]);

    // One press saves and the sheet stays on the game, its new score in place.
    await sheet.getByRole("button", { name: "9", exact: true }).click();
    await expect(sheet.getByRole("button", { name: "9", exact: true })).toHaveAttribute("aria-pressed", "true");
    await expect(sheet.getByRole("status")).toHaveText("");

    await sheet.getByRole("button", { name: /^Siguiente/ }).click();
    await expect(page.getByRole("dialog", { name: "Persona 5 Royal 2" })).toBeVisible();

    await page.keyboard.press("Escape");
    await expect(page.getByRole("dialog")).toHaveCount(0);
    await expect(page.getByRole("button", { name: /Tu puntuación de Persona 5 Royal 2: .*7\/10/ })).toBeFocused();
    await expect(page.getByRole("button", { name: /Tu puntuación de Hades 1: .*9\/10/ })).toBeVisible();
  });
}

for (const width of [320, 1320]) {
  test(`annual ranking uses the platform picker and stops at ten at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    const filtered: string[][] = [];
    await stubRanking(page);
    await page.route("**/api/v1/platforms", route => route.fulfill({ json: { items: [] } }));
    await page.route("**/api/v1/game-rankings?*currentYear=true*", route => {
      const params = new URL(route.request().url()).searchParams;
      const source = params.get("source") === "gameometro_community" ? "gameometro_community" : "igdb_players";
      const platformIds = params.getAll("platformIds");
      filtered.push(platformIds);
      const fixture = rankingPage(source, 1, 10);
      const items = source === "igdb_players" ? fixture.items : [];
      return route.fulfill({
        json: { ...fixture, year: 2026, items, page: { number: 1, size: 10, totalItems: items.length, totalPages: items.length === 0 ? 0 : 1 } },
      });
    });

    await page.goto("/topometro");
    const trigger = page.getByRole("button", { name: width < 720 ? "Menú" : "Lo mejor" });
    await trigger.click();
    const menu = page.getByRole("navigation", { name: "Principal" });
    await expect(menu.getByRole("link", { name: "TOPómetro", exact: true })).toHaveAttribute("href", "/topometro");
    const annual = menu.getByRole("link", { name: /^Mejores juegos de \d{4}$/ });
    await expect(menu.getByRole("link", { name: "TOPómetro", exact: true })).toHaveCount(1);
    await expect(annual).toHaveAttribute("href", "/topometro/mejores-del-ano");
    await expect(annual).toBeInViewport();
    await annual.focus();
    await page.keyboard.press("Enter");
    await expect(page.getByRole("heading", { name: "Mejores juegos de 2026", level: 1 })).toBeVisible();
    await expect(page.getByRole("list", { name: "Podio" }).locator(":scope > li")).toHaveCount(3);
    await expect(page.getByRole("list", { name: "Clasificación desde el cuarto puesto" }).locator(":scope > li")).toHaveCount(7);
    await expect(page.getByRole("button", { name: "Cargar más juegos" })).toHaveCount(0);
    expect(filtered).toEqual([[]]);

    const platform = page.getByRole("button", { name: "Plataforma Todas" });
    await platform.click();
    await expect(page.getByRole("button", { name: "Todas", exact: true })).toHaveAttribute("aria-pressed", "true");
    // The open panel stays inside the viewport, also when the trigger is narrower than it.
    const panel = page.locator(`[id="${await platform.getAttribute("aria-controls")}"]`);
    const panelBox = await panel.boundingBox();
    expect(panelBox?.x ?? -1).toBeGreaterThanOrEqual(0);
    expect((panelBox?.x ?? 0) + (panelBox?.width ?? Infinity)).toBeLessThanOrEqual(width);
    const featured = page.getByRole("list", { name: "Destacadas" });
    await featured.getByRole("link", { name: "PlayStation 5" }).click();
    await expect(page.getByRole("button", { name: "Plataforma PlayStation 5" })).toBeVisible();
    await expect.poll(() => filtered.at(-1)).toEqual(["10000000-0000-4000-8000-000000000001"]);
    await page.getByRole("link", { name: "Comunidad Gameómetro" }).click();
    await expect(page).toHaveURL(/source=gameometro&plataforma=playstation-5$/);
    await expect(page.getByRole("heading", { name: "Todavía no hay juegos clasificados" })).toBeVisible();
    await page.getByRole("link", { name: "Ver Jugadores IGDB" }).click();
    await page.route("**/api/v1/games/game-1", route => route.fulfill({ status: 404, json: { code: "GAME_NOT_FOUND" } }));
    await page.getByRole("link", { name: /^Puesto 1: / }).click();
    await page.getByRole("link", { name: "Volver a Mejores juegos del año" }).click();
    await expect(page).toHaveURL(/mejores-del-ano\?plataforma=playstation-5$/);
    await expect(page.getByRole("checkbox", { name: "Solo indies" })).toHaveCount(0);
    await trigger.press("Enter");
    const indie = menu.getByRole("link", { name: /^Mejores indies de \d{4}$/ });
    await expect(indie).toHaveAttribute("href", "/topometro/mejores-del-ano?indie=true");
    const request = page.waitForRequest(req => req.url().includes("/game-rankings?") && req.url().includes("indieOnly=true"));
    await indie.press("Enter");
    await request;
    await expect(page.getByRole("heading", { name: "Mejores indies de 2026", level: 1 })).toBeVisible();
    await expect(page.getByRole("checkbox", { name: "Solo indies" })).toHaveCount(0);
    await trigger.press("Enter");
    await expect(indie).toHaveAttribute("aria-current", "page");
    await expect(annual).not.toHaveAttribute("aria-current");
    await page.keyboard.press("Escape");
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
  });
}

test("an open annual ranking reloads at Madrid New Year", async ({ page }) => {
  await page.clock.install({ time: new Date("2026-12-31T22:59:50Z") });
  await page.route("**/api/v1/session", route => route.fulfill({ json: { authenticated: false } }));
  await page.route("**/api/v1/platforms", route => route.fulfill({ json: { items: [] } }));
  let year = 2026;
  await page.route("**/api/v1/game-rankings?*currentYear=true*", route => route.fulfill({
    json: { source: "igdb_players", minimumRatings: 50, year, items: [],
      page: { number: 1, size: 10, totalItems: 0, totalPages: 0 } },
  }));
  await page.goto("/topometro/mejores-del-ano");
  await expect(page.getByRole("heading", { name: "Mejores juegos de 2026", level: 1 })).toBeVisible();

  year = 2027;
  await page.clock.fastForward(11_000);
  await expect(page.getByRole("heading", { name: "Mejores juegos de 2027", level: 1 })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Todavía no hay juegos clasificados" })).toBeVisible();
});

for (const width of [320, 390, 1320]) {
  test(`combines a single genre with ten Madrid years and a platform at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 720 });
    await page.clock.setFixedTime(new Date("2026-10-10T12:00:00Z"));
    await stubRanking(page);
    await page.route("**/api/v1/game-rankings?*year=2020*", route => route.fulfill({ json: {
      ...rankingPage("gameometro_community", 1, 10), year: 2020, minimumRatings: 30,
      page: { number: 1, size: 10, totalItems: 10, totalPages: 1 },
    } }));
    await page.goto("/topometro?source=gameometro");
    const year = page.getByRole("combobox", { name: "Año" });
    const genre = page.getByRole("combobox", { name: "Género" });
    const toggle = page.getByRole("button", { name: /Año y género/ });
    if (width < 720) {
      await expect(toggle).toHaveAttribute("aria-expanded", "false");
      await expect(year).toBeHidden();
      await expect(page.getByRole("list", { name: "Podio" })).toBeInViewport();
      await toggle.press("Enter");
    }
    await year.press("Enter");
    await expect(page.getByRole("option")).toHaveCount(11);
    await expect(page.getByRole("option").last()).toHaveText("2017");
    await year.press("Escape");
    await genre.click();
    await page.getByRole("option", { name: "Carreras" }).click();
    await expect(page).toHaveURL(/genreId=racing/);
    await year.click();
    await page.getByRole("option", { name: "2020" }).click();
    await expect(page.getByRole("heading", { name: "Mejores juegos de 2020" })).toBeVisible();
    await expect(page.getByText("30 puntuaciones", { exact: true })).toBeVisible();
    await page.getByRole("button", { name: "Plataforma Todas" }).click();
    const requested = page.waitForRequest(req => req.url().includes("/game-rankings?") && req.url().includes("platformIds="));
    await page.getByRole("list", { name: "Destacadas" }).getByRole("link", { name: "PlayStation 5" }).click();
    const params = new URL((await requested).url()).searchParams;
    expect(params.getAll("genreId")).toEqual(["racing"]);
    expect(params.get("year")).toBe("2020");
    expect(params.get("source")).toBe("gameometro_community");
    if (width < 720 && !(await genre.isVisible())) await toggle.click();
    await expect(genre).toContainText("Carreras");
    await year.click();
    await expect(page.getByRole("option", { name: "2019" })).toHaveCount(0);
    await page.getByRole("option", { name: "Histórico" }).click();
    await expect(page).toHaveURL(/\/topometro\?source=gameometro&plataforma=playstation-5&genreId=racing/);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  });
}


test("switching platform clears an unavailable year and only offers dated release years", async ({ page }) => {
  await stubRanking(page);
  await page.clock.setFixedTime(new Date("2026-10-10T12:00:00Z"));
  await page.route("**/api/v1/game-rankings?*", route => {
    const params = new URL(route.request().url()).searchParams;
    return route.fulfill({ json: {
      ...rankingPage("igdb_players", 1, 10),
      ...(params.has("platformIds") ? { availableYears: [2025] } : {}),
      ...(params.has("year") ? { year: 2020 } : {}),
    } });
  });
  await page.goto("/topometro/mejores-del-ano?year=2020&genreId=racing");
  await page.getByRole("button", { name: "Plataforma Todas" }).click();
  await page.getByRole("list", { name: "Destacadas" }).getByRole("link", { name: "Nintendo Switch 2" }).click();
  await expect(page).toHaveURL(/\/topometro\?plataforma=nintendo-switch-2&genreId=racing$/);
  await page.getByRole("combobox", { name: /Año/ }).click();
  await expect(page.getByRole("option")).toHaveCount(2);
  await expect(page.getByRole("option", { name: "Histórico", selected: true })).toBeVisible();
  await expect(page.getByRole("option", { name: "2025" })).toBeVisible();
  expect((await analyzeAccessibility(page)).violations).toEqual([]);
});

test("the genre menu has distinct icons and supports keyboard selection", async ({ page }) => {
  await stubRanking(page);
  await page.goto("/topometro");
  const genre = page.getByRole("combobox", { name: /Género/ });
  await genre.press("Enter");
  const choices = page.getByRole("option");
  await expect(choices.locator("svg")).toHaveCount(3);
  const paths = await choices.locator("svg path:first-child").evaluateAll(nodes => nodes.map(node => node.getAttribute("d")));
  expect(new Set(paths).size).toBe(3);
  await genre.press("ArrowRight");
  await genre.press("Enter");
  await expect(page).toHaveURL(/genreId=racing$/);
  await expect(genre).toBeFocused();
  await genre.press("Enter");
  await genre.press("End");
  await genre.press("Escape");
  await expect(genre).toContainText("Carreras");
});
