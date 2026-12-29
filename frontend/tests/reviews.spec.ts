import { expect, test, type Page } from "@playwright/test";

import { analyzeAccessibility } from "./fixtures/accessibility";
import type { components } from "../src/shared/api/generated/schema";
import { gameDetailsFixture } from "../src/test/game-details-fixture";

/**
 * Written reviews (#541) against a scripted same-origin BFF. Component tests own the commands; this
 * spec owns what only a browser shows: the section's place and reflow, the way down from the score,
 * the top layer, focus and automated accessibility, at a desktop and the narrowest phone width.
 */

type Schemas = components["schemas"];
const details = gameDetailsFixture();
const gamePath = `/games/${details.gameId}/${details.slug}`;
const text =
  "Entré por el dibujo y me quedé por el mapa. Cada zona tiene su propio ánimo y hay un momento en que dejas de mirar el objetivo.\n\nEl arranque es lento, pero después se abre de verdad.";

const reviews: Schemas["GameReview"][] = [
  { reviewId: "50000000-0000-4000-8000-000000000001", author: { alias: "marea-baja", profilePublic: true }, text,
    containsSpoilers: false, score: 10, publishedAt: "2026-12-26T10:00:00Z" },
  { reviewId: "50000000-0000-4000-8000-000000000002", author: { alias: "Kintaro87", profilePublic: false },
    text: `${text} ${"largo".repeat(40)}`, containsSpoilers: false, score: 7.5, publishedAt: "2026-12-19T10:00:00Z",
    editedAt: "2026-12-20T10:00:00Z" },
  { reviewId: "50000000-0000-4000-8000-000000000003", author: { alias: "nora-pixel", profilePublic: false }, text,
    containsSpoilers: true, publishedAt: "2026-12-02T10:00:00Z" },
];

const hidden: Schemas["PersonalReview"] = {
  reviewId: "50000000-0000-4000-8000-000000000009", gameId: details.gameId, text, containsSpoilers: false, showScore: true,
  status: "hidden", publiclyVisible: false,
  moderation: { reason: "spoilers", note: "Cuenta el final.", decidedAt: "2026-12-20T10:00:00Z" },
  createdAt: "2026-12-19T10:00:00Z", updatedAt: "2026-12-20T10:00:00Z", entityTag: '"v1"',
};

async function install(page: Page, { signedIn = false, own = null, items = reviews }: {
  signedIn?: boolean; own?: Schemas["PersonalReview"] | null; items?: typeof reviews;
} = {}) {
  const game = gameDetailsFixture();
  game.ratingStatistics = {
    status: "available", mean: 8.8, count: 12, platforms: [],
    distribution: { "1": 0, "2": 0, "3": 0, "4": 0, "5": 0, "6": 0, "7": 2, "8": 2, "9": 4, "10": 4 },
  };
  game.ratingEligibility = { eligible: true, reason: "ELIGIBLE_RELEASE_FOUND", evaluatedOn: "2026-12-28" };
  await page.route("**/api/v1/**", (route) => route.fulfill({ status: 404, json: { code: "RESOURCE_NOT_FOUND" } }));
  await page.route("**/api/v1/session", (route) =>
    route.fulfill({ json: signedIn ? { authenticated: true, csrfToken: "browser-csrf" } : { authenticated: false } }));
  await page.route("**/api/v1/games/*", (route) => route.fulfill({ json: game }));
  await page.route("**/api/v1/games/*/reviews?*", (route) => route.fulfill({ json: {
    items, page: { number: 1, size: 10, totalItems: items.length ? 12 : 0, totalPages: items.length ? 2 : 0 },
  } }));
  await page.route("**/api/v1/me/reviews/*", (route) => own === null
    ? route.fulfill({ status: 404, json: { code: "REVIEW_NOT_FOUND" } }) : route.fulfill({ json: own }));
  await page.route("**/api/v1/me/public-profile", (route) =>
    route.fulfill({ json: { published: false, shareRatings: false, shareWishlist: false, shareAvatar: false } }));
  await page.route("**/api/v1/reviews/*/reports", (route) => route.fulfill({ status: 204 }));
}

async function expectSoundLayout(page: Page) {
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBe(0);
  expect((await analyzeAccessibility(page)).violations).toEqual([]);
}

