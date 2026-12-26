import { expect, test, type Page } from "@playwright/test";

import type { components } from "../src/shared/api/generated/schema";
import { analyzeAccessibility } from "./fixtures/accessibility";

type Studio = components["schemas"]["Studio"];
type Decision = components["schemas"]["GameSpanishOriginDecision"];

const STUDIO = "50000000-0000-4000-8000-000000000001";
const GAME = "30000000-0000-4000-8000-000000000001";
const page1 = (totalItems: number) => ({ number: 1, size: 20, totalItems, totalPages: totalItems === 0 ? 0 : 1 });

/** One studio without a country and the game it develops, answering like the server after each write. */
async function install(page: Page) {
  const writes: { method: string; path: string; body: unknown; csrf: string | null }[] = [];
  let correction: Studio["correction"];
  let decision: Decision | undefined;

  const studio = (): Studio => ({
    studioId: STUDIO, name: "Weird Beluga Studio", providerObservedAt: "2026-12-25T10:00:00Z", developedGames: 1,
    ...(correction ? { correction, effectiveCountry: correction.country } : {}),
  });
  const game = () => ({
    gameId: GAME, slug: "duskfade", canonicalTitle: "Duskfade", firstReleaseYear: 2026,
    classification: decision
      ? { status: decision.decision === "include" ? "spanish" : "not_spanish", basis: "game_exception" }
      : correction?.country === 724
        ? { status: "spanish", basis: "studio_correction" }
        : { status: "unknown", basis: "insufficient_evidence" },
  });

  await page.route("**/api/v1/session", (route) => route.fulfill({ json: {
    authenticated: true, csrfToken: "csrf", capabilities: ["catalogue_administration"],
  } }));
  await page.route("**/api/v1/games?*", (route) => route.fulfill({ json: {
    items: [{
      gameId: GAME, slug: "duskfade", canonicalTitle: "Duskfade", genres: [],
      primaryCover: { kind: "fallback", url: "/assets/covers/fallback.svg", alternativeText: "Portada no disponible", attribution: null },
      releaseSummary: { platforms: [], totalPlatforms: 0 },
    }], page: page1(1),
  } }));
  await page.route("**/api/v1/admin/catalogue/**", async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace("/api/v1/admin/catalogue/", "");
    if (request.method() !== "GET") {
      const body = request.method() === "PUT" ? request.postDataJSON() : null;
      writes.push({ method: request.method(), path, body, csrf: request.headers()["x-csrf-token"] ?? null });
      if (path.endsWith("country-correction")) {
        correction = body ? { ...body, correctedAt: "2026-12-25T11:00:00Z" } : undefined;
        return route.fulfill(body ? { json: studio() } : { status: 204 });
      }
      decision = body ? { ...body, decidedAt: "2026-12-25T11:00:00Z" } : undefined;
      return route.fulfill(body ? { json: { game: game(), developers: [studio()], ...(decision ? { decision } : {}) } } : { status: 204 });
    }
    if (path === "synchronization") return route.fulfill({ json: { recentRuns: [] } });
    if (path === "spanish-origin") return route.fulfill({ json: {
      spanishGames: correction ? 941 : 940, studios: 37551, studiosWithoutCountry: correction ? 24537 : 24538,
      studiosPendingObservation: 0, correctedStudios: correction ? 1 : 0, decidedGames: decision ? 1 : 0,
    } });
    if (path === "spanish-origin/games") return route.fulfill({ json: {
      items: decision ? [{ game: game(), decision }] : [], page: page1(decision ? 1 : 0),
    } });
    if (path === "studios") {
      const listed = url.searchParams.get("filter") !== "missing_country" || !correction;
      return route.fulfill({ json: { items: listed ? [studio()] : [], page: page1(listed ? 1 : 0) } });
    }
    if (path === `studios/${STUDIO}`) return route.fulfill({ json: { studio: studio(), games: [game()], page: page1(1) } });
    if (path === `games/${GAME}/spanish-origin`) return route.fulfill({ json: {
      game: game(), developers: [studio()], ...(decision ? { decision } : {}),
    } });
    return route.fulfill({ status: 404, json: {} });
  });
  return writes;
}

async function expectNoPageOverflow(page: Page) {
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth))
    .toBeLessThanOrEqual(0);
}

