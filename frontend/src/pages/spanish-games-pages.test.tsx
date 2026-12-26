import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { homeFeatured } from "../test/home-api";
import { renderApp } from "../test/render-app";

const PS5 = "10000000-0000-4000-8000-000000000001";
const platforms = {
  items: [{ platformId: PS5, name: "PlayStation 5" }],
  genres: [{ genreId: "adventure", name: "Aventura" }],
};
const emptyPage = { number: 1, size: 24, totalItems: 0, totalPages: 0 };

function read(url: URL): object | null {
  switch (url.pathname.replace("/api/v1", "")) {
    case "/session": return { authenticated: false };
    case "/platforms": return platforms;
    case "/featured-releases/current-year":
    case "/featured-releases": {
      const month = url.searchParams.get("month") ?? "2026-12";
      const year = url.pathname.endsWith("current-year");
      return {
        evaluatedOn: "2026-12-25", selection: homeFeatured.selection,
        ...(year
          ? { window: { from: "2026-01-01", to: "2026-12-31" } }
          : { granularity: "month", month, navigation: {}, window: { from: `${month}-01`, to: `${month}-28` } }),
        items: homeFeatured.items,
      };
    }
    case "/platform-upcoming-highlights": return {
      platforms: [], evaluatedOn: "2026-12-25", window: { from: "2026-12-25", to: "2027-06-24" },
      selection: { status: "no_qualifying_releases" }, items: [],
    };
    case "/releases": return {
      evaluatedOn: "2026-12-25",
      window: { from: url.searchParams.get("from"), to: url.searchParams.get("to") },
      activeFilters: { platformIds: [], regionIds: [] },
      availableFilters: { platforms: platforms.items, regions: [] },
      items: [], page: emptyPage,
    };
    case "/platform-games": return {
      platforms: [], availableFilters: { genres: platforms.genres, earliestYear: 1992, latestYear: 2027 },
      items: [], page: emptyPage,
    };
    case "/game-rankings": return { source: "igdb_players", minimumRatings: 150, items: [], page: emptyPage };
    default: return null;
  }
}

