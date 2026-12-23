import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { components } from "../shared/api/generated/schema";
import { renderApp } from "../test/render-app";

type Award = components["schemas"]["GameOfTheYear"];
type Edition = NonNullable<Award["edition"]>;
type Nominee = Edition["nominees"][number];
type Game = NonNullable<Nominee["game"]>;

const attribution = { label: "IGDB", sourceUrl: "https://www.igdb.com/games/a-game" };

function nominee(index: number, title: string, overrides: Partial<Nominee> = {}, game: Partial<Game> = {}): Nominee {
  const gameId = `c0000000-0000-4000-8000-00000000000${index}`;
  return {
    winner: index === 0,
    title,
    game: {
      gameId,
      slug: `juego-${index}`,
      primaryCover: { kind: "fallback", url: "/assets/covers/fallback.svg", alternativeText: "Portada no disponible", attribution: null },
      image: {
        kind: "artwork", presentation: "fill", url: "https://images.igdb.com/full.jpg",
        compactUrl: "https://images.igdb.com/compact.jpg", alternativeText: "", attribution,
      },
      imagePosition: 66,
      scores: {
        community: { status: "available", mean: 8.3, count: 4 },
        external: { source: "igdb", kind: "player", value: 9.5, scale: 10, count: 1413, attribution, observedAt: "2026-12-20T00:00:00Z" },
      },
      ratingEligibility: { eligible: true, reason: "ELIGIBLE_RELEASE_FOUND", evaluatedOn: "2026-12-23" },
      ...game,
    },
    ...overrides,
  };
}

function award(year: number, edition: Partial<Edition> = {}): Award {
  return {
    years: [2026, 2025, 2024],
    edition: {
      year,
      status: "awarded",
      sourceUrl: "https://thegameawards.com/winners/game-of-the-year",
      nominees: [nominee(0, `Ganador de ${year}`), nominee(1, "Finalista Uno"), nominee(2, "Finalista Dos")],
      ...edition,
    },
  };
}

function stub(respond: (year: string | null) => Award | Response) {
  const years: (string | null)[] = [];
  vi.stubGlobal("fetch", vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const url = new URL(input instanceof Request ? input.url : String(input), "http://localhost");
    if (url.pathname === "/api/v1/game-of-the-year") {
      years.push(url.searchParams.get("year"));
      const answer = respond(url.searchParams.get("year"));
      return answer instanceof Response ? answer : Response.json(answer);
    }
    if (url.pathname === "/api/v1/session") return Response.json({ authenticated: false });
    return Response.json({}, { status: 404 });
  }));
  return years;
}

const problem = (status: number, code: string) =>
  Response.json({ type: "about:blank", title: "x", status, code, correlationId: "ref-1" }, { status });

afterEach(() => vi.unstubAllGlobals());

