import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import {
  homeCalendar, homeDayReleases, homeFeatured, homeFeaturedMonth, homeLibrary, homeRanking, homeRatings, homeWishlist, requestedPaths, stubHomeApi, wishedGame,
} from "../test/home-api";
import { renderApp } from "../test/render-app";

afterEach(() => {
  vi.unstubAllGlobals();
});

const section = (name: RegExp | string) => screen.getByRole("region", { name });

describe("home page (#382)", () => {
  it("previews only the first three annual highlights and links to the full edition", async () => {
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
      items,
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
  it("opens on the month's featured release with its way into the game and into Destacados", async () => {
    const user = userEvent.setup();
    stubHomeApi();
    const { router } = renderApp();

    expect(screen.getByRole("heading", { level: 1, name: "Descubre tu próximo juego" })).toBeVisible();
    const lead = await screen.findByRole("article", { name: "Phantom Blade Zero" });
    expect(within(lead).getByText("29 de octubre de 2026")).toBeVisible();
    expect(within(lead).getByRole("list", { name: "Plataformas" })).toHaveTextContent("PlayStation 5");
    expect(screen.getByRole("link", { name: "Abrir Destacados" })).toHaveAttribute("href", "/lanzamientos/destacados");
    expect(screen.getByRole("list", { name: "Más destacados" }).children).toHaveLength(4);
    expect(screen.getByRole("link", { name: "Ver todos los lanzamientos" })).toHaveAttribute(
      "href",
      "/lanzamientos?from=2026-10-01&to=2026-10-31",
    );
    expect(screen.getByRole("list", { name: "Semanas del mes" })).toBeVisible();

    await user.click(within(lead).getByRole("link", { name: "Phantom Blade Zero" }));
    expect(router.state.location.pathname).toBe("/games/phantom/phantom");
    expect(router.state.location.state).toMatchObject({ returnTo: { path: "/" } });
  });

  it("steps through periods and carries a platform and selected date into the next action", async () => {
    const user = userEvent.setup();
    const ps5 = "10000000-0000-4000-8000-000000000001";
    const fetchMock = stubHomeApi({
      featured: (url) => {
        if (url.searchParams.get("granularity") === "month") return Response.json(homeFeaturedMonth);
        if (url.searchParams.get("week") === "2026-W45") {
          return Response.json({
            ...homeFeatured,
            week: "2026-W45",
            window: { from: "2026-11-02", to: "2026-11-08" },
            navigation: { previous: "2026-W44" },
          });
        }
        return Response.json({ ...homeFeatured, navigation: { next: "2026-W45" } });
      },
    });
    const { router } = renderApp();

    const discovery = within(section("Lanzamientos"));
    await user.click(await discovery.findByRole("link", { name: "Semana" }));
    expect(router.state.location.search).toBe("?inicio=semana");
    await discovery.findByRole("list", { name: "Días de la semana" });
    await user.click(discovery.getByRole("button", { name: "Plataforma Todas" }));
    expect(discovery.getByRole("button", { name: "Todas" })).toHaveAttribute("aria-pressed", "true");
    expect(discovery.getByRole("button", { name: "Mis plataformas" })).toBeDisabled();
    await user.click(discovery.getByRole("link", { name: "PlayStation 5" }));
    expect(discovery.getByRole("button", { name: "Plataforma PlayStation 5" })).toHaveFocus();
    await user.click(await discovery.findByRole("button", { name: /29 oct 2026/ }));
    expect(await discovery.findByRole("article", { name: "Phantom Blade Zero" })).toBeVisible();
    expect(requestedPaths(fetchMock)).toContain(
      "/api/v1/releases?from=2026-10-29&to=2026-10-29&sort=hype&includeFeaturedMedia=true&platformIds=" + ps5 + "&page=1&pageSize=5",
    );
    expect(discovery.getByRole("link", { name: "Ver todos los lanzamientos" })).toHaveAttribute(
      "href",
      "/lanzamientos?from=2026-10-29&to=2026-10-29&platformIds=" + ps5,
    );
    expect(discovery.getByRole("link", { name: "Abrir Destacados" })).toHaveAttribute(
      "href",
      "/lanzamientos/destacados?granularity=week&plataforma=playstation-5",
    );
    await user.click(discovery.getByRole("link", { name: "Ver todo el periodo" }));
    await user.click(discovery.getByRole("link", { name: /Semana siguiente/ }));
    expect(await discovery.findByRole("button", { name: /2 nov 2026/ })).toBeVisible();
    expect(router.state.location.search).toBe("?inicio=2026-W45&plataforma=playstation-5");
    await user.click(discovery.getByRole("link", { name: "Semana actual" }));
    await user.click(discovery.getByRole("link", { name: "Mes" }));
    expect(await discovery.findByRole("list", { name: "Semanas del mes" })).toBeVisible();
    expect(router.state.location.search).toBe("?plataforma=playstation-5");
    expect(requestedPaths(fetchMock)).toContain("/api/v1/release-calendar?month=2026-10&platformIds=" + ps5 + "&includePast=true");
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
    expect(discovery.getByRole("link", { name: "Abrir Destacados" })).toHaveAttribute("href", "/lanzamientos/destacados?plataforma=ps4");
    expect(requestedPaths(fetchMock)).toContain("/api/v1/featured-releases?granularity=month&platformIds=ps4");
  });

  it("colours a day by its expectation and a week by its most anticipated day", async () => {
    const user = userEvent.setup();
    stubHomeApi();
    renderApp("/?inicio=semana");

    const discovery = within(section("Lanzamientos"));
    expect(await discovery.findByRole("button", { name: /29 oct 2026.*5 lanzamientos.*Expectación 5 de 5/ })).toHaveAttribute("data-density", "4");
    await user.click(discovery.getByRole("link", { name: "Mes" }));
    expect(await discovery.findByRole("button", { name: /26–31 oct 2026.*Expectación 5 de 5/ })).toHaveAttribute("data-density", "4");
  });

  it("gives a week chosen inside the month the artwork Destacados gives it", async () => {
    const user = userEvent.setup();
    const artwork = (name: string) => ({
      kind: "artwork",
      presentation: "fill",
      url: `https://images.igdb.com/igdb/image/upload/t_1080p/${name}.webp`,
      compactUrl: `https://images.igdb.com/igdb/image/upload/t_720p/${name}.webp`,
      alternativeText: `Arte de ${name}`,
      attribution: { label: "IGDB", sourceUrl: "https://www.igdb.com/games/example" },
    } as const);
    // Neither game belongs to the month's featured releases, so only the week's own read has media.
    const page = homeDayReleases("2026-10-27", ["Cast n Chill", "Demon Turf"]);
    const fetchMock = stubHomeApi({
      releases: () => Response.json({
        ...page,
        items: page.items.map((item, index) => ({
          ...item,
          featuredImage: artwork(index === 0 ? "cast" : "demon"),
        })),
      }),
    });
    renderApp();

    const discovery = within(section("Lanzamientos"));
    await user.click(await discovery.findByRole("button", { name: /26–31 oct 2026/ }));
    const lead = await discovery.findByRole("article", { name: "Cast n Chill" });
    expect(lead.querySelector("img")).toHaveAttribute("src", artwork("cast").url);
    const others = discovery.getByRole("list", { name: "Más lanzamientos" });
    expect(others.querySelector("img")).toHaveAttribute("src", artwork("demon").compactUrl);
    expect(requestedPaths(fetchMock)).toContain(
      "/api/v1/releases?from=2026-10-26&to=2026-10-31&sort=hype&includeFeaturedMedia=true&page=1&pageSize=5",
    );
  });

  it("shows past days from both months when the previous week crosses a month boundary", async () => {
    const fetchMock = stubHomeApi({
      featured: () => Response.json({
        ...homeFeatured,
        evaluatedOn: "2026-11-13",
      }),
      calendar: (url) => {
        const month = url.searchParams.get("month");
        const november = month === "2026-11";
        return Response.json({
          ...homeCalendar,
          month,
          evaluatedOn: "2026-11-13",
          window: november ? { from: "2026-11-01", to: "2026-11-30" } : homeCalendar.window,
          days: [november ? { date: "2026-11-01", gameCount: 2, expectationLevel: 1 }
            : { date: "2026-10-29", gameCount: 5, expectationLevel: 5 }],
        });
      },
    });
    renderApp("/?inicio=2026-W44");
    const discovery = within(section("Lanzamientos"));
    expect(await discovery.findByRole("button", { name: /29 oct 2026.*5 lanzamientos.*Expectación 5 de 5/ })).toBeVisible();
    expect(await discovery.findByRole("button", { name: /1 nov 2026.*2 lanzamientos.*Expectación 1 de 5/ })).toBeVisible();
    expect(requestedPaths(fetchMock).filter((path) => path.includes("/release-calendar?"))).toEqual([
      "/api/v1/release-calendar?month=2026-10&includePast=true",
      "/api/v1/release-calendar?month=2026-11&includePast=true",
    ]);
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
      featured: () =>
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

  it("says so when the period has no featured release, with ways to every release", async () => {
    stubHomeApi({
      featured: () =>
        Response.json({
          granularity: "week",
          week: "2026-W44",
          evaluatedOn: "2026-10-28",
          window: { from: "2026-10-26", to: "2026-11-01" },
          navigation: {},
          selection: { status: "popularity_unavailable" },
          items: [],
        }),
    });
    renderApp();

    const week = section("Lanzamientos");
    expect(await within(week).findByText("Sin destacados para este periodo")).toBeVisible();
    expect(within(week).getByRole("link", { name: "Ver todos los lanzamientos" })).toHaveAttribute(
      "href",
      "/lanzamientos?from=2026-10-26&to=2026-11-01",
    );
    expect(within(week).queryByRole("article")).not.toBeInTheDocument();
  });
});
