import { expect, test, type Locator, type Page } from "@playwright/test";

import { analyzeAccessibility } from "./fixtures/accessibility";
import { featuredReleases, releasePage } from "./fixtures/releases";

/** The vertical centre of a header control, which tells the row it sits on. */
async function rowCentre(control: Locator) {
  const box = await control.boundingBox();
  if (!box) throw new Error("The header control is not rendered.");
  return box.y + box.height / 2;
}

async function expectSameRow(reference: Locator, controls: Locator[]) {
  const row = await rowCentre(reference);
  for (const control of controls) {
    expect(Math.abs((await rowCentre(control)) - row)).toBeLessThanOrEqual(2);
  }
}

/** Waits for a dropdown to finish opening: its pop-in moves and scales it, so earlier measurements drift. */
async function settled(panel: Locator) {
  await panel.evaluate(async element => {
    await Promise.all(element.getAnimations({ subtree: true }).map(animation => animation.finished));
  });
}

async function expectNoPageOverflow(page: Page) {
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
}

async function mockDiscovery(page: Page, session: () => object) {
  await page.route("**/api/v1/session", async (route) => {
    await route.fulfill({ json: session() });
  });
  await page.route("**/api/v1/releases?*", (route) => route.fulfill({ json: releasePage() }));
  await page.route("**/api/v1/featured-releases?*", route => route.fulfill({ json: featuredReleases({ items: [] }) }));
  await page.route("**/api/v1/next-year-highlights", route => route.fulfill({ json: {
    window: { from: "2027-01-01", to: "2027-12-31" }, items: [],
  } }));
  await page.route("**/api/v1/web-analytics", route => route.fulfill({ json: {} }));
  await page.route("**/api/v1/platforms", route => route.fulfill({ json: { items: [] } }));
  await page.route("**/api/v1/me/notifications", route => route.fulfill({ json: { items: [] } }));
}

const brand = (page: Page) => page.getByRole("link", { name: "Gameómetro · Inicio" });