for (const viewport of [{ width: 1320, height: 900 }, { width: 320, height: 720 }]) {
  test.describe(`written reviews at ${viewport.width}px`, () => {
    test.use({ viewport });

    test("close the page and are one step from the community score", async ({ page }) => {
      await install(page);
      await page.goto(gamePath);
      const section = page.getByRole("region", { name: "Reseñas" });
      await page.getByRole("link", { name: "Leer 12 reseñas" }).click();
      await expect(section.getByRole("heading", { name: "Reseñas" })).toBeInViewport();
      await expect(section.getByRole("listitem")).toHaveCount(3);
      const [information, own] = await Promise.all([
        page.getByRole("region", { name: "Fechas y plataformas" }).boundingBox(), section.boundingBox(),
      ]);
      expect(own?.y).toBeGreaterThan((information?.y ?? Infinity) + (information?.height ?? 0));
      await section.getByRole("button", { name: /^Mostrar spoilers/u }).click();
      await expect(section.getByRole("button", { name: /^Mostrar spoilers/u })).toHaveCount(0);
      await expectSoundLayout(page);
    });

    test("report from a modal sheet that returns the focus", async ({ page }) => {
      await install(page);
      await page.goto(gamePath);
      const trigger = page.getByRole("button", { name: "Denunciar la reseña de @Kintaro87" });
      await trigger.click();
      const dialog = page.getByRole("dialog", { name: "Denunciar reseña de @Kintaro87" });
      await dialog.getByRole("radio", { name: "Spoilers sin aviso" }).check();
      await expectSoundLayout(page);
      await page.keyboard.press("Escape");
      await expect(dialog).toHaveCount(0);
      await expect(trigger).toBeFocused();
      await trigger.click();
      await dialog.getByRole("radio", { name: "Spoilers sin aviso" }).check();
      await dialog.getByRole("button", { name: "Enviar denuncia" }).click();
      await expect(page.getByText("Gracias. Revisaremos la denuncia.")).toBeVisible();
    });

    test("write in place, choosing an alias, and never leave a draft without asking", async ({ page }) => {
      await install(page, { signedIn: true, items: [] });
      await page.goto(gamePath);
      await page.getByRole("button", { name: "Escribir reseña" }).click();
      await page.getByRole("textbox", { name: "Alias con el que firmas" }).fill("luna");
      const draft = page.getByRole("textbox", { name: /^Texto de la reseña/u });
      await draft.fill(text);
      await expect(page.getByRole("button", { name: "Enviar reseña" })).toBeEnabled();
      await expectSoundLayout(page);
      await page.getByRole("link", { name: /^Volver a/u }).click();
      const dialog = page.getByRole("dialog", { name: "¿Descartar lo que has escrito?" });
      await dialog.getByRole("button", { name: "Seguir escribiendo" }).click();
      await expect(draft).toHaveValue(text);
      expect(new URL(page.url()).pathname).toBe(gamePath);
    });

    test("tell only the author why a review is hidden", async ({ page }) => {
      await install(page, { signedIn: true, own: hidden });
      await page.goto(gamePath);
      const own = page.getByRole("article", { name: "Tu reseña" });
      await expect(own).toContainText("Motivo: spoilers sin aviso. Cuenta el final.");
      await own.scrollIntoViewIfNeeded();
      await expectSoundLayout(page);
    });

    test("wait for the operator with both versions and the reasons", async ({ page }) => {
      await install(page, { signedIn: true });
      await page.route("**/api/v1/admin/catalogue/synchronization", (route) => route.fulfill({ json: { recentRuns: [] } }));
      await page.route("**/api/v1/admin/catalogue/review-held-terms", (route) =>
        route.fulfill({ json: { terms: ["timo"], revision: 1 } }));
      const waiting: Schemas["ModeratedReview"] = {
        reviewId: "50000000-0000-4000-8000-000000000001",
        game: { gameId: details.gameId, slug: details.slug, title: details.canonicalTitle },
        author: { alias: "luna", profilePublic: false }, status: "pending", publiclyVisible: true, hidden: false,
        publishedText: { text, containsSpoilers: false }, draft: { text: `${text} Más.`, containsSpoilers: true },
        holdReasons: ["new_author", "link"],
        openReports: [{ reason: "spam", details: "Anuncia una tienda.", reportedAt: "2026-12-20T10:00:00Z" }],
        createdAt: "2026-12-19T10:00:00Z", updatedAt: "2026-12-20T10:00:00Z", entityTag: '"v1"',
      };
      await page.route("**/api/v1/admin/catalogue/reviews?*", (route) =>
        route.fulfill({ json: { items: [waiting], page: { number: 1, size: 20, totalItems: 1, totalPages: 1 } } }));
      await page.goto("/administracion/catalogo?tab=resenas");
      await page.getByRole("button", { name: /^Rechazar la reseña/u }).click();
      await expect(page.getByRole("combobox", { name: "Motivo" })).toBeFocused();
      await expectSoundLayout(page);
    });
  });
}
