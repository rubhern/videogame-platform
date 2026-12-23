import { expect, test, type Page } from "@playwright/test";

import { analyzeAccessibility } from "./fixtures/accessibility";

const attribution = { label: "IGDB", sourceUrl: "https://www.igdb.com/games/a-game" };
const TITLES = [
  "Juego ganador: una aventura muy larga", "Finalista", "Un finalista con un título especialmente largo",
  "Finalista sin notas", "Fuera del catálogo", "Finalista sin lanzar",
];

function game(index: number) {
  const scored = index !== 3;
  return {
    gameId: `c0000000-0000-4000-8000-00000000000${index}`,
    slug: `juego-${index}`,
    primaryCover: { kind: "fallback", url: "/assets/covers/fallback.svg", alternativeText: "Portada no disponible", attribution: null },
    image: {
      kind: "artwork", presentation: "fill", url: "/assets/featured/fallback.svg",
      compactUrl: "/assets/featured/fallback.svg", alternativeText: "", attribution,
    },
    imagePosition: 40,
    scores: {
      community: scored ? { status: "available", mean: 8.3, count: 1204 } : { status: "no_ratings", mean: null, count: 0 },
      ...(scored ? { external: { source: "igdb", kind: "player", value: 9.5, scale: 10, count: 3413, attribution, observedAt: "2026-12-20T00:00:00Z" } } : {}),
    },
    ratingEligibility: index === 5
      ? { eligible: false, reason: "RELEASE_NOT_OCCURRED", evaluatedOn: "2026-12-23" }
      : { eligible: true, reason: "ELIGIBLE_RELEASE_FOUND", evaluatedOn: "2026-12-23" },
  };
}

function award(year: number, winner = true) {
  return {
    years: [2026, 2025, 2024],
    edition: {
      year,
      status: winner ? "awarded" : "winner_pending",
      sourceUrl: "https://thegameawards.com/winners/game-of-the-year",
      nominees: TITLES.map((title, index) => ({
        winner: winner && index === 0, title, ...(index === 4 ? {} : { game: game(index) }),
      })),
    },
  };
}

async function open(page: Page, path = "/goty") {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.route("**/api/v1/session", (route) => route.fulfill({ json: { authenticated: false } }));
  await page.route("**/api/v1/games/**", (route) => route.fulfill({ status: 404, json: {} }));
  await page.route("**/api/v1/game-of-the-year*", (route) => {
    const year = Number(new URL(route.request().url()).searchParams.get("year") ?? 2026);
    return route.fulfill({ json: award(year, year !== 2025) });
  });
  await page.goto(path);
  await expect(page.getByRole("region", { name: "Nominados" })).toBeVisible();
}

for (const width of [320, 390, 768, 1180, 1440]) {
  test(`shows the winner and every nominee without overflow at ${width}px`, async ({ page }, testInfo) => {
    await page.setViewportSize({ width, height: 900 });
    await open(page);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    const cut = await page.evaluate(() => [...document.querySelectorAll(".goty-nominee")].flatMap((slice) => {
      const box = slice.getBoundingClientRect();
      return [...slice.querySelectorAll("h3, .goty-score, .goty-rate, .goty-note")]
        .map((part) => part.getBoundingClientRect())
        .filter((part) => part.left < box.left - 1 || part.right > box.right + 1 || part.top < box.top || part.bottom > box.bottom);
    }));
    expect(cut).toEqual([]);
    for (const button of await page.getByRole("button", { name: /^Puntuar / }).all()) {
      expect((await button.boundingBox())?.height ?? 0).toBeGreaterThanOrEqual(44);
    }
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
    await page.screenshot({ path: testInfo.outputPath(`goty-${width}.png`), fullPage: true });
  });
}

test("changes edition from the keyboard and keeps the newest at one address", async ({ page }) => {
  await open(page);
  const years = page.getByRole("combobox", { name: /Edición/ });
  await years.focus();
  await page.keyboard.press("ArrowDown");
  await page.getByRole("option", { name: "2025" }).click();
  await expect(page).toHaveURL(/\/goty\/2025$/);
  await expect(page).toHaveTitle("GOTY 2025 · Gameómetro");
  await expect(page.getByText("El ganador se anunciará en la gala de The Game Awards.")).toBeVisible();
  expect((await analyzeAccessibility(page)).violations).toEqual([]);
  await page.goBack();
  await expect(page).toHaveURL(/\/goty$/);
  await expect(page.getByRole("region", { name: TITLES[0]?.split(":")[0] ?? "" })).toBeVisible();
});

test("a slice opens its game while its source and its rating keep their own targets", async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await open(page);
  const slice = page.getByRole("region", { name: "Nominados" }).locator(".goty-nominee").first();
  await slice.scrollIntoViewIfNeeded();
  await slice.getByRole("button", { name: "Puntuar Finalista", exact: true }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog).toContainText("Nominado del GOTY 2026");
  await page.keyboard.press("Escape");
  await expect(dialog).toBeHidden();
  await expect(slice.getByRole("link", { name: /Jugadores IGDB/ })).toHaveAttribute("href", attribution.sourceUrl);
  await slice.click({ position: { x: 120, y: 120 } });
  await expect(page).toHaveURL(/\/games\/c0000000-0000-4000-8000-000000000001\/juego-1$/);
  await expect(page.getByRole("link", { name: "Volver al GOTY" })).toBeVisible();
});