for (const width of [320, 360, 390]) {
  test(`compact header preserves the account above five bottom shortcuts at ${width}px`, async ({ page }, testInfo) => {
    let authenticated = true;
    let csrfHeader: string | null = null;
    await page.setViewportSize({ width, height: 760 });
    await mockDiscovery(page, () => authenticated
      ? { authenticated: true, csrfToken: "header-csrf", capabilities: ["catalogue_administration"] }
      : { authenticated: false });
    await page.route("**/api/v1/session", async (route) => {
      if (route.request().method() !== "POST") return route.fallback();
      csrfHeader = route.request().headers()["x-csrf-token"] ?? null;
      authenticated = false;
      await route.fulfill({ status: 204 });
    });
    // A fixture browser follows the BFF logout completion back into the anonymous shell.
    await page.route("**/auth/logout", route => route.fulfill({ status: 302, headers: { location: "/" } }));
    await page.goto("/lanzamientos");
    await expect(page.getByRole("button", { name: "Rechazar todo" })).toBeVisible();

    const menu = page.getByRole("button", { name: "Menú" });
    const account = page.getByRole("button", { name: "Mi cuenta" });
    const search = page.getByRole("button", { name: "Buscar juegos" });
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await expect(account).toHaveAttribute("aria-expanded", "false");
    const bell = page.getByRole("button", { name: "Avisos", exact: true });
    await expect(bell).toBeVisible();
    await expectSameRow(brand(page), [bell, account]);
    expect((await brand(page).boundingBox())?.width ?? 0).toBeGreaterThan(120);
    const shortcuts = page.getByRole("group", { name: "Accesos rápidos" });
    const home = shortcuts.getByRole("link", { name: "Inicio" });
    const calendar = shortcuts.getByRole("link", { name: "Calendario" });
    const featured = shortcuts.getByRole("link", { name: "Destacados" });
    await expect(featured).toHaveAttribute("href", "/lanzamientos/destacados");
    await expect(shortcuts.getByRole("link", { name: "Mis juegos" })).toHaveCount(0);
    await expectSameRow(home, [calendar, search, featured, menu]);
    expect(await rowCentre(menu)).toBeGreaterThan(700);
    const positions = await Promise.all([home, calendar, search, featured, menu].map(control => control.boundingBox()));
    for (const [index, position] of positions.slice(1).entries()) {
      const previous = positions[index];
      expect(position?.x ?? 0).toBeGreaterThanOrEqual((previous?.x ?? 0) + (previous?.width ?? 0));
    }
    await expect(page.getByRole("navigation", { name: "Principal" })).toHaveCount(0);
    for (const control of [menu, account, bell, search]) {
      expect(Math.round((await control.boundingBox())?.height ?? 0)).toBeGreaterThanOrEqual(44);
    }
    await expectNoPageOverflow(page);

    await menu.focus();
    await page.keyboard.press("Enter");
    await expect(menu).toHaveAttribute("aria-expanded", "true");
    const nav = page.getByRole("navigation", { name: "Principal" });
    await expect(nav.getByRole("heading")).toHaveText(["Lanzamientos", "Lo mejor", "Plataformas", "Videojuegos españoles"]);
    await expect(nav.getByRole("link")).toHaveText(["Destacados", "Próximos destacados", /Más esperados\s*\d{4}/, "Explorar", "Calendario", "TOPómetro", /Mejores juegos de\s*\d{4}/, /Mejores indies de\s*\d{4}/, "GOTY", "Nintendo Switch 2", "PlayStation 5", "Xbox Series X|S", "Windows PC", "Ver todas las plataformas →", ...["Destacados", "Próximos", "Lanzamientos", "Catálogo", "TOPómetro"].map(view => `${view} de videojuegos españoles`)]);
    await expect(nav.getByRole("link", { name: "Explorar", exact: true })).toHaveAttribute("aria-current", "page");
    // Menú holds the navigation only; the account keeps its own sheet.
    await expect(page.getByRole("group", { name: "Mi cuenta" })).toHaveCount(0);
    // The sheet spans the viewport above the bottom bar and scrolls within it when taller.
    const sheet = page.locator(".header-sheet-panel");
    const sheetBox = await sheet.boundingBox();
    expect(sheetBox?.x).toBe(0);
    expect(sheetBox?.width).toBe(width);
    expect(sheetBox?.y ?? 0).toBeGreaterThanOrEqual(48);
    expect((sheetBox?.y ?? 0) + (sheetBox?.height ?? 0)).toBeLessThanOrEqual((await menu.boundingBox())?.y ?? 0);
    // Every destination is a row of the same height and type, never shrunk to fit.
    for (const link of await nav.getByRole("link").all()) {
      expect(Math.round((await link.boundingBox())?.height ?? 0)).toBeGreaterThanOrEqual(44);
    }
    expect(Number.parseFloat(await nav.getByRole("link", { name: "Calendario" }).evaluate(link => getComputedStyle(link).fontSize))).toBeGreaterThanOrEqual(16);
    await expectNoPageOverflow(page);
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
    // A brand name stays intact even on the narrowest phone.
    const playstation = nav.getByRole("link", { name: "PlayStation 5" });
    expect(await playstation.getByText("PlayStation 5").evaluate(name => {
      const range = document.createRange();
      range.selectNodeContents(name);
      return range.getClientRects().length;
    })).toBe(1);
    await page.screenshot({ path: testInfo.outputPath(`compact-menu-authenticated-${width}.png`) });

    await page.keyboard.press("Tab");
    await expect(nav.getByRole("link", { name: "Destacados", exact: true })).toBeFocused();
    await page.keyboard.press("Escape");
    await expect(menu).toBeFocused();
    await expect(menu).toHaveAttribute("aria-expanded", "false");

    // Only one sheet shows at a time: the account trigger closes the menu as it opens its own.
    await menu.click();
    await account.click();
    await expect(menu).toHaveAttribute("aria-expanded", "false");
    await expect(account).toHaveAttribute("aria-expanded", "true");
    const actions = page.getByRole("group", { name: "Mi cuenta" });
    await expect(actions.getByRole("link")).toHaveText(["Mi perfil", "Juegos", "Deseados", "Puntuaciones", "Estadísticas", "Plataformas", "Panel de administrador"]);
    await expect(actions.getByRole("link", { name: "Juegos", exact: true })).toHaveAttribute("href", "/mis-juegos");
    await expect(actions.getByRole("group")).toHaveText([/^Tu actividad/, /^Ajustes/]);
    await expect(page.getByRole("navigation", { name: "Principal" })).toHaveCount(0);
    // Logout is the last action. While the consent notice is open the sheet scrolls to it; once the
    // notice is closed it shows without scrolling, down to 320×760.
    const logout = actions.getByRole("button", { name: "Cerrar sesión" });
    await page.keyboard.press("Escape");
    await page.getByRole("button", { name: "Rechazar todo" }).click();
    await account.click();
    await expect(account).toHaveAttribute("aria-expanded", "true");
    const logoutBox = await logout.boundingBox();
    expect((logoutBox?.y ?? 760) + (logoutBox?.height ?? 0)).toBeLessThanOrEqual(760);
    await expectNoPageOverflow(page);
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
    await page.screenshot({ path: testInfo.outputPath(`compact-account-authenticated-${width}.png`) });

    await logout.click();
    await expect.poll(() => csrfHeader).toBe("header-csrf");
    const entry = page.getByRole("button", { name: "Entrar" });
    await entry.click();
    await expect(page.getByRole("group", { name: "Tu cuenta" }).getByRole("link", { name: "Iniciar sesión" })).toBeVisible();
    await expectSameRow(brand(page), [entry]);
    expect((await brand(page).boundingBox())?.width ?? 0).toBeGreaterThan(120);
    await expect(bell).toHaveCount(0);
    await expectNoPageOverflow(page);
  });
}

