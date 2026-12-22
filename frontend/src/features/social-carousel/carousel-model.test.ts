import { describe, expect, it } from "vitest";

import type { components } from "../../shared/api/generated/schema";
import { toFeaturedReleasesViewModel } from "../releases/featured-releases-view-model";
import { composeCaption, describeSlide, MAX_GAME_SLIDES, toSlideDay, toCarousel, type GameSlide } from "./carousel-model";

type FeaturedReleases = components["schemas"]["FeaturedReleases"];
type FeaturedReleaseItem = components["schemas"]["FeaturedReleaseItem"];
type Release = components["schemas"]["Release"];

function release(gameId: string, overrides: Partial<Release> = {}): Release {
  return {
    releaseId: `release-${gameId}`,
    gameId,
    platform: { platformId: "10000000-0000-4000-8000-000000000001", name: "PlayStation 5" },
    region: { regionId: "20000000-0000-4000-8000-000000000001", name: "Mundial" },
    releaseDate: { precision: "day", value: "2026-11-20" },
    status: "scheduled",
    stage: "full_release",
    provenance: { sourceKind: "external_provider", sourceName: "IGDB", sourceEntityType: "release_date" },
    verificationLevel: "provider_only",
    reviewStatus: "not_required",
    ...overrides,
  };
}

const attribution = { label: "IGDB", sourceUrl: "https://www.igdb.com/games/example" };

function item(gameId: string, overrides: Partial<FeaturedReleaseItem> = {}): FeaturedReleaseItem {
  return {
    gameId,
    slug: `slug-${gameId}`,
    canonicalTitle: `Juego ${gameId}`,
    primaryCover: { kind: "provider", url: "https://images.igdb.com/cover.jpg", alternativeText: "Portada", attribution },
    featuredImage: {
      kind: "artwork", presentation: "fill", url: "https://images.igdb.com/art.jpg",
      compactUrl: "https://images.igdb.com/art-small.jpg", alternativeText: "Arte", attribution,
    },
    releases: [release(gameId)],
    ...overrides,
  } as FeaturedReleaseItem;
}

function week(items: FeaturedReleaseItem[], overrides: Partial<FeaturedReleases> = {}) {
  return toFeaturedReleasesViewModel({
    granularity: "week",
    week: "2026-W47",
    evaluatedOn: "2026-11-18",
    window: { from: "2026-11-16", to: "2026-11-22" },
    navigation: { previous: "2026-W46", next: "2026-W48" },
    selection: { status: "ranked", popularityFreshness: "fresh", popularityObservedAt: "2026-11-18T05:00:00Z" },
    items,
    ...overrides,
  } as FeaturedReleases);
}

function games(carousel: ReturnType<typeof toCarousel>): GameSlide[] {
  return carousel.status === "ready"
    ? carousel.slides.filter((slide): slide is GameSlide => slide.kind === "game")
    : [];
}