test("an operator corrects a studio's country, sees it beside the provider's and returns to it", async ({ page }) => {
  const writes = await install(page);
  await page.goto("/administracion/catalogo?tab=espanoles");
  await expect(page.getByRole("link", { name: "Videojuegos españoles", exact: true }).first()).toBeVisible();
  await expect(page.getByLabel("Mostrar")).toHaveValue("missing_country");

  await page.getByRole("searchbox", { name: "Nombre del estudio" }).fill("weird beluga");
  await page.getByRole("search", { name: "Buscar estudios" }).getByRole("button", { name: "Buscar" }).click();
  await expect(page.getByLabel("Mostrar")).toHaveValue("all");
  await page.getByRole("button", { name: "Ver y corregir Weird Beluga Studio" }).click();

  const studio = page.getByRole("region", { name: "Estudio Weird Beluga Studio" });
  await expect(studio).toBeFocused();
  await expect(studio.getByText("No lo indica")).toBeVisible();
  await expect(studio.getByText("Desconocido", { exact: true })).toBeVisible();
  await expect(studio.getByText("Origen desconocido · falta el país de algún estudio")).toBeVisible();
  await expect(studio.getByLabel("País del estudio")).toHaveValue("724");
  const save = studio.getByRole("button", { name: "Corregir el país" });
  await expect(save).toBeDisabled();
  await studio.getByLabel("Justificación").fill("Estudio de Madrid según su web.");
  await studio.getByLabel("Fuente pública (opcional)").fill("https://example.com/estudio");
  await save.click();

  await expect(studio.getByText("Español · país corregido del estudio")).toBeVisible();
  await expect(studio.getByText("No lo indica")).toBeVisible();
  await expect(studio.getByRole("link", { name: "Fuente" })).toHaveAttribute("href", "https://example.com/estudio");
  await studio.getByRole("button", { name: "Quitar la corrección y usar IGDB" }).click();
  await expect(studio.getByText("Origen desconocido · falta el país de algún estudio")).toBeVisible();
  await studio.getByRole("button", { name: "Cerrar" }).click();
  await expect(page.getByRole("button", { name: "Ver y corregir Weird Beluga Studio" })).toBeFocused();

  expect(writes).toEqual([
    { method: "PUT", path: `studios/${STUDIO}/country-correction`, csrf: "csrf", body: {
      country: 724, justification: "Estudio de Madrid según su web.", evidenceUrl: "https://example.com/estudio",
    } },
    { method: "DELETE", path: `studios/${STUDIO}/country-correction`, csrf: "csrf", body: null },
  ]);
});

test("an operator includes one game over its studios and returns it to the automatic classification", async ({ page }) => {
  const writes = await install(page);
  await page.goto("/administracion/catalogo?tab=espanoles");
  await page.getByRole("button", { name: "Buscar un juego" }).click();
  await page.getByRole("searchbox", { name: "Buscar en el catálogo" }).fill("duskfade");
  await page.getByRole("group", { name: "Elegir un juego" }).getByRole("button", { name: "Buscar", exact: true }).click();
  await page.getByRole("button", { name: "Duskfade", exact: true }).click();

  const game = page.getByRole("region", { name: "Origen de Duskfade" });
  await expect(game.getByRole("radio", { name: "Automático" })).toBeChecked();
  await game.getByRole("radio", { name: "Incluir como videojuego español" }).check();
  await game.getByLabel("Justificación").fill("La división española participa en el desarrollo.");
  await game.getByRole("button", { name: "Incluir el juego" }).click();
  await expect(game.getByText("Español · decisión sobre el juego")).toBeVisible();
  await expect(page.getByRole("region", { name: "Juegos con decisión propia" }).getByText("Incluido")).toBeVisible();

  await game.getByRole("radio", { name: "Automático" }).check();
  await game.getByRole("button", { name: "Volver a la clasificación automática" }).click();
  await expect(game.getByText("Origen desconocido · falta el país de algún estudio")).toBeVisible();
  await expect(page.getByText("Ningún juego tiene una decisión propia.")).toBeVisible();
  expect(writes.map(({ method, path, body }) => ({ method, path, body }))).toEqual([
    { method: "PUT", path: `games/${GAME}/spanish-origin`, body: {
      decision: "include", justification: "La división española participa en el desarrollo.",
    } },
    { method: "DELETE", path: `games/${GAME}/spanish-origin`, body: null },
  ]);
});

for (const width of [1320, 834, 390, 320]) {
  test(`Spanish origin administration reflows and passes axe at ${width}px`, async ({ page }, testInfo) => {
    await page.setViewportSize({ width, height: 900 });
    await install(page);
    await page.goto("/administracion/catalogo?tab=espanoles");
    await page.getByRole("button", { name: "Ver y corregir Weird Beluga Studio" }).click();
    await expect(page.getByRole("region", { name: "Estudio Weird Beluga Studio" })).toBeVisible();
    await page.getByRole("button", { name: "Revisar Duskfade" }).click();
    await page.getByRole("radio", { name: "Excluir como videojuego español" }).check();
    await expectNoPageOverflow(page);
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
    await page.screenshot({ path: testInfo.outputPath(`spanish-origin-${width}.png`), fullPage: true });
  });
}

const LIST = "60000000-0000-4000-8000-000000000001";
const YEAR = { from: "2026-01-01", to: "2026-12-31" };
const PROMPT = "editorial-spanish-anticipation@1";

