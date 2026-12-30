import { expect, test, type Page } from "@playwright/test";

import { analyzeAccessibility } from "./fixtures/accessibility";
import type { GameSearchPage } from "../src/features/search/game-search-api";

const igdbHosts = new Set(["api.igdb.com", "igdb.com", "images.igdb.com", "www.igdb.com"]);

function trackProviderRequests(page: Page): string[] {
  const providerRequests: string[] = [];
  page.on("request", (browserRequest) => {
    const url = new URL(browserRequest.url());
    // The product's own attribution mark is same-origin, never a provider request.
    const productAsset = url.pathname.startsWith("/assets/providers/");
    if (igdbHosts.has(url.hostname) || (!productAsset && url.pathname.toLowerCase().includes("igdb"))) {
      providerRequests.push(browserRequest.url());
    }
  });
  return providerRequests;
}

function resultTitles(page: Page) {
  return page
    .getByRole("list", { name: "Resultados de la búsqueda" })
    .getByRole("heading", { level: 3 });
}

async function expectNoAccessibilityViolations(page: Page) {
  const results = await analyzeAccessibility(page);
  expect(results.violations).toEqual([]);
}

async function horizontalOverflow(page: Page) {
  return page.evaluate(
    () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
  );
}

async function search(page: Page, query: string) {
  // Typeahead suggestions reuse the endpoint with a five-item page; wait for the full search.
  const responsePromise = page.waitForResponse((response) => {
    const url = new URL(response.url());
    return url.pathname === "/api/v1/games" && url.searchParams.get("pageSize") !== "5";
  });
  const catalogueSearch = page.getByRole("combobox", { name: "Buscar juegos" });
  await catalogueSearch.fill(query);
  await catalogueSearch.press("Enter");
  return responsePromise;
}