test("the compact sheets work by touch: the scrim dismisses without acting and links close them", async ({ browser }, testInfo) => {
  const context = await browser.newContext({ viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true });
  const page = await context.newPage();
  await mockDiscovery(page, () => ({ authenticated: false }));
  await page.goto("/lanzamientos");
  await expect(page.getByRole("button", { name: "Rechazar todo" })).toBeVisible();
  await page.getByRole("group", { name: "Accesos rápidos" }).getByRole("link", { name: "Destacados" }).tap();
  await expect(page).toHaveURL(/\/lanzamientos\/destacados$/);
  const menu = page.getByRole("button", { name: "Menú" });
  const account = page.getByRole("button", { name: "Entrar" });
  await menu.tap();
  await expect(menu).toHaveAttribute("aria-expanded", "true");
  // Motion is limited to the sheet's entrance and settles; nothing loops.
  await expect.poll(() => page.evaluate(() => document.getAnimations().filter(a => a.playState === "running").length)).toBe(0);
  await page.screenshot({ path: testInfo.outputPath("compact-menu-anonymous-390.png") });
  await expect(page.getByRole("group", { name: "Tu cuenta" })).toHaveCount(0);

  // A tap on the dimmed page closes the sheet and never reaches what lies beneath it.
  await page.touchscreen.tap(195, 40);
  await expect(menu).toHaveAttribute("aria-expanded", "false");
  await expect(page).toHaveURL(/\/lanzamientos\/destacados$/);

  // Without a session the account sheet offers the BFF entry back to the page shown.
  await account.tap();
  await expect(account).toHaveAttribute("aria-expanded", "true");
  const entry = page.getByRole("group", { name: "Tu cuenta" });
  await expect(entry.getByRole("link", { name: "Iniciar sesión" })).toHaveAttribute("href", /^\/auth\/start\?returnTo=%2Flanzamientos%2Fdestacados$/);
  await expect(entry.getByRole("link", { name: "Crear cuenta" })).toHaveAttribute("href", /intent=register/);
  await page.screenshot({ path: testInfo.outputPath("compact-account-anonymous-390.png") });
  await page.touchscreen.tap(195, 745);
  await expect(account).toHaveAttribute("aria-expanded", "false");

  await menu.tap();
  await page.getByRole("navigation", { name: "Principal" }).getByRole("link", { name: "Ver todas las plataformas" }).tap();
  await expect(page).toHaveURL(/\/plataformas$/);
  await expect(page.getByRole("heading", { level: 1, name: "Plataformas" })).toBeVisible();
  await expect(menu).toHaveAttribute("aria-expanded", "false");
  await expect(page.getByRole("main")).toBeFocused();
  await menu.tap();
  await expect(page.getByRole("navigation", { name: "Principal" }).getByRole("link", { name: "Ver todas las plataformas" })).toHaveAttribute("aria-current", "page");
  const featured = page.getByRole("group", { name: "Accesos rápidos" }).getByRole("link", { name: "Destacados" });
  await page.goBack();
  await expect(page).toHaveURL(/\/lanzamientos\/destacados$/);
  await expect(featured).toHaveAttribute("aria-current", "page");
  await expect(menu).toHaveAttribute("aria-expanded", "false");

  // Search stays one tap away, and opening it closes the sheet.
  await menu.tap();
  await page.getByRole("button", { name: "Buscar juegos" }).tap();
  await expect(page.getByRole("dialog", { name: "Buscar juegos" })).toBeVisible();
  await expect(menu).toHaveAttribute("aria-expanded", "false");
  await context.close();
});