describe("toCarousel", () => {
  it("opens with every featured cover, then the week's release, the other games in rank order and a closing slide", () => {
    const carousel = toCarousel(week([item("a"), item("b"), item("c")]));

    expect(carousel.status).toBe("ready");
    if (carousel.status !== "ready") return;
    expect(carousel.slides.map((slide) => slide.kind)).toEqual(["cover", "game", "game", "game", "closing"]);
    expect(carousel.slides[0]).toEqual({
      kind: "cover",
      heading: { lead: "Lanzamientos de la", accent: "semana" },
      range: "16–22 nov 2026",
      covers: [
        { url: "https://images.igdb.com/cover.jpg", fit: "fill" },
        { url: "https://images.igdb.com/cover.jpg", fit: "fill" },
        { url: "https://images.igdb.com/cover.jpg", fit: "fill" },
      ],
    });
    expect(games(carousel).map((slide) => [slide.featured, slide.title]))
      .toEqual([[true, "Juego a"], [false, "Juego b"], [false, "Juego c"]]);
    expect(carousel.slides.at(-1)).toMatchObject({
      kind: "closing", host: "gameometro.com", cue: "Enlace en el perfil", credit: "Datos e imágenes: IGDB",
    });
    expect(carousel.fileStem).toBe("gameometro-lanzamientos-2026-W47");
  });

  it("never holds more than six games, whatever the response carries", () => {
    const many = Array.from({ length: 9 }, (_, index) => item(`g${index}`));

    const carousel = toCarousel(week(many));

    expect(games(carousel)).toHaveLength(MAX_GAME_SLIDES);
    expect(carousel.status === "ready" ? carousel.slides : []).toHaveLength(8);
    expect(carousel.status === "ready" && carousel.slides[0]?.kind === "cover" ? carousel.slides[0].covers : [])
      .toHaveLength(MAX_GAME_SLIDES);
  });

  it("produces fewer slides for a week with fewer featured games", () => {
    const carousel = toCarousel(week([item("solo")]));

    expect(carousel.status === "ready" ? carousel.slides.map((slide) => slide.kind) : [])
      .toEqual(["cover", "game", "closing"]);
  });

  it("is empty, with no slides, when the week has no featured game", () => {
    const carousel = toCarousel(week([], { selection: { status: "no_qualifying_releases" } }));

    expect(carousel).toEqual({ status: "empty", period: "2026-W47", range: "del 16 al 22 de noviembre de 2026" });
  });

  it("seals a day-precision date with its weekday and excludes imprecise dates", () => {
    const carousel = toCarousel(week([
      item("day"),
      item("month", { releases: [release("month", { releaseDate: { precision: "month", value: "2026-11" } })] }),
    ] as FeaturedReleaseItem[]));

    const [day, month] = games(carousel);
    expect(day).toMatchObject({ day: { day: "20", weekday: "VIERNES", monthYear: "NOV 2026" }, date: "20 de noviembre de 2026" });
    expect(month).toBeUndefined();
    expect(toSlideDay("2026-11-24")).toEqual({ day: "24", weekday: "MARTES", monthYear: "NOV 2026" });
    expect(toSlideDay(null)).toBeNull();
  });

  it("shows every platform once with its mark, keeps an unknown one by name, and two genres", () => {
    const carousel = toCarousel(week([item("a", {
      genres: [{ genreId: "30000000-0000-4000-8000-000000000001", name: "Aventura" },
        { genreId: "30000000-0000-4000-8000-000000000002", name: "Rol" }],
      releases: [
        release("a"),
        release("a", { releaseId: "pc", platform: { platformId: "10000000-0000-4000-8000-000000000003", name: "PC (Microsoft Windows)" } }),
        release("a", { releaseId: "ps5-eu", region: { regionId: "20000000-0000-4000-8000-000000000002", name: "Europa" } }),
        release("a", { releaseId: "stadia", releaseDate: { precision: "day", value: "2026-11-21" },
          platform: { platformId: "10000000-0000-4000-8000-000000000099", name: "Stadia" } }),
      ],
    })]));

    expect(games(carousel)[0]).toMatchObject({
      platforms: [
        { name: "PlayStation 5", logo: "playstation-5" },
        { name: "PC (Microsoft Windows)", logo: "windows" },
        { name: "Stadia", logo: null },
      ],
      genres: ["Aventura", "Rol"],
    });
  });

  it("prefers the game's landscape art, then its cover shown whole, then the product fallback", () => {
    const cover = item("cover", { featuredImage: {
      kind: "cover", presentation: "contain", url: "https://images.igdb.com/cover-big.jpg",
      compactUrl: "https://images.igdb.com/cover-small.jpg", alternativeText: "Portada", attribution,
    } });
    const none = item("none", {
      primaryCover: { kind: "fallback", url: "/assets/covers/fallback.svg", alternativeText: "Sin portada", attribution: null },
      featuredImage: { kind: "fallback", presentation: "fill", url: "/assets/featured/fallback.svg",
        compactUrl: "/assets/featured/fallback.svg", alternativeText: "Sin imagen", attribution: null },
    } as Partial<FeaturedReleaseItem>);

    const carousel = toCarousel(week([item("art"), item("second"), cover, none]));

    expect(games(carousel).map((slide) => slide.art)).toEqual([
      { url: "https://images.igdb.com/art.jpg", fit: "fill" },
      { url: "https://images.igdb.com/art.jpg", fit: "fill" },
      { url: "https://images.igdb.com/cover-big.jpg", fit: "contain" },
      { url: "/assets/featured/fallback.svg", fit: "fill" },
    ]);
    expect(carousel.status === "ready" && carousel.slides[0]?.kind === "cover" ? carousel.slides[0].covers.at(-1) : null)
      .toEqual({ url: "/assets/covers/fallback.svg", fit: "fill" });
  });

  it("carries no score onto any slide", () => {
    const carousel = toCarousel(week([item("rated", { scores: {
      community: { status: "available", mean: 8.4, count: 1234 },
    } })]));

    expect(JSON.stringify(carousel)).not.toMatch(/8[,.]4|valoraci/);
  });

  it("lists only dated titles in calendar order, leaving slides in rank order", () => {
    const carousel = toCarousel(week([
      item("a"),
      item("b", { releases: [release("b", { releaseDate: { precision: "unknown", value: null } })] }),
      item("c", { releases: [release("c", { releaseDate: { precision: "day", value: "2026-11-18" } })] }),
    ]));
    if (carousel.status !== "ready") throw new Error("Missing carousel");
    expect(games(carousel).map((game) => game.title)).toEqual(["Juego a", "Juego c"]);
    expect(composeCaption(carousel, "Instagram", "Tu lista de pendientes pide tregua.").text).toBe([
      "Tu lista de pendientes pide tregua.",
      "",
      "Lanzamientos destacados del 16 al 22 de noviembre de 2026:",
      "",
      "18 nov · Juego c",
      "20 nov · Juego a",
      "",
      "Más información en gameometro.com. Enlace en el perfil.",
      "",
      "#Gameómetro #Lanzamientos #Videojuegos",
    ].join("\n"));
  });

  it("counts X links and emoji, fits whole lines and protects the opening at 280", () => {
    const carousel = toCarousel(week([item("a"), item("b")]));
    if (carousel.status !== "ready") throw new Error("Missing carousel");
    const draft = (opening: string) => composeCaption(carousel, "X", opening);
    expect(draft("🎮").count).toBe(draft("xx").count);
    expect(draft("https://gameometro.com/test").count).toBe(draft("x".repeat(23)).count);
    expect(draft("").text).toContain("?week=2026-W47&utm_source=x&utm_medium=social&utm_campaign=weekly-carousel");
    const base = draft("x".repeat(280));
    const exact = "x".repeat(560 - Number(base.count));
    expect(draft(exact)).toMatchObject({ count: 280, valid: true, omitted: 2 });
    expect(draft(exact + "x")).toMatchObject({ count: 281, valid: false });
    expect(draft(exact.slice(20)).text).toContain("20 nov · Juego a\n\nhttps:");
  });

  it("describes every slide in words for assistive technology", () => {
    const carousel = toCarousel(week([item("a"), item("b")]));
    const slides = carousel.status === "ready" ? carousel.slides : [];

    expect(slides.map(describeSlide)).toEqual([
      "Portada: Lanzamientos de la semana, 16–22 nov 2026. 2 portadas de juegos.",
      "Lanzamiento de la semana: Juego a. 20 de noviembre de 2026. PlayStation 5.",
      "Juego b. 20 de noviembre de 2026. PlayStation 5.",
      "Cierre: ¿Cuál vas a jugar? Todos los lanzamientos de la semana, filtrados por tus plataformas. gameometro.com. Enlace en el perfil. Datos e imágenes: IGDB.",
    ]);
  });
});
