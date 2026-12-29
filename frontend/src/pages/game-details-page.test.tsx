import { fireEvent, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { GameDetails } from "../features/game-details/game-details-api";
import { emptyReviewPage, gameDetailsFixture } from "../test/game-details-fixture";
import { renderApp } from "../test/render-app";

const path =
  "/games/30000000-0000-4000-8000-000000000005/resident-evil-requiem";
afterEach(() => vi.unstubAllGlobals());
function requestUrl(input: unknown): string {
  if (input instanceof Request) return input.url;
  if (input instanceof URL) return input.toString();
  return String(input);
}

// The header reads BFF session state, so tests route by URL rather than assuming the
// only network call is the public game read.
function serve(game = gameDetailsFixture()) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: unknown) => {
      const url = requestUrl(input);
      if (url.includes("/api/v1/session")) {
        return Response.json({ authenticated: false });
      }
      if (url.includes("/api/v1/web-analytics")) return Response.json({});
      if (url.includes("/auth/rating-intent")) {
        return new Response(null, { status: 404 });
      }
      if (url.includes("/reviews")) return Response.json(emptyReviewPage());
      return Response.json(game);
    }),
  );
}

function gameRequests() {
  return vi
    .mocked(fetch)
    .mock.calls.map((call) => call[0])
    .filter(
      (input): input is Request =>
        input instanceof Request && input.url.includes("/api/v1/games/") && !input.url.includes("/reviews"),
    );
}

const releasesBlock = () => screen.getByRole("region", { name: "Fechas y plataformas" });
/** The presented records: the items of the block's first list, not their flags or the disclosure. */
const releaseRows = () => {
  const [list] = within(releasesBlock()).getAllByRole("list");
  if (!list) throw new Error("The release list is missing");
  return within(list)
    .getAllByRole("listitem")
    .filter((row) => row.parentElement === list);
};
const readingButton = () => screen.getByRole("button", { name: /^Tu puntuación/ });

function credited(game = gameDetailsFixture()) {
  game.developers = [
    { companyId: "company-a", name: "Capcom Development Division 1" },
    { companyId: "company-b", name: "Studio B" },
  ];
  game.publishers = [{ companyId: "company-c", name: "Capcom" }];
  game.genres = [
    { genreId: "genre-adventure", name: "Adventure" },
    { genreId: "genre-shooter", name: "Shooter" },
  ];
  game.gameModes = [{ gameModeId: "mode-single", name: "Single player" }];
  return game;
}

function oneCommunityVote(): GameDetails["ratingStatistics"] {
  return {
    status: "available",
    mean: 7,
    count: 1,
    distribution: { "1": 0, "2": 0, "3": 0, "4": 0, "5": 0, "6": 0, "7": 1, "8": 0, "9": 0, "10": 0 },
    platforms: [],
  };
}

function igdbScore(): NonNullable<GameDetails["externalScore"]> {
  return {
    source: "igdb",
    kind: "player",
    value: 7.8,
    scale: 10,
    count: 1,
    attribution: {
      label: "Jugadores IGDB",
      sourceUrl: "https://www.igdb.com/games/resident-evil-requiem",
    },
    observedAt: "2026-08-01T10:00:00Z",
  };
}

