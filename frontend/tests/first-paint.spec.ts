import { expect, test, type Page } from "@playwright/test";

import { releasePage } from "./fixtures/releases";

/** The opening of TOPómetro and Lanzamientos, with one provider cover lighting the stage. */
async function stubDiscovery(page: Page) {
  await page.route("**/api/v1/web-analytics", (route) => route.fulfill({ json: {} }));
  await page.route("**/api/v1/session", (route) => route.fulfill({ json: { authenticated: false } }));
  await page.route("**/api/v1/releases?*", (route) => route.fulfill({ json: releasePage() }));
  await page.route("**/api/v1/game-rankings?*", (route) => route.fulfill({
    json: {
      source: "igdb_players",
      minimumRatings: 50,
      items: [1, 2, 3].map((position) => ({
        position,
        gameId: `game-${position}`,
        slug: `game-${position}`,
        canonicalTitle: `Juego ${position}`,
        primaryCover: {
          kind: "provider",
          url: "/assets/covers/fallback.svg",
          alternativeText: `Portada de Juego ${position}`,
          attribution: { label: "IGDB", sourceUrl: `https://www.igdb.com/games/game-${position}` },
        },
        genres: [],
        releaseSummary: { platforms: [], totalPlatforms: 0, earliestKnownYear: 2025, latestKnownYear: 2025 },
        score: {
          source: "igdb", kind: "player", value: 9 - position / 10, scale: 10, count: 500,
          attribution: { label: "Jugadores IGDB", sourceUrl: `https://www.igdb.com/games/game-${position}` },
          observedAt: "2026-10-20T08:00:00Z",
        },
      })),
      page: { number: 1, size: 20, totalItems: 3, totalPages: 1 },
    },
  }));
}

/** The opacity an element's running or declared entrance starts from, read from its keyframes. */
function entranceStart(page: Page, selector: string) {
  return page.locator(selector).first().evaluate((element) => {
    const name = getComputedStyle(element).animationName;
    for (const sheet of [...document.styleSheets]) {
      const rules = [...sheet.cssRules];
      while (rules.length > 0) {
        const rule = rules.shift();
        if (rule instanceof CSSKeyframesRule && rule.name === name) {
          const first = rule.findRule("0%") ?? rule.findRule("from");
          return { name, opacity: Number(first?.style.opacity ?? "1") };
        }
        if (rule instanceof CSSGroupingRule) rules.push(...rule.cssRules);
      }
    }
    return { name, opacity: Number.NaN };
  });
}

test.describe("first paint (#668)", () => {
  test.use({ viewport: { width: 390, height: 844 } });

  test("page openings fade in from a faint start, never from transparent", async ({ page }) => {
    await page.emulateMedia({ reducedMotion: "no-preference" });
    await stubDiscovery(page);

    await page.goto("/topometro");
    await expect(page.locator(".stage-light-source").first()).toBeAttached();
    const stage = await entranceStart(page, ".stage-light-source");
    expect(stage.name).not.toBe("none");
    expect(stage.opacity).toBeGreaterThan(0);

    await page.goto("/lanzamientos");
    await expect(page.getByRole("heading", { level: 1, name: "Explorar lanzamientos" })).toBeVisible();
    const head = await entranceStart(page, ".page-head");
    expect(head.name).not.toBe("none");
    expect(head.opacity).toBeGreaterThan(0);
  });

  test("the document's preloads serve the reads the app makes", async ({ page }) => {
    const unused: string[] = [];
    page.on("console", (message) => {
      if (message.text().includes("preloaded using link preload but not used")) unused.push(message.text());
    });
    await stubDiscovery(page);

    await page.goto("/lanzamientos");
    await expect(page.getByRole("heading", { level: 1, name: "Explorar lanzamientos" })).toBeVisible();
    // The browser reports a preload nobody used a few seconds after the load event.
    await page.waitForTimeout(4_000);
    expect(unused).toEqual([]);
  });
});
