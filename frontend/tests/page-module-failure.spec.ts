import { expect, test, type Page } from "@playwright/test";

const ABOUT_CHUNK = /\/assets\/build\/about-page-[^/]+\.js$/;
const robots = (page: Page) => page.locator('head meta[name="robots"][content="noindex"]');

test.describe("a page whose module does not load", () => {
  test("opens once the module arrives on a retry", async ({ page }) => {
    let requests = 0;
    await page.route(ABOUT_CHUNK, (route) => {
      requests += 1;
      // The answer the production edge gives past its per-address limit.
      return requests === 1
        ? route.fulfill({ status: 429, contentType: "text/html", body: "Demasiadas solicitudes" })
        : route.fallback();
    });

    await page.goto("/sobre-gameometro");

    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByRole("heading", { name: "No hemos podido abrir esta página" })).toHaveCount(0);
    await expect(robots(page)).toHaveCount(0);
    expect(requests).toBeGreaterThan(1);
  });

  test("shows a recoverable notice that crawlers do not index", async ({ page }) => {
    await page.route(ABOUT_CHUNK, (route) => route.fulfill({ status: 404 }));

    await page.goto("/sobre-gameometro");

    const heading = page.getByRole("heading", { level: 1, name: "No hemos podido abrir esta página" });
    await expect(heading).toBeVisible();
    await expect(page.getByRole("banner")).toBeVisible();
    await expect(page.getByText(/Unexpected Application Error|dynamically imported/)).toHaveCount(0);
    await expect(robots(page)).toHaveCount(1);

    await page.unroute(ABOUT_CHUNK);
    await page.getByRole("button", { name: "Recargar la página" }).click();
    await expect(heading).toHaveCount(0);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(robots(page)).toHaveCount(0);
  });
});