function stubApi() {
  const requested: URL[] = [];
  vi.stubGlobal("fetch", vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const url = new URL(input instanceof Request ? input.url : String(input), "http://localhost");
    requested.push(url);
    const body = read(url);
    return body === null ? new Response(null, { status: 404 }) : Response.json(body);
  }));
  return (path: string) => requested.filter(({ pathname }) => pathname === `/api/v1${path}`);
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-12-25T10:00:00Z"));
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe("Videojuegos españoles (#614)", () => {
  it.each([
    ["/videojuegos-espanoles", "Destacados", "Videojuegos españoles de 2026", "/featured-releases/current-year"],
    ["/videojuegos-espanoles?month=2026-06", "Destacados", "Videojuegos españoles de junio de 2026", "/featured-releases"],
    ["/videojuegos-espanoles/proximos", "Próximos", "Próximos videojuegos españoles", "/platform-upcoming-highlights"],
    ["/videojuegos-espanoles/lanzamientos", "Lanzamientos", "Lanzamientos de videojuegos españoles", "/releases"],
    ["/videojuegos-espanoles/catalogo", "Catálogo", "Catálogo de videojuegos españoles", "/platform-games"],
    ["/videojuegos-espanoles/topometro", "TOPómetro", "Mejores videojuegos españoles", "/game-rankings"],
    ["/videojuegos-espanoles/topometro?year=2024", "TOPómetro", "Mejores videojuegos españoles de 2024", "/game-rankings"],
  ])("reads %s through the Spanish scope only", async (path, view, title, endpoint) => {
    const requests = stubApi();
    renderApp(path);

    const heading = await screen.findByRole("heading", { level: 1, name: title });
    expect(heading).toBeVisible();
    await waitFor(() => expect(document.title).toBe(`${title} · Gameómetro`));
    const views = screen.getByRole("navigation", { name: "Videojuegos españoles" });
    expect(within(views).getAllByRole("link").map((link) => link.textContent))
      .toEqual(["Destacados", "Próximos", "Lanzamientos", "Catálogo", "TOPómetro"]);
    expect(within(views).getByRole("link", { name: view })).toHaveAttribute("aria-current", "page");
    expect(requests(endpoint).length).toBeGreaterThan(0);
    for (const url of requests(endpoint)) expect(url.searchParams.get("spanishOnly")).toBe("true");
    expect(screen.getByText("¿Qué es un videojuego español para Gameómetro?")).toBeVisible();
  });

  it("filters Destacados by genre and keeps the period and the scope", async () => {
    const requests = stubApi();
    const { router } = renderApp("/videojuegos-espanoles?month=2026-06");
    await screen.findByRole("heading", { level: 1, name: "Videojuegos españoles de junio de 2026" });
    const user = userEvent.setup();
    await user.click(await screen.findByRole("combobox", { name: /Género/ }));
    await user.click(await screen.findByRole("option", { name: "Aventura" }));

    await waitFor(() => expect(router.state.location.search).toBe("?month=2026-06&genreId=adventure"));
    expect(router.state.location.pathname).toBe("/videojuegos-espanoles");
    await waitFor(() => expect(requests("/featured-releases").at(-1)?.search).toContain("genreId=adventure"));
    expect(requests("/featured-releases").at(-1)?.searchParams.get("spanishOnly")).toBe("true");
  });

  it("moves Lanzamientos by month, across the year and as a whole year", async () => {
    const requests = stubApi();
    const { router } = renderApp("/videojuegos-espanoles/lanzamientos");
    const user = userEvent.setup();
    const periods = await screen.findByRole("navigation", { name: "Mes y año de los lanzamientos" });
    await waitFor(() => expect(requests("/releases").at(-1)?.search).toContain("from=2026-12-01&to=2026-12-31"));
    expect(within(periods).getByRole("link", { name: "Diciembre 2026" })).toHaveAttribute("aria-current", "true");

    await user.click(within(periods).getByRole("link", { name: "Mes siguiente: Enero 2027" }));
    expect(router.state.location.search).toBe("?month=2027-01");
    await user.click(await within(periods).findByRole("link", { name: "Todo 2027" }));
    expect(router.state.location.search).toBe("?year=2027");
    await waitFor(() => expect(requests("/releases").at(-1)?.search).toContain("from=2027-01-01&to=2027-12-31"));
    // 2027 is the catalogue's last Spanish year, so there is no year after it.
    expect(within(periods).getByRole("link", { name: "Año siguiente" })).toHaveAttribute("aria-disabled", "true");
    await user.click(within(periods).getByRole("combobox", { name: /Año/ }));
    const years = within(await within(periods).findByRole("listbox", { name: "Año" })).getAllByRole("option");
    expect(years).toHaveLength(36);
    expect(years[0]).toHaveTextContent("2027");
    expect(years.at(-1)).toHaveTextContent("1992");
    await user.keyboard("{Escape}");
    await user.click(within(periods).getByRole("link", { name: "Mes actual" }));
    expect(router.state.location.search).toBe("");
  });

  it("offers a way on from a ranking without enough votes", async () => {
    stubApi();
    renderApp("/videojuegos-espanoles/topometro?year=2024");
    expect(await screen.findByRole("heading", { level: 2, name: /Ningún videojuego español/ })).toBeVisible();
    expect(screen.getByRole("link", { name: "Ver todos los videojuegos españoles" }))
      .toHaveAttribute("href", "/videojuegos-espanoles/catalogo");
  });

  it("drops no filter silently: a week address opens the section's year", async () => {
    stubApi();
    const { router } = renderApp("/videojuegos-espanoles?week=2026-W42");
    expect(await screen.findByRole("heading", { level: 1, name: "Videojuegos españoles de 2026" })).toBeVisible();
    await waitFor(() => expect(router.state.location.search).toBe(""));
  });
});
