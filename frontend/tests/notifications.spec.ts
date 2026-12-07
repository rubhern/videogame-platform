import { expect, test } from "@playwright/test";

import { analyzeAccessibility } from "./fixtures/accessibility";

const item = {
  gameId: "30000000-0000-4000-8000-000000000005",
  title: "Resident Evil Requiem",
  slug: "resident-evil-requiem",
  cover: {
    kind: "fallback", url: "/assets/covers/fallback.svg",
    alternativeText: "Portada oficial no disponible", attribution: null,
  },
  releaseDay: "2026-11-26",
};
const second = {
  ...item,
  gameId: "30000000-0000-4000-8000-000000000001",
  title: "Death Stranding 2: On the Beach",
  slug: "death-stranding-2-on-the-beach",
  releaseDay: "2026-11-20",
};

test("announces unread launches only on Home and keeps the bell available across routes", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 900 });
  await page.route("**/api/v1/**", route => route.fulfill({ status: 503 }));
  const switch2 = { platformId: "10000000-0000-4000-8000-000000000002", name: "Nintendo Switch 2" };
  await page.route("**/api/v1/platforms", route => route.fulfill({ json: { items: [switch2] } }));
  await page.route("**/api/v1/platform-upcoming-highlights?*", route => route.fulfill({
    json: {
      platforms: [switch2],
      evaluatedOn: "2026-12-07",
      window: { from: "2026-12-07", to: "2027-06-06" },
      selection: { status: "no_qualifying_releases" },
      items: [],
    },
  }));
  let authenticated = false;
  let reads = 0;
  let items = [item, second];
  let rejectMark = true;
  await page.route("**/api/v1/session", route => route.fulfill({
    json: authenticated ? { authenticated, csrfToken: "browser-proof" } : { authenticated },
  }));
  await page.route("**/api/v1/me/notifications", route => {
    reads += 1;
    return route.fulfill({ json: { items } });
  });
  await page.route("**/api/v1/me/notifications/releases/**/read", async route => {
    expect(route.request().method()).toBe("PUT");
    expect(route.request().headers()["x-csrf-token"]).toBe("browser-proof");
    if (rejectMark) {
      rejectMark = false;
      await route.fulfill({ status: 503 });
      return;
    }
    items = items.filter(notice => !route.request().url().includes(notice.gameId));
    await route.fulfill({ status: 204 });
  });

  const newest = page.getByRole("link", { name: item.title, exact: true });
  const bell = page.getByRole("button", { name: "Avisos, tienes novedades" });
  await page.goto("/plataformas/nintendo-switch-2/proximos");
  await expect(page.getByRole("heading", { name: "Próximos destacados de Nintendo Switch 2", level: 1 })).toBeVisible();
  await expect(page.getByRole("button", { name: "Entrar", exact: true })).toBeVisible();
  await expect(newest).toHaveCount(0);
  expect(reads).toBe(0);

  authenticated = true;
  await page.reload();
  const home = page.getByRole("link", { name: "Gameómetro · Inicio" });
  const announcement = page.getByRole("status").filter({ hasText: item.title });
  await expect(bell).toBeVisible();
  await expect(newest).toHaveCount(0);
  await expect(announcement).toHaveCount(0);
  await bell.click();
  await expect(newest).toBeVisible();
  await page.keyboard.press("Escape");

  await home.click();
  await expect(announcement).toBeAttached();
  await expect(newest).toHaveAttribute("href", `/games/${item.gameId}/${item.slug}`);

  for (const width of [1320, 1024, 834, 390, 320]) {
    await page.setViewportSize({ width, height: 900 });
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    expect((await analyzeAccessibility(page)).violations).toEqual([]);
    await page.screenshot({ path: test.info().outputPath(`notification-arrival-${width}.png`) });
  }

  await page.getByRole("link", { name: "Aviso legal", exact: true }).click();
  await expect(page).toHaveURL(/\/aviso-legal$/);
  await expect(announcement).toHaveCount(0);
  await expect(newest).toHaveCount(0);
  await expect(bell).toBeVisible();

  await home.click();
  await expect(announcement).toBeAttached();
  await page.getByRole("button", { name: "Ocultar el aviso de entrada" }).click();
  await expect(bell).toBeFocused();
  await expect(newest).toHaveCount(0);
  await page.keyboard.press("Enter");
  await page.keyboard.press("Tab");
  await expect(newest).toBeFocused();
  expect((await analyzeAccessibility(page)).violations).toEqual([]);
  await page.screenshot({ path: test.info().outputPath("notification-inbox-320.png") });
  await page.keyboard.press("Escape");
  await expect(bell).toBeFocused();

  await page.getByRole("link", { name: "Aviso legal", exact: true }).click();
  await expect(page).toHaveURL(/\/aviso-legal$/);
  await home.click();
  await expect(page).toHaveURL(/\/$/);
  await expect(announcement).toHaveCount(0);
  await bell.focus();

  await page.emulateMedia({ forcedColors: "active", reducedMotion: "reduce" });
  await page.keyboard.press("Enter");
  const markFirst = page.getByRole("button", { name: /Marcar como leído el aviso de Resident Evil Requiem/ });
  await markFirst.click();
  await expect(page.getByRole("alert").filter({ hasText: "marcar el aviso" })).toBeVisible();
  await markFirst.click();
  await expect(markFirst).toHaveCount(0);
  await page.getByRole("button", { name: /Marcar como leído el aviso de Death Stranding/ }).click();
  await expect(page.getByText("Estás al día con tus avisos.")).toBeVisible();
  await expect(page.getByRole("heading", { name: "Avisos" })).toBeFocused();
  await page.reload();
  await expect(page.getByRole("button", { name: "Avisos", exact: true })).toBeVisible();
  await expect(page.getByText("Lanzamiento en tus deseados")).toHaveCount(0);
});

test("offers retry when the signed-in inbox is unavailable", async ({ page }) => {
  await page.route("**/api/v1/session", route => route.fulfill({
    json: { authenticated: true, csrfToken: "browser-proof" },
  }));
  let unavailable = true;
  await page.route("**/api/v1/me/notifications", route => unavailable
    ? route.fulfill({ status: 503 })
    : route.fulfill({ json: { items: [] } }));
  await page.goto("/aviso-legal");
  await page.getByRole("button", { name: "Avisos", exact: true }).click();
  await expect(page.getByRole("alert").filter({ hasText: "cargar tus avisos" })).toBeVisible();
  unavailable = false;
  await page.getByRole("button", { name: "Reintentar" }).click();
  await expect(page.getByText("Estás al día con tus avisos.")).toBeVisible();
});