/** The annual Spanish list over the same studio and game, whose entry follows the decision taken in the page. */
async function installLists(page: Page) {
  const writes = await install(page);
  const posts: { path: string; section: string }[] = [];
  let loaded = false;
  const spanish = () => writes.some(({ path, body }) => path === `games/${GAME}/spanish-origin` && body !== null);
  const summary = { listId: LIST, ...YEAR, promptVersion: PROMPT, model: "modelo-de-prueba", loadedAt: "2026-12-25T11:00:00Z", entryCount: 2 };
  const detail = () => ({ list: summary, entries: [
    { rank: 1, score: 100, gameId: "30000000-0000-4000-8000-000000000002", title: "Crisol: Theater of Idols", slug: "crisol", fileTitle: "Crisol", rationale: "Vermila Studios, Madrid.", sources: [], spanish: true },
    { rank: 2, score: 74, gameId: GAME, title: "Duskfade", slug: "duskfade", fileTitle: "Duskfade", rationale: "Weird Beluga Studio, Madrid.", sources: [], spanish: spanish() },
  ] });
  await page.route("**/api/v1/admin/catalogue/editorial-attention**", (route) => route.fulfill({ json: {
    prompt: { version: "editorial-anticipation@3", template: "Periodo {{FROM}} {{TO}}" }, lists: [],
    annual: { window: { from: "2027-01-01", to: "2027-12-31" }, prompt: { version: "editorial-annual-anticipation@4", template: "Año {{FROM}} {{TO}}" }, lists: [] },
    spanish: { window: YEAR, prompt: { version: PROMPT, template: "Juegos españoles del {{FROM}} al {{TO}}." }, lists: loaded ? [summary] : [] },
  } }));
  await page.route("**/api/v1/admin/catalogue/editorial-attention/**", async (route) => {
    const request = route.request();
    if (request.method() !== "POST") return route.fulfill({ json: detail() });
    const path = new URL(request.url()).pathname.split("/").pop() ?? "";
    posts.push({ path, section: request.postDataJSON().section });
    if (path === "previews") return route.fulfill({ json: { ...YEAR, promptVersion: PROMPT, entries: [
      { rank: 1, title: "Crisol", score: 100, warnings: [], match: { gameId: "30000000-0000-4000-8000-000000000002", title: "Crisol: Theater of Idols", slug: "crisol", matchedBy: "igdb_slug", releaseInRange: "2026-02-10" } },
      { rank: 2, title: "Duskfade", score: 74, warnings: ["not_spanish"], match: { gameId: GAME, title: "Duskfade", slug: "duskfade", matchedBy: "title", releaseInRange: "2026-10-01" } },
    ] } });
    loaded = true;
    return route.fulfill({ status: 201, json: detail() });
  });
  return posts;
}

async function previewList(page: Page) {
  await page.goto("/administracion/catalogo?tab=espanoles-anual");
  await expect(page.getByLabel("Prompt", { exact: true })).toHaveValue("Juegos españoles del 2026-01-01 al 2026-12-31.");
  await page.getByLabel("Respuesta del modelo").fill("{}");
  await page.getByRole("button", { name: "Previsualizar" }).click();
  await expect(page.getByText("No consta como español: no contará hasta que se clasifique")).toBeVisible();
}

test("an operator loads the Spanish list of a year and classifies the game that was not Spanish yet", async ({ page }) => {
  const posts = await installLists(page);
  await previewList(page);
  await page.getByRole("button", { name: "Cargar lista" }).click();
  await expect(page.getByText(/Ya ordena la sección Videojuegos españoles\. Un juego no consta como español y todavía no cuenta\./)).toBeVisible();
  expect(posts).toEqual([{ path: "previews", section: "spanish" }, { path: "lists", section: "spanish" }]);

  await page.getByRole("button", { name: "Ver juegos" }).click();
  await expect(page.getByText("No consta como español: no cuenta")).toBeVisible();
  await page.getByRole("button", { name: "Revisar origen de Duskfade" }).click();
  const game = page.getByRole("region", { name: "Origen de Duskfade" });
  await expect(game).toBeFocused();
  await game.getByRole("radio", { name: "Incluir como videojuego español" }).check();
  await game.getByLabel("Justificación").fill("Estudio de Madrid.");
  await game.getByRole("button", { name: "Incluir el juego" }).click();
  await expect(page.getByText("No consta como español: no cuenta")).toHaveCount(0);
});

for (const width of [1320, 834, 390, 320]) {
  test(`the Spanish list of the year reflows and passes axe at ${width}px`, async ({ page }, testInfo) => {
    await page.setViewportSize({ width, height: 900 });
    await installLists(page);
    await previewList(page);
    await page.getByRole("button", { name: "Revisar origen de Duskfade" }).click();
    await expect(page.getByRole("region", { name: "Origen de Duskfade" })).toBeVisible();
    await expectNoPageOverflow(page);
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
    await page.screenshot({ path: testInfo.outputPath(`spanish-list-${width}.png`), fullPage: true });
    await page.getByRole("button", { name: "Cargar lista" }).click();
    await page.getByRole("button", { name: "Ver juegos" }).click();
    await expect(page.getByText("No consta como español: no cuenta")).toBeVisible();
    await expectNoPageOverflow(page);
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
    await page.screenshot({ path: testInfo.outputPath(`spanish-list-loaded-${width}.png`), fullPage: true });
  });
}
