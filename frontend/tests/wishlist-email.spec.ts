import { expect, test } from "@playwright/test";
import { analyzeAccessibility } from "./fixtures/accessibility";

const capability = "47b4a1f0-7112-4a43-92ff-afd15f066234";
const choice = "Avisar de mis deseados";

test("opens the preference from Mis deseados and supports withdrawal in the profile and signed-out email link", async ({ page }) => {
  let authenticated = true;
  let enabled = false;
  const commands: object[] = [];
  await page.route("**/api/v1/session", route =>
    route.fulfill({ json: authenticated ? { authenticated, csrfToken: "browser-proof" } : { authenticated } }));
  await page.route("**/api/v1/me/notifications", route => route.fulfill({ json: { items: [] } }));
  await page.route("**/api/v1/me/wishlist?*", route => route.fulfill({ json: {
    items: [{
      gameId: "30000000-0000-4000-8000-000000000001",
      slug: "wishlist-game",
      canonicalTitle: "Juego deseado",
      primaryCover: {
        kind: "fallback",
        url: "/assets/covers/fallback.svg",
        alternativeText: "Portada oficial no disponible",
        attribution: null,
      },
      timing: "upcoming",
      releaseDate: { precision: "day", value: "2026-12-03" },
      addedAt: "2026-12-02T18:00:00Z",
    }],
    page: { number: 1, size: 10, totalItems: 1, totalPages: 1 },
  } }));
  await page.route("**/api/v1/me/profile", route => route.fulfill({ json: { deletionAvailable: false } }));
  await page.route("**/api/v1/me/public-profile", route => route.fulfill({ json: { published: false } }));
  await page.route("**/api/v1/me/notifications/preferences", async route => {
    if (route.request().method() === "PUT") {
      expect(route.request().headers()["x-csrf-token"]).toBe("browser-proof");
      const command = route.request().postDataJSON();
      expect(command.noticeVersion).toBe("wishlist-launch-email-v1");
      commands.push(command);
      enabled = command.emailEnabled ?? enabled;
    }
    await route.fulfill({ json: { emailEnabled: enabled, canEnableEmail: true } });
  });
  let withdrawals = 0;
  await page.route("**/api/v1/notifications/wishlist-email/unsubscribe?*", async route => {
    expect(route.request().method()).toBe("POST");
    expect(route.request().postData()).toBe("List-Unsubscribe=One-Click");
    expect(new URL(route.request().url()).searchParams.get("token")).toBe(capability);
    withdrawals++;
    enabled = false;
    await route.fulfill({ status: 204 });
  });

  await page.goto("/mis-deseados");
  await page.getByRole("link", { name: "Recibir avisos de lanzamiento por email" }).press("Enter");
  await expect(page).toHaveURL(/\/mi-perfil#notificaciones$/);
  await expect(page.getByRole("heading", { name: "Notificaciones" })).toBeFocused();
  const panel = page.getByRole("region", { name: "Notificaciones" });
  const email = panel.getByRole("group", { name: "Avisos email" }).getByRole("checkbox", { name: choice });
  const save = panel.getByRole("button", { name: "Guardar" });
  const privacy = panel.getByRole("link", { name: "Política de privacidad" });
  const moreInfo = panel.locator("summary");
  await expect(privacy).toBeHidden();
  const checkboxBox = await email.boundingBox();
  const saveBox = await save.boundingBox();
  const infoBox = await moreInfo.boundingBox();
  if (!checkboxBox || !saveBox || !infoBox) throw new Error("Missing notification settings controls");
  expect(saveBox.x).toBeCloseTo(checkboxBox.x, 0);
  expect(saveBox.y - checkboxBox.y).toBeLessThan(44);
  expect(infoBox.x).toBeGreaterThan(saveBox.x + saveBox.width);
  expect(infoBox.x - (saveBox.x + saveBox.width)).toBeLessThan(24);
  await moreInfo.press("Enter");
  await expect(privacy).toBeVisible();
  const [expandedCheckbox, expandedSave] = await Promise.all([email.boundingBox(), save.boundingBox()]);
  if (!expandedCheckbox || !expandedSave) throw new Error("Missing expanded notification controls");
  expect(expandedSave.y - expandedCheckbox.y).toBeCloseTo(saveBox.y - checkboxBox.y, 0);
  await moreInfo.press("Enter");
  await expect(privacy).toBeHidden();

  await expect(panel.getByRole("checkbox")).toHaveCount(1);
  await expect(email).not.toBeChecked();
  await expect(save).toBeDisabled();
  await email.check();
  await expect(save).toBeEnabled();
  await email.uncheck();
  await expect(save).toBeDisabled();
  await email.check();
  expect(commands).toHaveLength(0);
  await expect(page.getByRole("button", { name: "Avisos", exact: true })).toBeVisible();
  await save.click();
  await expect(save).toBeDisabled();
  expect(commands).toEqual([{ emailEnabled: true, noticeVersion: "wishlist-launch-email-v1" }]);
  await expect(page.getByRole("button", { name: "Avisos", exact: true })).toBeVisible();
  await page.reload();
  await expect(email).toBeChecked();

  await page.setViewportSize({ width: 320, height: 800 });
  await expect(email).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(320);
  expect((await analyzeAccessibility(page)).violations).toEqual([]);

  await email.uncheck();
  await save.click();
  await expect(save).toBeDisabled();
  expect(commands[1]).toEqual({ emailEnabled: false, noticeVersion: "wishlist-launch-email-v1" });
  await expect(page.getByRole("button", { name: "Avisos", exact: true })).toBeVisible();
  await email.check();
  await save.click();
  await expect(save).toBeDisabled();

  authenticated = false;
  await page.goto(`/baja-avisos#${capability}`);
  const button = page.getByRole("button", { name: "Dejar de recibir estos avisos" });
  await expect(button).toBeVisible();
  expect(withdrawals).toBe(0);
  await button.click();
  await expect(page.getByRole("status").filter({ hasText: "Ya no recibirás los avisos" })).toBeVisible();
  await expect(page).toHaveURL(/\/baja-avisos$/);
  expect(withdrawals).toBe(1);
  expect(enabled).toBe(false);
});
