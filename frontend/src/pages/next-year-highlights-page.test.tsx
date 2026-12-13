import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import { NEXT_YEAR_HIGHLIGHTS_PATH } from "../features/releases/featured-search";
import type { components } from "../shared/api/generated/schema";
import { renderApp } from "../test/render-app";

type Highlights = components["schemas"]["NextYearHighlights"];
type Game = Highlights["items"][number];

function game(index: number): Game {
  const gameId = `game-${index}`;
  return {
    gameId,
    slug: gameId,
    canonicalTitle: `Juego ${index}`,
    primaryCover: { kind: "fallback", url: "/assets/covers/fallback.svg", alternativeText: "Portada no disponible", attribution: null },
    featuredImage: {
      kind: "fallback", presentation: "fill", url: "/assets/featured/fallback.svg",
      compactUrl: "/assets/featured/fallback.svg", alternativeText: "Imagen no disponible", attribution: null,
    },
    releases: [{
      releaseId: `release-${index}`,
      gameId,
      platform: { platformId: "platform-pc", name: "Windows PC" },
      region: { regionId: "worldwide", name: "Mundial" },
      releaseDate: { precision: "year", value: "2028" },
      stage: "full_release",
      status: "announced",
      provenance: { sourceKind: "external_provider", sourceName: "IGDB", sourceEntityType: "release_date" },
      verificationLevel: "provider_only",
      reviewStatus: "not_required",
    }],
  };
}

function highlights(items: Game[]): Highlights {
  return {
    evaluatedOn: "2027-01-01",
    window: { from: "2028-01-01", to: "2028-12-31" },
    selection: items.length === 0
      ? { status: "no_qualifying_releases" }
      : { status: "ranked", popularityFreshness: "fresh", popularityObservedAt: "2027-01-01T04:00:00Z" },
    items,
  };
}

function stubRead(...responses: Array<Highlights | Response>) {
  vi.stubGlobal("fetch", vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const url = new URL(input instanceof Request ? input.url : String(input), "http://localhost");
    if (!url.pathname.endsWith("/next-year-highlights")) return Response.json({ authenticated: false });
    const next = responses.shift();
    return next instanceof Response ? next : Response.json(next);
  }));
}

afterEach(() => vi.unstubAllGlobals());

describe("next-year highlights", () => {
  it("uses the API year, one lead, six cards and eight unnumbered rows with Wishlist actions", async () => {
    stubRead(highlights(Array.from({ length: 15 }, (_, index) => game(index + 1))));
    renderApp(NEXT_YEAR_HIGHLIGHTS_PATH);

    expect(await screen.findByRole("heading", { name: "Más esperados de 2028", level: 1 })).toBeVisible();
    expect(screen.getByRole("heading", { name: "Juego 1", level: 2 })).toBeVisible();
    const others = screen.getByRole("region", { name: "Más juegos esperados" });
    const cards = within(others).getByRole("list", { name: "Tarjetas de juegos esperados" });
    const rows = within(others).getByRole("list", { name: "Resto de juegos esperados" });
    expect(within(cards).getAllByRole("listitem")).toHaveLength(6);
    expect(within(rows).getAllByRole("listitem")).toHaveLength(8);
    expect(rows.tagName).toBe("UL");
    expect(screen.queryByText("También entre los más esperados")).not.toBeInTheDocument();
    expect(screen.queryByRole("navigation", { name: "Periodo de Destacados" })).not.toBeInTheDocument();
    expect(await screen.findAllByRole("link", { name: /La quiero: Juego .+iniciar sesión/ })).toHaveLength(15);
    expect(screen.getByRole("link", { name: "La quiero: Juego 15 (iniciar sesión)" }))
      .toHaveAttribute("href", `/auth/start?returnTo=${encodeURIComponent(NEXT_YEAR_HIGHLIGHTS_PATH)}`);
    expect(screen.getByRole("link", { name: "Ver todos los lanzamientos de 2028" }))
      .toHaveAttribute("href", "/lanzamientos?from=2028-01-01&to=2028-12-31&includeApproximateDates=true");
  });

  it("always opens the general edition, including from former Indie links", async () => {
    const requests: string[] = [];
    vi.stubGlobal("fetch", vi.fn<typeof fetch>().mockImplementation(async input => {
      const url = new URL(input instanceof Request ? input.url : String(input), "http://localhost");
      if (!url.pathname.endsWith("/next-year-highlights")) return Response.json({ authenticated: false });
      requests.push(url.search);
      return Response.json(highlights([game(url.searchParams.has("indieOnly") ? 16 : 1)]));
    }));
    renderApp(NEXT_YEAR_HIGHLIGHTS_PATH + "?indie=true");
    await screen.findByRole("heading", { name: "Juego 1" });
    expect(screen.queryByRole("checkbox", { name: "Solo indies" })).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Más esperados de 2028" })).toBeVisible();
    expect(requests).toEqual([""]);
  });

  it("offers a retry after an error and explains an empty selection", async () => {
    stubRead(new Response(null, { status: 500 }), highlights([]));
    const user = userEvent.setup();
    renderApp(NEXT_YEAR_HIGHLIGHTS_PATH);

    const alert = await screen.findByRole("alert");
    await user.click(within(alert).getByRole("button", { name: "Reintentar" }));
    expect(await screen.findByRole("heading", { name: "Aún no hay destacados para 2028" })).toBeVisible();
    expect(screen.queryByRole("list", { name: "Resto de juegos esperados" })).not.toBeInTheDocument();
  });
});
