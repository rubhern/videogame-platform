import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import {
  homeFeatured, homeArrivals, homeReleases, homeLibrary, homeRanking, homeRatings, homeWishlist, requestedPaths, stubHomeApi, wishedGame,
} from "../test/home-api";
import { renderApp } from "../test/render-app";

afterEach(() => {
  vi.unstubAllGlobals();
});

const section = (name: RegExp | string) => screen.getByRole("region", { name });

describe("home page (#382)", () => {
  it("previews the first three precisely dated annual highlights and links to the full edition", async () => {
    const user = userEvent.setup();
    const window = { from: "2028-01-01", to: "2028-12-31" };
    const items = homeFeatured.items.map((item, index) => ({
      ...item,
      canonicalTitle: `Estreno anual ${index + 1}`,
      featuredImage: { ...item.featuredImage, compactUrl: `/art/annual-${index + 1}.jpg` },
    }));
    stubHomeApi({ annual: () => Response.json({
      window,
      evaluatedOn: homeFeatured.evaluatedOn,
      selection: homeFeatured.selection,
      items: [{ ...items[0], gameId: "year-only", canonicalTitle: "Sin día", releases: [{ releaseDate: { precision: "year", value: "2028" } }] }, ...items],
    }) });
    const { router } = renderApp();

    const preview = within(await screen.findByRole("region", { name: "Más esperados de 2028" }));
    const games = within(preview.getByRole("list")).getAllByRole("link");
    expect(games.map((game) => game.textContent)).toEqual(["Estreno anual 1", "Estreno anual 2", "Estreno anual 3"]);
    expect(games[0]?.querySelector("img")).toHaveAttribute("src", "/art/annual-1.jpg");
    expect(games[0]).toHaveAttribute("href", `/games/${items[0]?.gameId}/${items[0]?.slug}`);
    await user.click(preview.getByRole("link", { name: "Ver la lista completa" }));
    expect(router.state.location.pathname).toBe("/lanzamientos/destacados/mas-esperados");
  });

  it("previews three games of Videojuegos españoles and links to the section (#614)", async () => {
    const user = userEvent.setup();
    const requested: URL[] = [];
    stubHomeApi({ spanish: (url) => {
      requested.push(url);
      return Response.json({
        window: { from: "2026-01-01", to: "2026-12-31" },
        evaluatedOn: homeFeatured.evaluatedOn,
        selection: homeFeatured.selection,
        items: homeFeatured.items.map((item, index) => ({ ...item, canonicalTitle: `Juego español ${index + 1}` })),
      });
    } });
    const { router } = renderApp();

    const preview = within(await screen.findByRole("region", { name: "Videojuegos españoles de 2026" }));
    expect(within(preview.getByRole("list")).getAllByRole("link").map((game) => game.textContent))
      .toEqual(["Juego español 1", "Juego español 2", "Juego español 3"]);
    expect(requested[0]?.searchParams.get("spanishOnly")).toBe("true");
    await user.click(preview.getByRole("link", { name: "Ver videojuegos españoles" }));
    expect(router.state.location.pathname).toBe("/videojuegos-espanoles");
    // The section opens on the same read the home already made.
    expect(await screen.findByRole("heading", { level: 1, name: "Videojuegos españoles de 2026" })).toBeVisible();
    expect(requested).toHaveLength(1);
  });

  it("shows no Spanish games block without games to show", async () => {
    stubHomeApi();
    renderApp();
    await within(screen.getByRole("main")).findByRole("region", { name: "Tu criterio. Tu historia." });
    expect(screen.queryByRole("region", { name: /Videojuegos españoles/ })).not.toBeInTheDocument();
  });

  it("ends the home content with the weekly rankings", async () => {
    stubHomeApi();
    renderApp();

    const main = screen.getByRole("main");
    await within(main).findByRole("region", { name: "Tu criterio. Tu historia." });
    expect(within(main).getAllByRole("heading", { level: 2 }).at(-1)).toHaveTextContent("Pulso de la semana");
  });

  it("keeps the visits ranking and other previews usable if votes cannot be loaded", async () => {
    stubHomeApi({ votes: () => new Response(null, { status: 500 }) });
    renderApp();
    const pulse = await screen.findByRole("region", { name: "Pulso de la semana" });
    const votes = within(pulse).getByRole("region", { name: "Más votados" });
    const visits = within(pulse).getByRole("region", { name: "Más visitados" });
    expect(await within(votes).findByRole("alert")).toHaveTextContent("No se pudo cargar el ranking");
    expect(await within(visits).findByText("Aún no hay visitas medidas en este periodo.")).toBeVisible();
    expect(await screen.findByRole("article", { name: "Phantom Blade Zero" })).toBeVisible();
  });
  it("opens on the most anticipated release with its way into the game and into Destacados", async () => {
    const user = userEvent.setup();
    stubHomeApi();
    const { router } = renderApp();

    expect(screen.getByRole("heading", { level: 1, name: "Descubre tu próximo juego" })).toBeVisible();
    const lead = await screen.findByRole("article", { name: "Phantom Blade Zero" });
    expect(within(lead).getByText("29 de octubre de 2026")).toBeVisible();
    expect(within(lead).getByRole("list", { name: "Plataformas" })).toHaveTextContent("PlayStation 5");
    expect(screen.getByRole("link", { name: "Ver destacados" })).toHaveAttribute("href", "/lanzamientos/destacados");
    expect(screen.getByRole("list", { name: "Próximos lanzamientos" }).children).toHaveLength(6);
    expect(screen.queryByRole("link", { name: "Ver todos los lanzamientos" })).toBeNull();
    expect(screen.getByRole("link", { name: "Ver calendario" })).toHaveAttribute("href", "/lanzamientos/calendario");
    expect(screen.getByRole("list", { name: "Fechas de lanzamiento" })).toBeVisible();

    await user.click(within(lead).getByRole("link", { name: "Phantom Blade Zero" }));
    expect(router.state.location.pathname).toBe("/games/phantom/phantom");
    expect(router.state.location.state).toMatchObject({ returnTo: { path: "/" } });
  });

  it("ranks seven games once, keeps same-day markers distinct and restores the selected game", async () => {
    const user = userEvent.setup();
    const fetchMock = stubHomeApi();
    const { router } = renderApp();
    const track = within(await screen.findByRole("list", { name: "Fechas de lanzamiento" }));
    const markers = track.getAllByRole("button");
    expect(markers).toHaveLength(7);
    expect(markers[0]).toHaveTextContent("Phantom Blade Zero");
    expect(markers[0]).toHaveAttribute("aria-pressed", "true");
    expect(markers[6]).toHaveTextContent("Atmosfar");
    const requests = requestedPaths(fetchMock);
    expect(requests).toContain("/api/v1/releases?exactDatesOnly=true&from=2026-10-29&to=2026-11-27&sort=hype&includeFeaturedMedia=true&page=1&pageSize=7");
    await user.click(track.getByRole("button", { name: /The Wolf/ }));
    expect(router.state.location.search).toBe("?juego=wolf");
    const lead = await screen.findByRole("article", { name: /The Wolf/ });
    expect(within(screen.getByRole("list", { name: "Próximos lanzamientos" })).queryByText(/The Wolf/)).toBeNull();
    expect(requestedPaths(fetchMock).filter(path => path.startsWith("/api/v1/releases?")))
      .toEqual(requests.filter(path => path.startsWith("/api/v1/releases?")));
    await user.click(within(lead).getByRole("link", { name: "The Wolf Among Us Remastered" }));
    expect(router.state.location.state).toMatchObject({ returnTo: { path: "/?juego=wolf" } });
  });

  it("keeps the most anticipated lead, presents the other six by date and separates the past thirty days", async () => {
    const fetchMock = stubHomeApi();
    renderApp();
    const arrivals = await screen.findByRole("list", { name: "Recién llegados" });
    const future = screen.getByRole("list", { name: "Próximos lanzamientos" });
    const titles = (list: HTMLElement) => within(list).getAllByRole("heading").map(node => node.textContent);
    expect(titles(future)).toEqual([
      "The Wolf Among Us Remastered", "Terrible Lizards", "Queen's Domain", "Star Wars: Galactic Racer",
      "Remothered: Red Nun's Legacy", "Atmosfar",
    ]);
    expect(titles(arrivals)).toEqual(["Keeper", "Fable", "Ori"]);
    expect(arrivals).toHaveTextContent("28 oct · Aventura");
    expect(requestedPaths(fetchMock)).toContain("/api/v1/releases?exactDatesOnly=true&from=2026-09-29&to=2026-10-28&sort=hype&page=1&pageSize=13");
    expect(within(arrivals).getByRole("link", { name: /Añadir Keeper/ })).toHaveAttribute("href", "/auth/start?returnTo=%2F");
  });

  it("keeps the timeline usable when only the recent games fail", async () => {
    const user = userEvent.setup();
    let failed = true;
    stubHomeApi({ releases: url => {
      if (url.searchParams.has("includeFeaturedMedia")) return Response.json(homeReleases);
      return failed ? Response.json({ code: "INTERNAL_ERROR" }, { status: 500 }) : Response.json(homeArrivals);
    } });
    renderApp();
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("No se pudieron cargar los recién llegados");
    expect(screen.getByRole("list", { name: "Fechas de lanzamiento" })).toBeVisible();
    failed = false;
    await user.click(within(alert).getByRole("button", { name: "Reintentar" }));
    expect(await screen.findByRole("list", { name: "Recién llegados" })).toBeVisible();
  });

  it("starts with saved platforms and carries an other platform into Destacados", async () => {
    const user = userEvent.setup();
    const fetchMock = stubHomeApi({
      session: () => Response.json({ authenticated: true, csrfToken: "csrf", capabilities: [] }),
      preferences: () => Response.json({ configured: true, platforms: [{ platformId: "ps4", name: "PlayStation 4" }] }),
    });
    renderApp();

    const discovery = within(section("Lanzamientos"));
    const trigger = await discovery.findByRole("button", { name: "Plataforma Mis plataformas" });
    await user.click(trigger);
    expect(discovery.getByRole("button", { name: "Mis plataformas" })).toHaveAttribute("aria-pressed", "true");
    await user.click(discovery.getByRole("link", { name: "PlayStation 4" }));
    expect(discovery.getByRole("link", { name: "Ver destacados" })).toHaveAttribute("href", "/lanzamientos/destacados?plataforma=ps4");
    expect(requestedPaths(fetchMock)).toContain("/api/v1/releases?exactDatesOnly=true&from=2026-10-29&to=2026-11-27&sort=hype&includeFeaturedMedia=true&platformIds=ps4&page=1&pageSize=7");
  });

  it("shows both podiums independently, including an empty community podium", async () => {
    stubHomeApi({
      rankings: (url) =>
        Response.json(
          url.searchParams.get("source") === "gameometro_community"
            ? homeRanking("gameometro_community", [])
            : homeRanking("igdb_players"),
        ),
    });
    renderApp();

    const topometro = await screen.findByRole("region", { name: "TOPómetro" });
    const podium = await within(topometro).findByRole("list", { name: "Podio de Jugadores IGDB" });
    const places = within(podium).getAllByRole("article");
    expect(places).toHaveLength(3);
    expect(within(places[0] as HTMLElement).getByRole("link", { name: "Puesto 1: The Witcher 3: Wild Hunt" })).toBeInTheDocument();
    expect(within(places[0] as HTMLElement).getByLabelText("9,4 de 10")).toBeInTheDocument();
    expect(within(places[0] as HTMLElement).getByText("5.493 valoraciones")).toBeInTheDocument();
    const community = within(topometro).getByRole("region", { name: "Comunidad Gameómetro" });
    expect(await within(community).findByText("Aún no hay ningún juego puntuado")).toBeVisible();
    expect(podium).toBeVisible();
    expect(within(topometro).getByRole("link", { name: "Ver TOPómetro de Comunidad Gameómetro" })).toHaveAttribute("href", "/topometro?source=gameometro");
    expect(within(topometro).getByRole("link", { name: "Ver TOPómetro de Jugadores IGDB" })).toHaveAttribute("href", "/topometro");
  });

  it("offers each featured platform one way into its catalogue, and the index for everything else", async () => {
    stubHomeApi();
    renderApp();

    const platforms = await screen.findByRole("region", { name: "Explora por plataforma" });
    expect(within(platforms).getAllByRole("article").map((card) => card.getAttribute("aria-labelledby"))).toHaveLength(4);
    expect(within(platforms).getByRole("link", { name: "Explorar catálogo de PlayStation 5" })).toHaveAttribute(
      "href",
      "/plataformas/playstation-5/catalogo",
    );
    // One way in per platform; its TOPómetro, Próximos destacados and every other platform stay on
    // the platform pages and the index.
    expect(within(platforms).getAllByRole("link").map((link) => link.getAttribute("href"))).toEqual([
      "/plataformas",
      "/plataformas/nintendo-switch-2/catalogo",
      "/plataformas/playstation-5/catalogo",
      "/plataformas/xbox-series-x-s/catalogo",
      "/plataformas/windows-pc/catalogo",
    ]);
    // Only PlayStation 5 has games in this directory; the others say so honestly.
    expect(await within(platforms).findAllByText("Aún sin juegos en Gameómetro")).toHaveLength(3);
    expect(within(platforms).getByRole("link", { name: /Ver todas las plataformas/ })).toHaveAttribute("href", "/plataformas");
  });

  it("introduces an account to an anonymous visitor without reading anything personal", async () => {
    const fetchMock = stubHomeApi();
    renderApp();

    const personal = await screen.findByRole("region", { name: "Tu criterio. Tu historia." });
    const account = await within(personal).findByRole("navigation", { name: "Tu cuenta en Gameómetro" });
    expect(within(account).getByRole("link", { name: "Crear cuenta" })).toHaveAttribute(
      "href",
      "/auth/start?returnTo=%2F&intent=register",
    );
    expect(within(account).getByRole("link", { name: "Iniciar sesión" })).toHaveAttribute("href", "/auth/start?returnTo=%2F");
    const features = within(personal).getByRole("list", { name: "Lo que añade tu cuenta" });
    expect(within(features).getAllByRole("heading", { level: 3 }).map((heading) => heading.textContent)).toEqual([
      "Puntúa en un toque",
      "Sigue lo que esperas",
      "Lleva tu colección",
      "Comparte tu perfil",
    ]);
    expect(within(personal).queryByRole("link", { name: /Mis puntuaciones/ })).not.toBeInTheDocument();
    expect(requestedPaths(fetchMock).some((path) => path.startsWith("/api/v1/me/"))).toBe(false);
  });

  it("shows a signed-in player their own activity from the first page of each collection", async () => {
    const fetchMock = stubHomeApi({
      session: () => Response.json({ authenticated: true, csrfToken: "csrf", capabilities: [] }),
      library: () => Response.json(homeLibrary(
        [{ id: "hades-ii", title: "Hades II", since: "2026-11-12T10:00:00Z" }],
        { completed: 30, wished: 5 },
      )),
      wishlist: () => Response.json(homeWishlist([
        wishedGame("gta-vi", "Grand Theft Auto VI", "upcoming", "2027-05-26"),
        wishedGame("silksong", "Hollow Knight: Silksong", "released", "2025-09-04"),
        wishedGame("unannounced", "Juego sin fecha", "undated"),
      ], 5)),
      ratings: () => Response.json(homeRatings(1)),
    });
    renderApp();

    const personal = await screen.findByRole("region", { name: "Tu criterio. Tu historia." });
    const tally = await within(personal).findByRole("list", { name: "Tu actividad en cifras" });
    expect(within(tally).getAllByRole("link").map((link) => [link.textContent, link.getAttribute("href")])).toEqual([
      ["1 Puntuado", "/mis-puntuaciones"],
      ["1 Jugando", "/mis-juegos?estado=jugando"],
      ["30 Completados", "/mis-juegos?estado=completado"],
      ["5 Deseados", "/mis-deseados"],
    ]);
    expect(within(personal).getByRole("link", { name: /Ver tus estadísticas/ })).toHaveAttribute(
      "href",
      "/mis-puntuaciones/estadisticas",
    );

    const playing = within(personal).getByRole("region", { name: "Jugando ahora" });
    expect(within(playing).getByRole("link", { name: "Hades II" })).toHaveAttribute("href", "/games/hades-ii/hades-ii");
    expect(within(playing).getByText("Desde el 12 de noviembre de 2026")).toBeVisible();
    expect(within(playing).getByRole("link", { name: /Mis juegos/ })).toHaveAttribute("href", "/mis-juegos?estado=jugando");

    // The wishlist keeps the player's own order, each date at its real precision.
    const awaited = within(personal).getByRole("region", { name: "Lo que más esperas" });
    const wishes = within(awaited).getAllByRole("listitem");
    expect(within(wishes[0] as HTMLElement).getByRole("link", { name: /^Puesto 1\.\s*Grand Theft Auto VI$/ })).toBeVisible();
    expect(wishes[0]).toHaveTextContent("26 may 2027");
    expect(wishes[1]).toHaveTextContent("Ya lanzado · 4 sep 2025");
    expect(wishes[2]).toHaveTextContent("Fecha por confirmar");
    expect(within(personal).queryByRole("link", { name: "Crear cuenta" })).not.toBeInTheDocument();

    // The home reads one bounded first page per collection, and the header reads the inbox once.
    const personalReads = /^\/api\/v1\/me\/((library|wishlist|ratings)\?|notifications$)/;
    expect(requestedPaths(fetchMock).filter((path) => personalReads.test(path)).sort()).toEqual([
      "/api/v1/me/library?state=playing&page=1&pageSize=3",
      "/api/v1/me/notifications",
      "/api/v1/me/ratings?page=1&pageSize=1",
      "/api/v1/me/wishlist?page=1&pageSize=3",
    ]);
  });

  it("tells a new player how each shelf fills instead of showing empty lists", async () => {
    stubHomeApi({ session: () => Response.json({ authenticated: true, csrfToken: "csrf", capabilities: [] }) });
    renderApp();

    const personal = await screen.findByRole("region", { name: "Tu criterio. Tu historia." });
    const tally = await within(personal).findByRole("list", { name: "Tu actividad en cifras" });
    expect(within(tally).getAllByRole("link").map((link) => link.textContent)).toEqual([
      "0 Puntuados",
      "0 Jugando",
      "0 Completados",
      "0 Deseados",
    ]);
    expect(within(personal).getByRole("region", { name: "Jugando ahora" })).toHaveTextContent(
      "Ningún juego en Jugando. Márcalo desde su ficha y lo verás aquí.",
    );
    expect(within(personal).getByRole("region", { name: "Lo que más esperas" })).toHaveTextContent(
      "Aún no has guardado juegos. Marca «La quiero» en uno y lo verás aquí.",
    );
  });

  it("keeps the way into every personal page when the activity cannot be read, and retries it", async () => {
    const user = userEvent.setup();
    let libraryFails = true;
    stubHomeApi({
      session: () => Response.json({ authenticated: true, csrfToken: "csrf", capabilities: [] }),
      library: () => (libraryFails ? new Response(null, { status: 500 }) : Response.json(homeLibrary())),
    });
    renderApp();

    const personal = await screen.findByRole("region", { name: "Tu criterio. Tu historia." });
    expect(await within(personal).findByRole("alert")).toHaveTextContent("No se pudo cargar tu actividad");
    const links = within(personal).getByRole("list", { name: "Tu espacio en Gameómetro" });
    expect(within(links).getAllByRole("link").map((link) => link.getAttribute("href"))).toEqual([
      "/mis-juegos",
      "/mis-deseados",
      "/mis-puntuaciones",
      "/mis-puntuaciones/estadisticas",
    ]);
    // Each tile is named by its destination and what it holds, never by its glyph.
    expect(within(links).getByRole("link", { name: /^Mis juegos/ })).toHaveAccessibleName(
      "Mis juegos Lo que juegas, lo pendiente y lo terminado.",
    );

    libraryFails = false;
    await user.click(within(personal).getByRole("button", { name: "Reintentar" }));
    expect(await within(personal).findByRole("list", { name: "Tu actividad en cifras" })).toBeVisible();
    expect(within(personal).queryByRole("alert")).not.toBeInTheDocument();
  });

  it("keeps every other preview usable when one read fails or the catalogue is not ready", async () => {
    const user = userEvent.setup();
    let featuredFails = true;
    stubHomeApi({
      releases: url => !url.searchParams.has("includeFeaturedMedia") ? Response.json(homeArrivals) :
        featuredFails
          ? Response.json({ code: "INTERNAL_ERROR", correlationId: "corr-featured" }, { status: 500 })
          : Response.json({ code: "CATALOGUE_NOT_READY" }, { status: 503 }),
      platforms: () => Response.json({ code: "INTERNAL_ERROR" }, { status: 500 }),
    });
    renderApp();

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Los lanzamientos se han tomado un respiro");
    expect(alert).toHaveTextContent("Referencia para soporte: corr-featured");
    expect(screen.getByRole("link", { name: "Ver calendario" })).toBeVisible();
    // TOPómetro and the four platforms are unaffected; only the honest coverage line is left out.
    expect(await within(section("TOPómetro")).findByRole("list", { name: "Podio de Jugadores IGDB" })).toBeInTheDocument();
    expect(within(section("Explora por plataforma")).getAllByRole("article")).toHaveLength(4);
    expect(within(section("Explora por plataforma")).queryByText("Aún sin juegos en Gameómetro")).not.toBeInTheDocument();

    featuredFails = false;
    await user.click(within(alert).getByRole("button", { name: "Reintentar" }));
    expect(await within(section("Lanzamientos")).findByText("Datos en preparación")).toBeVisible();
  });

  it("keeps the calendar available when both selections are empty", async () => {
    stubHomeApi({
      releases: () => Response.json({ ...homeReleases, items: [] }),
    });
    renderApp();

    const week = section("Lanzamientos");
    expect(await within(week).findByText("Sin lanzamientos en estas fechas")).toBeVisible();
    expect(within(week).getByRole("link", { name: "Ver calendario" })).toHaveAttribute("href", "/lanzamientos/calendario");
    expect(await within(week).findByText("Sin estrenos recientes para esta selección.")).toBeVisible();
    expect(within(week).queryByRole("article")).not.toBeInTheDocument();
  });
});
