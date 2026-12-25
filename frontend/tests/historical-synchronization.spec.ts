import { expect, test, type Page } from "@playwright/test";
import { analyzeAccessibility } from "./fixtures/accessibility";

async function install(page: Page, state = "stopped") {
  await page.route("**/api/v1/session", (route) => route.fulfill({ json: {
    authenticated: true, csrfToken: "csrf", capabilities: ["catalogue_administration"],
  } }));
  await page.route("**/api/v1/admin/catalogue/synchronization", (route) => route.fulfill({ json: { recentRuns: [] } }));
  await page.route("**/api/v1/admin/catalogue/historical-synchronization", (route) => route.fulfill({ json: state === "not_started" ? { state } : {
    state, backfillId: "target-1", from: "2017-03-01", to: "2026-09-30", coveredMonths: "skip",
    currentFrom: "2020-11-01", currentTo: "2020-11-30", totalMonths: 115, completedMonths: 44,
    skippedMonths: 2, remainingMonths: 71, progressPercent: 38, processedGames: 3000,
    processedReleases: 6000, dataQualityFailedGames: 3, startedAt: "2026-10-23T07:00:00Z",
    lastActivityAt: "2026-10-23T08:00:00Z", elapsedSeconds: 3600, lastReason: "HISTORICAL_STOPPED",
  } }));
}
for (const width of [1320, 834, 390, 320]) {
  test(`historical progress and confirmations reflow at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 }); await install(page);
    await page.goto("/administracion/catalogo?tab=historica");
    await expect(page.getByText("44 de 115; 2 omitidos por cobertura")).toBeVisible();
    await page.getByRole("button", { name: "Reanudar histórico" }).click();
    await expect(page.getByRole("button", { name: "Cancelar", exact: true })).toBeFocused();
    expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
    await page.keyboard.press("Escape"); await expect(page.getByRole("button", { name: "Reanudar histórico" })).toBeFocused();
    await page.screenshot({ path: `test-results/historical-${width}.png`, fullPage: true });
  });
}
for (const width of [320, 1320]) {
  test(`admin groups and sections work with forced colours and keyboard at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await install(page, "not_started"); await page.emulateMedia({ forcedColors: "active", reducedMotion: "reduce" });
    await page.route("**/api/v1/admin/catalogue/translations/coverage", (route) =>
      route.fulfill({ json: { observedAt: "2026-11-11T07:00:00Z", rows: [] } }));
    await page.route("**/api/v1/admin/catalogue/translations/execution", (route) =>
      route.fulfill({ json: { state: "not_started" } }));
    await page.route("**/api/v1/admin/catalogue/editorial-attention*", (route) => {
      const year = new URL(route.request().url()).searchParams.get("year") ?? "2027";
      return route.fulfill({ json: {
        prompt: { version: "editorial-anticipation@2", template: "{{FROM}} – {{TO}}" }, lists: [],
        annual: { window: { from: year + "-01-01", to: year + "-12-31" },
          prompt: { version: "editorial-annual-anticipation@4", template: "{{FROM}} – {{TO}}" }, lists: [] },
      } });
    });
    await page.route("**/api/v1/admin/catalogue/product-settings", (route) =>
      route.fulfill({ json: { revision: 0, settings: [], recentChanges: [], coverage: {
        evaluatedOn: "2026-11-12", schedulingEnabled: true, acquisitionForwardDays: 180, acquisitionEnd: "2027-05-11",
        featuredLastMonth: "2027-04", featuredBeyondAcquisition: false, upcomingHorizonEnd: "2027-05-11",
        upcomingBeyondAcquisition: false,
      } } }));
    await page.goto("/administracion/catalogo?tab=historica");
    await expect(page.getByRole("button", { name: "Iniciar histórico" })).toBeVisible();
    const groups = page.getByRole("navigation", { name: "Grupos de administración" });
    await expect(groups.getByRole("link", { name: "Sincronización y cobertura" })).toHaveAttribute("aria-current", "true");
    await groups.getByRole("link", { name: "Configuración" }).press("Enter");
    const config = page.getByRole("navigation", { name: "Configuración" });
    await expect(config.getByRole("link", { name: "Ajustes" })).toHaveAttribute("aria-current", "page");
    await config.getByRole("link", { name: "Redes sociales" }).press("Enter");
    await expect(config.getByRole("link", { name: "Redes sociales" })).toHaveAttribute("aria-current", "page");

    await groups.getByRole("link", { name: "Interés editorial" }).press("Enter");
    const editorial = page.getByRole("navigation", { name: "Interés editorial" });
    await expect(editorial.getByRole("link")).toHaveText(["Destacados por periodo", "Lo mejor del año", "Españoles del año", "GOTY", "Videojuegos españoles"]);
    await expect(editorial.getByRole("link", { name: "Destacados por periodo" })).toHaveAttribute("aria-current", "page");
    await expect(editorial.getByRole("link", { name: "Lo mejor del año" })).toHaveCSS("border-bottom-style", "solid");
    await editorial.getByRole("link", { name: "Lo mejor del año" }).press("Enter");
    const year = page.getByLabel("Año de la lista");
    await expect(year).toHaveValue("2027");
    await year.fill("2026");
    await year.press("Enter");
    await expect(page.getByLabel("Prompt", { exact: true })).toHaveValue("2026-01-01 – 2026-12-31");
    expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
    // Measure authored colours together, then resume the forced-colours keyboard journey.
    await page.emulateMedia({ forcedColors: "none" });
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
    await page.emulateMedia({ forcedColors: "active" });
    await expect(page.getByLabel("Desde", { exact: true })).toHaveCount(0);
    await editorial.getByRole("link", { name: "Destacados por periodo" }).press("Enter");
    await expect(page.getByLabel("Prompt", { exact: true })).toBeVisible();
    await page.goBack();
    await page.goBack();
    await expect(editorial.getByRole("link", { name: "Destacados por periodo" })).toHaveAttribute("aria-current", "page");

    await groups.getByRole("link", { name: "Sincronización y cobertura" }).press("Enter");
    const sync = page.getByRole("navigation", { name: "Sincronización y cobertura" });
    await sync.getByRole("link", { name: "Sincronización histórica" }).press("Enter");
    await expect(sync.getByRole("link", { name: "Sincronización histórica" })).toHaveAttribute("aria-current", "page");
    await expect(page.getByLabel("Desde", { exact: true })).toBeVisible();
    await expect(page.getByLabel("Desde", { exact: true })).toBeEnabled();
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    await page.screenshot({ path: test.info().outputPath(`admin-navigation-${width}.png`) });
    // Axe evaluates author colours against forced system backgrounds; check normal-mode
    // contrast separately, retaining the native-control/keyboard assertions above in forced colours.
    await page.emulateMedia({ forcedColors: "none" });
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
  });
}