test("the packaged catalogue search reads PostgreSQL through the same-origin API", async ({
  page,
}) => {
  const providerRequests = trackProviderRequests(page);

  await page.goto("/");
  // The home (#382) keeps the header's search as the catalogue's one entry.
  await expect(page.getByRole("heading", { level: 1, name: "Descubre tu próximo juego" })).toBeVisible();
  await page.getByRole("button", { name: "Buscar juegos" }).click();
  await page.getByRole("combobox", { name: "Buscar juegos" }).press("Enter");

  await expect(page).toHaveURL(/\/search$/);
  await expect(page.getByRole("heading", { level: 1, name: "Buscar juegos" })).toBeVisible();

  await test.step("no search runs until the visitor asks for one", async () => {
    await expect(
      page.getByText(
        "Escribe un título o un título alternativo, seguro que lo tenemos",
      ),
    ).toBeVisible();
    await expect(page.getByRole("list", { name: "Resultados de la búsqueda" })).toHaveCount(0);
  });

  await test.step("an exact canonical title returns its game with a compact summary", async () => {
    const response = await search(page, "Resident Evil Requiem");
    expect(response.status()).toBe(200);
    expect(response.request().resourceType()).toBe("fetch");

    const body = (await response.json()) as GameSearchPage;
    expect(body.page).toEqual({ number: 1, size: 6, totalItems: 1, totalPages: 1 });

    await expect(page).toHaveURL(/\/search\?q=Resident\+Evil\+Requiem$/);
    await expect(page.getByRole("heading", { level: 2, name: "Resultados" })).toBeFocused();
    await expect(page.getByRole("status")).toHaveText(
      "1 juego · Página 1 de 1",
    );
    await expect(
      page.getByRole("heading", { level: 1, name: "Resultados para «Resident Evil Requiem»" }),
    ).toBeVisible();
    await expect(resultTitles(page)).toHaveText(["Resident Evil Requiem"]);
    await expect(
      page.getByRole("list", { name: "Plataformas de Resident Evil Requiem" }).getByRole("listitem"),
    ).toHaveText(["PlayStation 5", "Windows PC"]);
    await expect(page.getByText("Lanzamiento: 2026")).toBeVisible();
  });

  await expectNoAccessibilityViolations(page);

  await test.step("a diacritic-free query matches the accented canonical title", async () => {
    await search(page, "ghost of yotei");

    await expect(resultTitles(page)).toHaveText(["Ghost of Yōtei"]);
  });

  await test.step("an approved alias matches and the match context is explained", async () => {
    await search(page, "the witcher 4");

    await expect(resultTitles(page)).toHaveText(["The Witcher IV"]);
    await expect(page.getByText("Coincidencia: The Witcher 4")).toBeVisible();
  });

  await test.step("a partial query matches on a word prefix", async () => {
    await search(page, "hollow kni");

    await expect(resultTitles(page)).toHaveText(["Hollow Knight: Silksong"]);
  });

  await test.step("an ambiguous query keeps every matching game separate", async () => {
    await search(page, "2");

    await expect(page.getByRole("status")).toHaveText(
      "2 juegos · Página 1 de 1",
    );
    await expect(resultTitles(page)).toHaveText([
      "Death Stranding 2: On the Beach",
      "Subnautica 2",
    ]);
  });

  await test.step("a title outside the bounded catalogue returns no result", async () => {
    const response = await search(page, "Elden Ring");
    const body = (await response.json()) as GameSearchPage;
    expect(body.items).toEqual([]);

    await expect(
      page.getByText(/No tenemos nada que coincida con .Elden Ring./),
    ).toBeVisible();
    await expect(resultTitles(page)).toHaveCount(0);
    await expect(page.getByRole("alert")).toHaveCount(0);
    await expectNoAccessibilityViolations(page);
  });

  await test.step("an alias that is not approved stays unsearchable", async () => {
    await search(page, "samus");

    await expect(resultTitles(page)).toHaveCount(0);
  });

  await test.step("pagination stays deterministic and shareable", async () => {
    await page.goto("/search?q=b&pageSize=2");

    await expect(page.getByRole("status")).toHaveText(
      "4 juegos · Página 1 de 2",
    );
    const firstPage = await resultTitles(page).allTextContents();

    await page.getByRole("link", { name: "Página siguiente" }).click();

    await expect(page).toHaveURL(/\/search\?q=b&page=2&pageSize=2$/);
    await expect(page.getByRole("heading", { level: 2, name: "Resultados" })).toBeFocused();
    await expect(page.getByRole("status")).toHaveText(
      "4 juegos · Página 2 de 2",
    );
    await expect(resultTitles(page)).toHaveCount(2);
    const secondPage = await resultTitles(page).allTextContents();
    expect(secondPage).not.toEqual(firstPage);
    expect(new Set([...firstPage, ...secondPage]).size).toBe(4);
  });

  await test.step("a shared result URL restores the same search", async () => {
    await page.goto("/search?q=the+witcher+4");

    await expect(resultTitles(page)).toHaveText(["The Witcher IV"]);
    await expect(page.getByRole("combobox", { name: "Buscar juegos" })).toHaveValue(
      "the witcher 4",
    );
  });

  await test.step("the search is keyboard operable end to end", async () => {
    await page.goto("/search");
    await page.getByRole("combobox", { name: "Buscar juegos" }).focus();
    await page.keyboard.type("pragmata");
    await page.keyboard.press("Enter");

    await expect(resultTitles(page)).toHaveText(["Pragmata"]);
    await page.keyboard.press("Tab");
    await expect(page.getByRole("link", { name: "Pragmata", exact: true })).toBeFocused();
  });

  await test.step("the search page works at phone, tablet and desktop sizes", async () => {
    for (const viewport of [
      { width: 320, height: 640 },
      { width: 768, height: 1024 },
      { width: 1440, height: 900 },
    ]) {
      await page.setViewportSize(viewport);
      await page.goto("/search?q=2");

      await expect(resultTitles(page)).toHaveCount(2);
      expect(await horizontalOverflow(page)).toBeLessThanOrEqual(0);
      await expectNoAccessibilityViolations(page);
    }
  });

  expect(providerRequests).toEqual([]);
});