describe("public game details", () => {
  it("announces loading while the requested game is pending", () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(() => new Promise<Response>(() => {})),
    );
    renderApp(path);
    expect(screen.getByRole("status")).toHaveTextContent("Cargando el juego");
    expect(screen.queryByText("Sé el primero en puntuar este juego")).not.toBeInTheDocument();
  });
  it.each([
    ["NO_COMMERCIAL_RELEASE", "Puntuación no disponible: Aún no tenemos un lanzamiento"],
    ["RELEASE_NOT_OCCURRED", "Puntuación no disponible: Aún no ha salido"],
    ["RELEASE_CANCELLED", "Puntuación no disponible: Juego cancelado"],
    ["RELEASE_DATE_UNCERTAIN", "Puntuación no disponible: Fecha incierta"],
    ["RELEASE_REVIEW_REQUIRED", "Puntuación no disponible: El juego necesita revisión"],
  ] as const)("does not invite a first rating when eligibility is %s", async (reason, message) => {
    const game = gameDetailsFixture();
    game.ratingEligibility = { ...game.ratingEligibility, eligible: false, reason };
    serve(game);
    renderApp(path);

    const community = await screen.findByRole("region", { name: "Puntuación de la comunidad" });
    expect(within(community).getByText("Aún no se puede puntuar")).toBeVisible();
    expect(within(community).queryByText("Sé el primero en puntuar este juego")).not.toBeInTheDocument();
    expect(readingButton()).toHaveAttribute("aria-disabled", "true");
    expect(readingButton()).toHaveAccessibleDescription(message);
  });

  it("uses product identity and keeps the community reading apart from the visitor's own", async () => {
    serve();
    renderApp(path);
    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Resident Evil Requiem",
      }),
    ).toBeVisible();
    // The same title the server wrote, so a crawler running JavaScript keeps it (#537).
    expect(document.title).toBe("Resident Evil Requiem · Gameómetro");
    const community = screen.getByRole("region", { name: "Puntuación de la comunidad" });
    expect(within(community).getByText("Sin puntuación todavía")).toBeVisible();
    expect(within(community).getByText("Sé el primero en puntuar este juego")).toBeVisible();
    // No mean, no temperature: the band never stands in for a missing score.
    expect(screen.queryByText(/^Temperatura:/)).not.toBeInTheDocument();
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
    expect(screen.queryByText("Seguir")).not.toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Tu puntuación" })).toBeInTheDocument();
    // Eligibility is expressed by the available reading, not a separate block.
    expect(readingButton()).not.toHaveAttribute("aria-disabled");
    expect(
      screen.queryByText(/Disponible para puntuar/),
    ).not.toBeInTheDocument();
    expect(screen.queryByText(/Contexto personal/)).not.toBeInTheDocument();
    expect(screen.queryByRole("spinbutton")).not.toBeInTheDocument();
    const request = gameRequests()[0];
    expect(request).toBeInstanceOf(Request);
    expect(request?.url).toContain(
      "/api/v1/games/30000000-0000-4000-8000-000000000005",
    );
  });
  it("renders the Spanish aggregate mean prominently without the distribution", async () => {
    const game = gameDetailsFixture();
    game.ratingStatistics = {
      status: "available",
      mean: 8.5,
      count: 2,
      distribution: {
        "1": 0,
        "2": 0,
        "3": 0,
        "4": 0,
        "5": 0,
        "6": 0,
        "7": 0,
        "8": 1,
        "9": 1,
        "10": 0,
      },
      platforms: [],
    };
    serve(game);
    renderApp(path);
    expect(await screen.findByLabelText("Puntuación media: 8,5 de 10")).toBeVisible();
    // The mean is read as a temperature, named in words beside the authoritative number.
    expect(screen.getByText("Ardiendo")).toHaveTextContent("Temperatura: Ardiendo");
    expect(screen.getByText(/^Basada en/)).toHaveTextContent("Basada en 2 puntuaciones");
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
  });
  it("keeps per-platform community readings behind a quiet control, with plain numbers and counts", async () => {
    const user = userEvent.setup();
    const game = gameDetailsFixture();
    game.ratingStatistics = {
      ...oneCommunityVote(),
      mean: 8.8,
      count: 2,
      platforms: [
        { platform: { platformId: "nintendo-switch-2", name: "Nintendo Switch 2" }, mean: 8, count: 1 },
        { platform: { platformId: "playstation-5", name: "PlayStation 5" }, mean: 9, count: 1 },
      ],
    };
    serve(game);
    renderApp(path);
    const community = await screen.findByRole("region", { name: "Puntuación de la comunidad" });
    const toggle = within(community).getByRole("button", { name: "Por plataforma" });
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    expect(within(community).queryByRole("list")).not.toBeInTheDocument();

    await user.click(toggle);
    const panel = within(community).getByRole("dialog", {
      name: "Puntuación de la comunidad por plataforma en Resident Evil Requiem",
    });
    expect(panel).toHaveFocus();
    const rows = within(panel).getAllByRole("listitem");
    expect(rows[0]).toHaveTextContent("Nintendo Switch 28,01 puntuación");
    expect(within(rows[1] as HTMLElement).getByLabelText("Media: 9,0 de 10")).toBeVisible();
    // Platform counts are never read as voters: one vote per player stays the community's.
    expect(panel).toHaveTextContent("cuenta una sola vez en la puntuación de la comunidad");
    expect(within(community).getByText(/^Basada en/)).toHaveTextContent("Basada en 2 puntuaciones");

    await user.keyboard("{Escape}");
    expect(within(community).queryByRole("dialog")).not.toBeInTheDocument();
    expect(toggle).toHaveFocus();
  });
  it("offers no per-platform control until a platform has a score", async () => {
    const game = gameDetailsFixture();
    game.ratingStatistics = oneCommunityVote();
    serve(game);
    renderApp(path);
    const community = await screen.findByRole("region", { name: "Puntuación de la comunidad" });
    await within(community).findByText(/^Basada en/);
    expect(within(community).queryByRole("button", { name: "Por plataforma" })).not.toBeInTheDocument();
  });
  it("reads IGDB players between the community and the visitor's own reading, each with its one vote", async () => {
    const game = gameDetailsFixture();
    game.ratingStatistics = oneCommunityVote();
    game.externalScore = igdbScore();
    serve(game);
    renderApp(path);
    const igdb = await screen.findByRole("region", { name: "Jugadores IGDB" });
    const community = screen.getByRole("region", { name: "Puntuación de la comunidad" });
    const personal = screen.getByRole("region", { name: "Tu puntuación" });
    expect(within(community).getByText(/^Basada en/)).toHaveTextContent("Basada en 1 puntuación");
    expect(within(igdb).getByLabelText("Nota media: 7,8 de 10")).toBeVisible();
    expect(within(igdb).getByText(/^Basada en/)).toHaveTextContent("Basada en 1 valoración");
    // The attribution names its source and opens this game's own work on IGDB.
    expect(
      within(igdb).getByRole("link", {
        name: "Jugadores IGDB: fuente de la puntuación de Resident Evil Requiem",
      }),
    ).toHaveAttribute("href", "https://www.igdb.com/games/resident-evil-requiem");
    expect(igdb.querySelector("img")).toHaveAttribute("src", "/assets/providers/igdb.svg");
    // An external score has no Gameómetro temperature; only the community reading carries one.
    expect(within(igdb).queryByText(/^Temperatura:/)).not.toBeInTheDocument();
    expect(within(community).getByText("Caliente")).toHaveTextContent("Temperatura: Caliente");
    expect(community.compareDocumentPosition(igdb) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(igdb.compareDocumentPosition(personal) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });
  it("keeps a real IGDB zero and states large counts exactly", async () => {
    const game = gameDetailsFixture();
    game.externalScore = { ...igdbScore(), value: 0, count: 1234 };
    serve(game);
    renderApp(path);
    const igdb = await screen.findByRole("region", { name: "Jugadores IGDB" });
    expect(within(igdb).getByLabelText("Nota media: 0,0 de 10")).toBeVisible();
    expect(within(igdb).getByText(/^Basada en/)).toHaveTextContent("Basada en 1.234 valoraciones");
    // The community reading keeps its own empty state; IGDB never fills it.
    expect(
      within(screen.getByRole("region", { name: "Puntuación de la comunidad" })).getByText(
        "Sin puntuación todavía",
      ),
    ).toBeVisible();
  });
  it.each([
    ["no external score", undefined],
    ["a zero count", { ...igdbScore(), count: 0 }],
    ["a mean beyond the scale", { ...igdbScore(), value: 10.5 }],
    ["another scale", { ...igdbScore(), scale: 100 }],
  ] as const)("omits the IGDB reading with %s instead of inventing one", async (_, externalScore) => {
    const game = gameDetailsFixture();
    if (externalScore !== undefined) game.externalScore = externalScore;
    serve(game);
    renderApp(path);
    expect(await screen.findByRole("region", { name: "Puntuación de la comunidad" })).toBeVisible();
    expect(screen.queryByRole("region", { name: "Jugadores IGDB" })).not.toBeInTheDocument();
    expect(screen.queryByText(/valoraci/)).not.toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Tu puntuación" })).toBeInTheDocument();
  });
  it("keeps the IGDB reading when Gameómetro statistics are unavailable", async () => {
    const game = gameDetailsFixture();
    game.ratingStatistics = { status: "unavailable", reasonCode: "RATING_STATISTICS_READ_FAILED" };
    game.externalScore = igdbScore();
    serve(game);
    renderApp(path);
    const community = await screen.findByRole("region", { name: "Puntuación de la comunidad" });
    expect(within(community).getByRole("status")).toHaveTextContent(
      "Ahora no tenemos disponibles las estadísticas del juego",
    );
    expect(
      within(screen.getByRole("region", { name: "Jugadores IGDB" })).getByLabelText(
        "Nota media: 7,8 de 10",
      ),
    ).toBeVisible();
  });
  it("states credits, genres and game modes once, exactly as the catalogue serves them", async () => {
    const game = credited();
    game.publishers.push({ companyId: "company-d", name: "Publisher B" });
    serve(game);
    renderApp(path);
    const information = await screen.findByRole("region", { name: "Información del juego" });
    const term = (label: string) =>
      within(information).getByText(label, { selector: "dt" }).nextElementSibling;
    expect(term("Desarrollador")).toHaveTextContent("Capcom Development Division 1 y Studio B");
    expect(term("Publisher")).toHaveTextContent("Capcom y Publisher B");
    expect(within(information).getByRole("heading", { level: 3, name: "Fechas y plataformas" })).toBeVisible();
    expect(information).toContainElement(releasesBlock());
    // Genres and modes are scannable chips with the provider's own names; nothing is translated.
    const genres = within(term("Géneros") as HTMLElement).getAllByRole("listitem");
    expect(genres.map((chip) => chip.textContent)).toEqual(["Adventure", "Shooter"]);
    const modes = within(term("Modos de juego") as HTMLElement).getAllByRole("listitem");
    expect(modes.map((chip) => chip.textContent)).toEqual(["Single player"]);
    // Each fact appears once on the page, never repeated in the opening.
    expect(screen.getAllByText("Adventure")).toHaveLength(1);
    expect(screen.getAllByText(/Studio B/)).toHaveLength(1);
  });
  it("states the Spanish origin with its way into the section, and only for a Spanish game (#614)", async () => {
    serve({ ...credited(), spanishOrigin: true });
    const { unmount } = renderApp(path);
    const information = await screen.findByRole("region", { name: "Información del juego" });
    expect(within(information).getByText("Origen", { selector: "dt" })).toBeVisible();
    expect(within(information).getByRole("link", { name: "Videojuego español" })).toHaveAttribute("href", "/videojuegos-espanoles");
    unmount();

    serve(credited());
    renderApp(path);
    await screen.findByRole("region", { name: "Información del juego" });
    expect(screen.queryByText("Origen", { selector: "dt" })).not.toBeInTheDocument();
  });
  it("keeps developer and publisher roles distinct when companies match", async () => {
    const game = credited();
    game.publishers = [...game.developers];
    serve(game);
    renderApp(path);
    const information = await screen.findByRole("region", { name: "Información del juego" });
    for (const role of ["Desarrollador", "Publisher"]) {
      expect(within(information).getByText(role, { selector: "dt" }).nextElementSibling)
        .toHaveTextContent("Capcom Development Division 1 y Studio B");
    }
    expect(within(information).queryByText("Desarrollo y distribución")).not.toBeInTheDocument();
  });
  it("leaves unknown metadata out while keeping releases inside the information section", async () => {
    const game = gameDetailsFixture();
    game.genres = [{ genreId: "genre-rpg", name: "Role-playing (RPG)" }];
    serve(game);
    const { unmount } = renderApp(path);
    const information = await screen.findByRole("region", { name: "Información del juego" });
    expect(within(information).getByText("Géneros")).toBeVisible();
    for (const missing of ["Desarrollador", "Publisher", "Modos de juego"]) {
      expect(within(information).queryByText(missing)).not.toBeInTheDocument();
    }
    unmount();

    serve(gameDetailsFixture());
    renderApp(path);
    await screen.findByRole("heading", { level: 1, name: "Resident Evil Requiem" });
    const releaseInformation = screen.getByRole("region", { name: "Información del juego" });
    expect(releaseInformation).toContainElement(releasesBlock());
    expect(within(releaseInformation).queryByText("Desarrollador")).not.toBeInTheDocument();
    expect(within(releaseInformation).queryByText("Publisher")).not.toBeInTheDocument();
    expect(releasesBlock()).toBeVisible();
  });
  it("lists every platform and region with its presented release and keeps further records whole behind a disclosure", async () => {
    const user = userEvent.setup();
    const game = gameDetailsFixture();
    const original = game.releases[0];
    if (!original) throw new Error("Fixture needs a release");
    // The API lists platform by platform with each combination's presented release first.
    game.releases.push(
      {
        ...original,
        releaseId: "ps5-europe-estimate",
        releaseDate: { precision: "year", value: "2027" },
        status: "scheduled",
      },
      {
        ...original,
        releaseId: "pc-world",
        platform: { platformId: "pc", name: "Windows PC" },
        region: { regionId: "worldwide", name: "Mundial" },
        releaseDate: { precision: "quarter", value: "2027-Q2" },
        status: "scheduled",
      },
      {
        ...original,
        releaseId: "pc-europe",
        platform: { platformId: "pc", name: "Windows PC" },
        releaseDate: { precision: "unknown", value: null },
        status: "delayed",
        reviewStatus: "required",
      },
    );
    serve(game);
    renderApp("/games/30000000-0000-4000-8000-000000000005/resident-evil-requiem?platformId=pc&regionId=europe");
    await screen.findByRole("heading", { level: 1, name: game.canonicalTitle });

    // No selector to operate first: every combination reads at once, in the API's order, and a
    // legacy selection in the URL changes nothing.
    expect(screen.queryByRole("radio")).not.toBeInTheDocument();
    const rows = releaseRows();
    expect(rows).toHaveLength(3);
    const [ps5, pcWorld, pcEurope] = rows;
    // Each line states its context — date, status, region — before the platforms it covers.
    expect(ps5).toHaveTextContent(/27 de febrero de 2026.*Publicado.*Europa.*PlayStation 5/);
    expect(pcWorld).toHaveTextContent(/2\.º trimestre de 2027.*Programado.*Mundial.*Windows PC/);
    expect(pcEurope).toHaveTextContent(/Fecha por confirmar.*Retrasado.*Europa.*Windows PC/);
    expect(within(pcEurope as HTMLElement).getByText("Información pendiente de revisión")).toBeVisible();
    // Each value is still named for assistive technology.
    expect(within(ps5 as HTMLElement).getByText("Región", { selector: "dt" })).toHaveClass("sr-only");

    const more = within(releasesBlock()).getByText("Otras fechas registradas (1)");
    expect(within(releasesBlock()).getByText("2027")).not.toBeVisible();
    await user.click(more);
    expect(within(releasesBlock()).getByText("2027")).toBeVisible();
    // The ratings belong to the whole game, whatever the release context.
    expect(readingButton()).not.toHaveAttribute("aria-disabled");
    expect(gameRequests()).toHaveLength(1);
  });
  it("states a context shared by several platforms once, without merging or dropping a release", async () => {
    const user = userEvent.setup();
    const game = gameDetailsFixture();
    const original = game.releases[0];
    if (!original) throw new Error("Fixture needs a release");
    const together = {
      ...original,
      region: { regionId: "worldwide", name: "Mundial" },
      releaseDate: { precision: "day", value: "2026-09-24" },
      stage: "full_release",
      verificationLevel: "provider_only",
    } as const;
    game.releases = [
      { ...together, releaseId: "ps5", platform: { platformId: "playstation-5", name: "PlayStation 5" } },
      { ...together, releaseId: "ps5-advance", platform: { platformId: "playstation-5", name: "PlayStation 5" }, stage: "advance_access", releaseDate: { precision: "day", value: "2026-09-22" } },
      { ...together, releaseId: "mac", platform: { platformId: "mac", name: "Mac" } },
      { ...together, releaseId: "pc", platform: { platformId: "pc", name: "Windows PC" } },
      { ...together, releaseId: "xbox", platform: { platformId: "xbox-series", name: "Xbox Series X|S" } },
      // Same day and region, another status: never folded into the shared line.
      { ...together, releaseId: "switch", platform: { platformId: "switch", name: "Nintendo Switch" }, status: "cancelled" },
    ];
    serve(game);
    renderApp(path);
    await screen.findByRole("heading", { level: 1, name: game.canonicalTitle });

    const [shared, cancelled] = releaseRows();
    expect(releaseRows()).toHaveLength(2);
    expect(within(shared as HTMLElement).getAllByText("24 de septiembre de 2026")).toHaveLength(1);
    expect(within(shared as HTMLElement).getAllByText("Publicado")).toHaveLength(1);
    expect(
      within(within(shared as HTMLElement).getByRole("list")).getAllByRole("listitem").map((item) => item.textContent),
    ).toEqual(["PlayStation 5", "Mac", "Windows PC", "Xbox Series X|S"]);
    expect(within(shared as HTMLElement).getByText("Plataformas", { selector: "dt" })).toHaveClass("sr-only");
    expect(cancelled).toHaveTextContent(/24 de septiembre de 2026.*Cancelado.*Mundial.*Nintendo Switch/);

    // The disclosure still counts records, and its advance access keeps its own stage and day.
    const more = within(releasesBlock()).getByText("Otras fechas registradas (1)");
    await user.click(more);
    expect(within(releasesBlock()).getByText("22 de septiembre de 2026")).toBeVisible();
    expect(within(releasesBlock()).getByText("Acceso previo")).toBeVisible();
  });
  it("flags a pending review among the further records on the disclosure itself", async () => {
    const game = gameDetailsFixture();
    const original = game.releases[0];
    if (!original) throw new Error("Fixture needs a release");
    game.releases.push({
      ...original,
      releaseId: "pending-review",
      releaseDate: { precision: "day", value: "2025-11-20" },
      reviewStatus: "required",
    });
    serve(game);
    renderApp(path);
    const more = await screen.findByText("Otras fechas registradas (1)");
    expect(more.closest("summary")).toHaveTextContent("Información pendiente de revisión");
  });
  it("marks each platform and region with its own icon", async () => {
    const game = gameDetailsFixture();
    const original = game.releases[0];
    if (!original) throw new Error("Fixture needs a release");
    game.releases.push(
      { ...original, releaseId: "ps5-asia", region: { regionId: "asia", name: "Asia" } },
      { ...original, releaseId: "ps5-nz", region: { regionId: "new-zealand", name: "Nueva Zelanda" } },
      { ...original, releaseId: "ps5-cn", region: { regionId: "china", name: "China" } },
    );
    serve(game);
    renderApp(path);
    await screen.findByRole("heading", { level: 1, name: game.canonicalTitle });
    // Marks are decorative, so they are read from the value they lead.
    const mark = (name: string) =>
      within(releasesBlock())
        .getAllByText(name)[0]
        ?.closest("li, dd")
        ?.querySelector("[class*='app-select-icon-']")?.className;

    expect(mark("PlayStation 5")).toContain("app-select-icon-playstation-5");
    expect(mark("Europa")).toContain("app-select-icon-europe");
    expect(mark("Asia")).toContain("app-select-icon-asia");
    expect(mark("Nueva Zelanda")).toContain("app-select-icon-new-zealand");
    // A region without a supplied mark keeps the generic location marker.
    expect(mark("China")).toBeUndefined();
  });
  it("names a special stage under its date and leaves a full release or unknown stage unstated", async () => {
    const game = gameDetailsFixture();
    const original = game.releases[0];
    if (!original) throw new Error("Fixture needs a release");
    original.stage = "full_release";
    game.releases.push(
      {
        ...original,
        releaseId: "pc-world",
        stage: "unknown",
        platform: { platformId: "pc", name: "Windows PC" },
      },
      {
        ...original,
        releaseId: "mac-early",
        stage: "early_access",
        releaseDate: { precision: "day", value: "2025-06-01" },
        platform: { platformId: "mac", name: "Mac" },
      },
    );
    serve(game);
    renderApp(path);
    expect(await screen.findByText("Acceso anticipado")).toBeVisible();
    expect(screen.queryByText("Lanzamiento completo")).not.toBeInTheDocument();
    expect(screen.queryByText("Tipo no especificado")).not.toBeInTheDocument();
  });
  it("preserves uncertain dates, review state and a degraded aggregate", async () => {
    const game = gameDetailsFixture();
    game.releases = game.releases.map((r) => ({
      ...r,
      releaseDate: { precision: "unknown", value: null },
      reviewStatus: "required",
    }));
    game.ratingEligibility = {
      eligible: false,
      reason: "RELEASE_REVIEW_REQUIRED",
      evaluatedOn: "2026-08-13",
    };
    game.ratingStatistics = {
      status: "unavailable",
      reasonCode: "RATING_STATISTICS_READ_FAILED",
    };
    serve(game);
    renderApp(path);
    expect(await screen.findByText(/Fecha por confirmar/)).toBeVisible();
    // Ineligibility makes the personal reading unavailable and explains why in place.
    expect(readingButton()).toHaveAttribute("aria-disabled", "true");
    expect(
      screen.getByText(/Puntuación no disponible: El juego necesita revisión$/),
    ).toBeVisible();
    expect(within(releasesBlock()).getByText("Información pendiente de revisión")).toBeVisible();
    const community = screen.getByRole("region", {
      name: "Puntuación de la comunidad",
    });
    expect(within(community).getByRole("status")).toHaveTextContent(
      "Ahora no tenemos disponibles las estadísticas del juego",
    );
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
  });
  it("states the release sources once for the whole block without operational timing", async () => {
    const game = gameDetailsFixture();
    const original = game.releases[0];
    if (!original) throw new Error("Fixture needs a release");
    game.releases.push({
      ...original,
      releaseId: "pc-world",
      platform: { platformId: "pc", name: "Windows PC" },
      provenance: { ...original.provenance, sourceName: "PC source" },
      verificationLevel: "provider_only",
    });
    serve(game);
    renderApp(path);
    expect(
      await within(await screen.findByRole("region", { name: "Fechas y plataformas" })).findByText(
        /^Fuentes: Publisher, PC source/,
      ),
    ).toHaveTextContent(/^Fuentes: Publisher, PC source$/);
    // Synchronization age is internal operational evidence, never a player-facing notice (#267).
    expect(screen.queryByText(/Sincronizado/)).not.toBeInTheDocument();
    expect(screen.queryByText(/desactualizad/i)).not.toBeInTheDocument();
    // Verified evidence is credited on its own record; provider-only records stay quiet.
    expect(within(releasesBlock()).getAllByText("Información verificada")).toHaveLength(1);
  });
  it("renders no release context without inventing selectors or metadata", async () => {
    const game = gameDetailsFixture();
    game.releases = [];
    game.ratingEligibility = {
      ...game.ratingEligibility,
      eligible: false,
      reason: "NO_COMMERCIAL_RELEASE",
    };
    serve(game);
    renderApp(path);
    expect(
      await screen.findByText("No hay lanzamientos comerciales registrados."),
    ).toBeVisible();
    expect(screen.queryByRole("radio")).not.toBeInTheDocument();
    expect(within(releasesBlock()).queryByText(/^Fuente/)).not.toBeInTheDocument();
    expect(readingButton()).toHaveAttribute("aria-disabled", "true");
    expect(screen.queryByText("Géneros")).not.toBeInTheDocument();
    expect(screen.queryByText("Desarrollo")).not.toBeInTheDocument();
  });
  it("credits sourced text in its own language and replaces failed provider covers", async () => {
    const game = gameDetailsFixture();
    game.summary = {
      kind: "sourced",
      text: "English summary",
      language: "en",
      provenance: {
        sourceKind: "official_source",
        sourceName: "Publisher",
        sourceEntityType: "summary",
      },
    };
    game.primaryCover = {
      kind: "provider",
      url: "https://images.igdb.com/igdb/image/upload/t_cover_big/co1234.webp",
      alternativeText: "Provider cover",
      attribution: {
        label: "IGDB",
        sourceUrl: "https://www.igdb.com/games/example",
      },
    };
    serve(game);
    renderApp(path);
    expect(await screen.findByText("English summary")).toHaveAttribute(
      "lang",
      "en",
    );
    const summary = screen.getByRole("region", { name: "Resumen" });
    // The text stays in its source language; the page only says which language that is.
    expect(within(summary).getByText(/Fuente: Publisher$/)).toHaveTextContent(
      "Texto original en inglés · Fuente: Publisher",
    );
    // The cover's own attribution, not the footer's site-wide data source.
    const page = screen.getByRole("main");
    expect(within(page).getByRole("link", { name: "IGDB" })).toBeVisible();
    fireEvent.error(screen.getByRole("img"));
    expect(screen.getByRole("img")).toHaveAttribute(
      "src",
      "/assets/covers/fallback.svg",
    );
    expect(
      within(page).queryByRole("link", { name: "IGDB" }),
    ).not.toBeInTheDocument();
  });
  it.each([true, false])("credits a product translation with literal source text (current=%s)", async (current) => {
    const game = gameDetailsFixture();
    game.summary = {
      kind: "sourced", text: "Un guerrero explora el mundo.", language: "es",
      provenance: { sourceKind: "external_provider", sourceName: 'Proveedor <img src=x onerror="alert(1)"> & Luz', sourceEntityType: "game_summary" },
      translation: { kind: "machine_translation", sourceText: "A warrior explores the world.", sourceLanguage: "en", current },
    };
    serve(game);
    renderApp(path);
    expect(await screen.findByText("Un guerrero explora el mundo.")).toHaveAttribute("lang", "es");
    const summary = screen.getByRole("region", { name: "Resumen" });
    expect(within(summary).getByText(/Traducción de Gameómetro/)).toHaveTextContent(
      `Traducción de Gameómetro · Original: Proveedor <img src=x onerror="alert(1)"> & Luz${current ? "" : " · Traducción pendiente"}`,
    );
    expect(within(summary).queryByText(/Fuente: IGDB/)).not.toBeInTheDocument();
    expect(within(summary).queryByRole("img")).not.toBeInTheDocument();
  });
  it("keeps the catalogue's own editorial text without a source credit", async () => {
    serve();
    renderApp(path);
    const summary = await screen.findByRole("region", { name: "Resumen" });
    expect(within(summary).getByText("Resumen de prueba del catálogo.")).toHaveAttribute("lang", "es");
    expect(within(summary).queryByText(/Fuente/)).not.toBeInTheDocument();
    // jsdom has no layout, so a short text never offers to expand.
    expect(within(summary).queryByRole("button")).not.toBeInTheDocument();
  });
  it.each([
    ["GAME_NOT_FOUND", "Juego no encontrado", "Este juego no está disponible en Gameómetro, aún."],
    ["CATALOGUE_NOT_READY", "Los juegos todavía no están disponibles", "No tenemos una publicación aún. Prueba más tarde"],
    ["SERVICE_OVERLOADED", "No se pudo cargar el juego", "Estamos teniendo algún problema de lectura, inténtalo más tarde que seguro ya lo habremos arreglado"],
  ])("explains %s", async (code, title, message) => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () =>
        Response.json(
          { code, correlationId: "test-correlation" },
          { status: code === "GAME_NOT_FOUND" ? 404 : 503 },
        ),
      ),
    );
    renderApp(path);
    expect(await screen.findByRole("heading", { name: title })).toBeVisible();
    expect(screen.getByText(message)).toBeVisible();
    if (code === "GAME_NOT_FOUND") expect(document.title).toBe("Juego no encontrado · Gameómetro");
    expect(
      screen.getByRole("link", { name: "Volver a Destacados" }),
    ).toBeVisible();
  });
  it("offers a deliberate keyboard retry for network failures", async () => {
    const user = userEvent.setup();
    let gameAttempts = 0;
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: unknown) => {
        const url = requestUrl(input);
        if (url.includes("/api/v1/session")) {
          return Response.json({ authenticated: false });
        }
        if (url.includes("/api/v1/web-analytics")) return Response.json({});
        if (url.includes("/auth/rating-intent")) {
          return new Response(null, { status: 404 });
        }
        if (url.includes("/reviews")) return Response.json(emptyReviewPage());
        gameAttempts += 1;
        if (gameAttempts === 1) {
          throw new TypeError("Network failure");
        }
        return Response.json(gameDetailsFixture());
      }),
    );
    renderApp(path);
    const retry = await screen.findByRole("button", { name: "Reintentar" });
    retry.focus();
    await user.keyboard("{Enter}");
    expect(
      await screen.findByRole("heading", { name: "Resident Evil Requiem" }),
    ).toBeVisible();
  });
});