test("the compact sheets respect reduced motion and forced colours", async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 760 });
  await page.emulateMedia({ reducedMotion: "reduce" });
  await mockDiscovery(page, () => ({ authenticated: false }));
  await page.goto("/lanzamientos/destacados");
  const menu = page.getByRole("button", { name: "Menú" });
  await menu.click();
  expect(await page.evaluate(() => document.getAnimations().length)).toBe(0);
  expect((await analyzeAccessibility(page)).violations).toEqual([]);
  await page.emulateMedia({ reducedMotion: "reduce", forcedColors: "active" });
  const current = page.getByRole("navigation", { name: "Principal" }).getByRole("link", { name: "Destacados", exact: true });
  await expect(current).toHaveCSS("outline-style", "solid");
  await expect(page.locator(".header-sheet-panel")).toHaveCSS("border-top-style", "solid");
  await page.getByRole("button", { name: "Entrar" }).click();
  expect(await page.evaluate(() => document.getAnimations().length)).toBe(0);
  await expect(page.locator(".header-sheet-panel")).toHaveCSS("border-top-style", "solid");
});

for (const width of [620, 680]) {
  test(`compact header opens search from the bottom bar at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await mockDiscovery(page, () => ({ authenticated: false }));
    await page.goto("/lanzamientos");
    const field = page.getByRole("combobox", { name: "Buscar juegos" });
    const search = page.getByRole("button", { name: "Buscar juegos" });
    await expectSameRow(search, [page.getByRole("button", { name: "Menú" })]);
    await search.click();
    await expect(field).toBeFocused();
    expect((await field.boundingBox())?.width ?? 0).toBeGreaterThan(200);
    await expectNoPageOverflow(page);
  });
}

for (const width of [720, 834, 1024, 1159, 1160, 1280, 1320, 1440]) {
  for (const authenticated of [false, true]) {
    test(`menu and expanding search keep the account in place at ${width}px, ${authenticated ? "signed in" : "anonymous"}`, async ({ page }, testInfo) => {
      await page.setViewportSize({ width, height: 900 });
      await mockDiscovery(page, () => authenticated ? { authenticated: true, csrfToken: "c" } : { authenticated: false });
      await page.goto("/lanzamientos");

      const nav = page.getByRole("navigation", { name: "Principal" });
      const menu = page.getByRole("button", { name: "Menú" });
      const search = page.getByRole("button", { name: "Buscar juegos" });
      const account = authenticated
        ? page.getByRole("button", { name: "Mi cuenta" })
        : page.getByRole("link", { name: "Iniciar sesión", exact: true });
      const searchField = page.getByRole("search");
      await expect(account).toBeVisible();
      await expect(menu).toHaveAttribute("aria-expanded", "false");
      await expect(nav).toHaveCount(0);
      await expect(searchField).toHaveCount(0);
      await expectSameRow(brand(page), [menu, search, account, ...(authenticated ? [] : [page.getByRole("link", { name: "Crear cuenta", exact: true })])]);
      await page.evaluate(() => document.fonts.ready);
      const resting = await account.boundingBox();
      const lens = await search.boundingBox();
      expect(lens?.width).toBe(44);
      await search.click();
      await expect(searchField.getByRole("combobox")).toBeFocused();
      await expectSameRow(brand(page), [menu, searchField, account]);
      expect(await account.boundingBox()).toEqual(resting);
      const field = await searchField.boundingBox();
      expect(field?.width ?? 0).toBeGreaterThanOrEqual(width >= 1280 ? 640 : 270);
      expect((field?.x ?? 0) + (field?.width ?? 0)).toBeCloseTo((lens?.x ?? 0) + (lens?.width ?? 0));
      expect(await searchField.getByRole("combobox").evaluate((input: HTMLInputElement) => {
        const context = document.createElement("canvas").getContext("2d");
        if (!context) throw new Error("Missing text measurement context");
        context.font = getComputedStyle(input).font;
        return context.measureText(input.placeholder).width <= input.clientWidth;
      })).toBe(true);
      await page.keyboard.press("Escape");
      await expect(search).toBeFocused();
      await page.keyboard.press("/");
      await expect(searchField.getByRole("combobox")).toBeFocused();
      await page.keyboard.press("Tab");
      await expect(authenticated ? page.getByRole("button", { name: "Avisos" }) : account).toBeFocused();
      await expect(searchField).toHaveCount(0);

      await menu.click();
      const panel = page.locator(".navigation-menu .header-sheet-panel");
      await settled(panel);
      const headings = nav.getByRole("heading");
      await expect(headings).toHaveText(["Lanzamientos", "Lo mejor", "Plataformas", "Videojuegos españoles"]);
      await expectSameRow(headings.first(), [headings.nth(1)]);
      if (width >= 1100) await expectSameRow(headings.first(), [headings.nth(2), headings.nth(3)]);
      else expect(await rowCentre(headings.nth(2))).toBeGreaterThan(await rowCentre(headings.first()));
      await expect(nav.getByRole("link")).toHaveCount(19);
      const tiles = nav.locator(".platform-shortcuts-list").getByRole("link");
      await expect(tiles).toHaveText(["Nintendo Switch 2", "PlayStation 5", "Xbox Series X|S", "Windows PC"]);
      await expectSameRow(tiles.nth(0), [tiles.nth(1)]);
      await expectSameRow(tiles.nth(2), [tiles.nth(3)]);
      for (const link of await nav.getByRole("link").all()) {
        expect(Math.round((await link.boundingBox())?.height ?? 0)).toBeGreaterThanOrEqual(44);
      }
      const topometro = nav.getByRole("link", { name: "TOPómetro", exact: true });
      await expect(topometro).toHaveAttribute("href", "/topometro");
      expect(Math.round((await topometro.locator("svg").first().boundingBox())?.width ?? 0)).toBeGreaterThan(60);
      await expectNoPageOverflow(page);
      await page.screenshot({ path: testInfo.outputPath(`header-${authenticated ? "authenticated" : "anonymous"}-${width}.png`) });
      await search.click();
      await expect(menu).toHaveAttribute("aria-expanded", "false");
      await expect(searchField.getByRole("combobox")).toBeFocused();
      await menu.click();
      await expect(searchField).toHaveCount(0);
      await page.keyboard.press("Escape");
      await expect(menu).toBeFocused();

      if (authenticated) {
        await account.focus();
        await page.keyboard.press("Enter");
        await expect(account).toHaveAttribute("aria-expanded", "true");
        await page.keyboard.press("Tab");
        await expect(page.getByRole("link", { name: "Mi perfil", exact: true })).toBeFocused();
        await expect(page.getByRole("link", { name: "Mi perfil", exact: true })).toHaveAttribute("href", "/mi-perfil");
        // Tu actividad follows the profile, its entries without the possessive the group states.
        const activity = page.getByRole("group", { name: "Tu actividad" });
        await page.keyboard.press("Tab");
        await expect(activity.getByRole("link", { name: "Juegos", exact: true })).toHaveAttribute("href", "/mis-juegos");
        await expect(activity.getByRole("link", { name: "Juegos", exact: true })).toBeFocused();
        await page.keyboard.press("Tab");
        const wishlist = activity.getByRole("link", { name: "Deseados", exact: true });
        await expect(wishlist).toBeFocused();
        await expect(wishlist).toHaveAttribute("href", "/mis-deseados");
        await page.keyboard.press("Tab");
        await expect(activity.getByRole("link", { name: "Puntuaciones", exact: true })).toBeFocused();
        expect((await analyzeAccessibility(page)).violations).toEqual([]);
        await page.keyboard.press("Escape");
        await expect(account).toBeFocused();
        await expect(account).toHaveAttribute("aria-expanded", "false");
      }
    });
  }
}

test("Plataformas opens its index from the menu", async ({ page }) => {
  await page.setViewportSize({ width: 1320, height: 900 });
  await mockDiscovery(page, () => ({ authenticated: false }));
  await page.goto("/lanzamientos");
  const nav = page.getByRole("navigation", { name: "Principal" });
  await page.getByRole("button", { name: "Menú" }).click();
  await nav.getByRole("link", { name: "Ver todas las plataformas" }).click();
  await expect(page).toHaveURL(/\/plataformas$/);
  await expect(page.getByRole("heading", { level: 1, name: "Plataformas" })).toBeVisible();
  await page.getByRole("button", { name: "Menú" }).click();
  await expect(nav.getByRole("link", { name: "Ver todas las plataformas" })).toHaveAttribute("aria-current", "page");
  await expect(nav.getByRole("heading", { name: "Lanzamientos", exact: true })).not.toHaveAttribute("aria-current");
  expect((await analyzeAccessibility(page)).violations).toEqual([]);
});