describe("Game of the Year", () => {
  it("puts the winner over its nominees, each with both scores and its rating", async () => {
    stub(() => award(2026));
    renderApp("/goty");

    expect(await screen.findByRole("heading", { level: 1, name: /GOTY 2026.*The Game Awards/ })).toBeVisible();
    const winner = screen.getByRole("region", { name: "Ganador de 2026" });
    expect(within(winner).getByText("Ganador del GOTY")).toBeVisible();
    const scores = within(winner).getByRole("list", { name: "Puntuaciones de Ganador de 2026" });
    expect(scores).toHaveTextContent("8,3/10");
    expect(scores).toHaveTextContent("9,5/10");
    expect(scores).toHaveTextContent("1.413 valoraciones");
    expect(within(winner).getByRole("link", { name: "Ganador de 2026" }))
      .toHaveAttribute("href", "/games/c0000000-0000-4000-8000-000000000000/juego-0");

    const nominees = screen.getByRole("region", { name: "Nominados" });
    expect(within(nominees).getAllByRole("heading", { level: 3 }).map((title) => title.textContent))
      .toEqual(["Finalista Uno", "Finalista Dos"]);
    expect(within(nominees).getAllByRole("button", { name: /^Puntuar / })).toHaveLength(2);
    expect(screen.getByRole("link", { name: "The Game Awards" }))
      .toHaveAttribute("href", "https://thegameawards.com/winners/game-of-the-year");
    expect(document.title).toBe("GOTY 2026 · Gameómetro");
  });

  it("moves between editions from the year list, with one address for the newest", async () => {
    const user = userEvent.setup();
    const asked = stub((year) => award(Number(year ?? 2026)));
    const { router } = renderApp("/goty");

    const years = await screen.findByRole("combobox", { name: /Edición/ });
    await user.click(years);
    expect(screen.getAllByRole("option").map((option) => option.textContent?.slice(0, 4))).toEqual(["2026", "2025", "2024"]);
    await user.click(screen.getByRole("option", { name: "2024" }));
    expect(await screen.findByRole("region", { name: "Ganador de 2024" })).toBeVisible();
    expect(router.state.location.pathname).toBe("/goty/2024");
    expect(document.title).toBe("GOTY 2024 · Gameómetro");

    await user.click(screen.getByRole("combobox", { name: /Edición/ }));
    await user.click(screen.getByRole("option", { name: "2026" }));
    await waitFor(() => expect(router.state.location.pathname).toBe("/goty"));
    expect(asked).toEqual([null, "2024"]);
  });

  it("opens the rating of the winner as such, never as a ranked position", async () => {
    const user = userEvent.setup();
    stub(() => award(2026));
    renderApp("/goty");
    const rate = await screen.findByRole("button", { name: "Puntuar Ganador de 2026" });
    await user.click(rate);
    const dialog = await screen.findByRole("dialog");
    expect(dialog).toHaveTextContent("Ganador del GOTY 2026");
    expect(dialog).not.toHaveTextContent("Puesto");
    await user.click(within(dialog).getByRole("button", { name: /Cerrar/ }));
    await waitFor(() => expect(rate).toHaveFocus());
  });

  it("names the nominees while the winner is unknown, and says when neither is announced", async () => {
    stub((year) => year === "2025"
      ? award(2025, { status: "nominees_pending", nominees: [] })
      : award(2026, { status: "winner_pending", nominees: [nominee(1, "Finalista Uno"), nominee(2, "Finalista Dos")] }));
    const { router } = renderApp("/goty");
    expect(await screen.findByText("El ganador se anunciará en la gala de The Game Awards.")).toBeVisible();
    expect(screen.queryByText("Ganador del GOTY")).not.toBeInTheDocument();
    await router.navigate("/goty/2025");
    expect(await screen.findByRole("heading", { name: "Los nominados todavía no se han anunciado" })).toBeVisible();
    expect(screen.queryByRole("region", { name: "Nominados" })).not.toBeInTheDocument();
  });

  it("keeps a nominee the catalogue lacks and one that cannot be rated yet", async () => {
    stub(() => award(2026, { nominees: [
      nominee(0, "Ganador"),
      { winner: false, title: "Fuera del catálogo" },
      nominee(2, "Sin lanzar", {}, { scores: { community: { status: "no_ratings", mean: null, count: 0 } }, ratingEligibility: { eligible: false, reason: "RELEASE_NOT_OCCURRED", evaluatedOn: "2026-12-23" } }),
    ] }));
    renderApp("/goty");
    const nominees = within(await screen.findByRole("region", { name: "Nominados" }));
    const slice = (name: string) => nominees.getAllByRole("listitem")
      .find((item) => within(item).queryByRole("heading", { name }) !== null) ?? document.body;
    const missing = slice("Fuera del catálogo");
    const unreleased = slice("Sin lanzar");
    expect(missing).toHaveTextContent("Todavía no está en nuestro catálogo");
    expect(within(missing).queryByRole("link")).not.toBeInTheDocument();
    expect(within(missing).queryByRole("button")).not.toBeInTheDocument();
    expect(unreleased).toHaveTextContent("Sin nota todavía");
    expect(within(unreleased).queryByRole("button")).not.toBeInTheDocument();
  });

  it("explains an empty section, an unknown year and a failure it can retry", async () => {
    const user = userEvent.setup();
    let failing = true;
    stub((year) => {
      if (year === "2010") return problem(404, "GAME_OF_THE_YEAR_EDITION_NOT_FOUND");
      if (year === "2025") return failing ? problem(500, "INTERNAL_ERROR") : award(2025);
      return { years: [] };
    });
    const { router } = renderApp("/goty");
    expect(await screen.findByRole("heading", { name: "Todavía no hay ninguna edición del GOTY" })).toBeVisible();
    await router.navigate("/goty/2010");
    expect(await screen.findByRole("heading", { name: "No tenemos el GOTY 2010" })).toBeVisible();
    expect(screen.getByRole("link", { name: "Ver la última edición" })).toHaveAttribute("href", "/goty");
    await router.navigate("/goty/2025");
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Referencia para soporte: ref-1");
    failing = false;
    await user.click(within(alert).getByRole("button", { name: "Reintentar" }));
    expect(await screen.findByRole("region", { name: "Ganador de 2025" })).toBeVisible();
  });
});
