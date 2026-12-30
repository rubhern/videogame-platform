import { vi } from "vitest";

import type { components } from "../shared/api/generated/schema";

type FeaturedReleases = components["schemas"]["FeaturedReleases"];
type FeaturedItem = FeaturedReleases["items"][number];
type ReleaseCalendar = components["schemas"]["ReleaseCalendar"];
type GameRankingPage = components["schemas"]["GameRankingPage"];
type RankingItem = GameRankingPage["items"][number];
type ReleasePage = components["schemas"]["ReleasePage"];
type LibraryPage = components["schemas"]["LibraryPage"];
type WishlistPage = components["schemas"]["WishlistPage"];
type PersonalRatingPage = components["schemas"]["PersonalRatingPage"];

const PS5 = { platformId: "10000000-0000-4000-8000-000000000001", name: "PlayStation 5" };
const WORLD = { regionId: "20000000-0000-4000-8000-000000000001", name: "Mundial" };

const fallbackCover = {
  kind: "fallback",
  url: "/assets/covers/fallback.svg",
  alternativeText: "Portada oficial no disponible",
  attribution: null,
} as const;

function release(gameId: string, day: string) {
  return {
    releaseId: `release-${gameId}`,
    stage: "full_release",
    gameId,
    platform: PS5,
    region: WORLD,
    releaseDate: { precision: "day", value: day },
    status: "scheduled",
    provenance: { sourceKind: "external_provider", sourceName: "IGDB", sourceEntityType: "release_date" },
    verificationLevel: "provider_only",
    reviewStatus: "not_required",
  } as const;
}

/** One featured game of the fixture week, released on `day` on PlayStation 5. */
export function featuredGame(id: string, title: string, day: string): FeaturedItem {
  return {
    gameId: id,
    slug: id,
    canonicalTitle: title,
    primaryCover: fallbackCover,
    featuredImage: {
      kind: "fallback",
      presentation: "fill",
      url: "/assets/featured/fallback.svg",
      compactUrl: "/assets/featured/fallback.svg",
      alternativeText: `Imagen destacada no disponible de ${title}`,
      attribution: null,
    },
    releases: [release(id, day)],
    genres: [{ genreId: "adventure", name: "Aventura" }],
  };
}

/** The current week, 26 Oct–1 Nov 2026, evaluated on Wednesday 28 October. */
export const homeFeatured: FeaturedReleases = {
  granularity: "week",
  week: "2026-W44",
  evaluatedOn: "2026-10-28",
  window: { from: "2026-10-26", to: "2026-11-01" },
  navigation: { previous: "2026-W43", next: "2026-W45" },
  selection: { status: "ranked", popularityFreshness: "fresh", popularityObservedAt: "2026-10-27T05:00:00Z" },
  items: [
    featuredGame("phantom", "Phantom Blade Zero", "2026-10-29"),
    featuredGame("wolf", "The Wolf Among Us Remastered", "2026-10-29"),
    featuredGame("queen", "Queen's Domain", "2026-10-30"),
    featuredGame("lizards", "Terrible Lizards", "2026-10-29"),
    featuredGame("nun", "Remothered: Red Nun's Legacy", "2026-10-27"),
    featuredGame("racer", "Star Wars: Galactic Racer", "2026-10-30"),
  ],
};

/** The same games as the current month, the default Destacados period. */
export const homeFeaturedMonth: FeaturedReleases = {
  granularity: "month",
  month: "2026-10",
  evaluatedOn: homeFeatured.evaluatedOn,
  window: { from: "2026-10-01", to: "2026-10-31" },
  navigation: { previous: "2026-09", next: "2026-11" },
  selection: homeFeatured.selection,
  items: homeFeatured.items,
};

/** October from the 28th: three days with highlighted games, so November is read as well. */
export const homeCalendar: ReleaseCalendar = {
  month: "2026-10",
  evaluatedOn: "2026-10-28",
  window: { from: "2026-10-01", to: "2026-10-31" },
  navigation: { first: "2026-10", last: "2027-03", next: "2026-11" },
  activeFilters: { platformIds: [], regionIds: [] },
  availableFilters: { platforms: [PS5], regions: [WORLD] },
  days: [
    { date: "2026-10-28", gameCount: 1, expectationLevel: 2 },
    { date: "2026-10-29", gameCount: 5, expectationLevel: 5 },
    { date: "2026-10-30", gameCount: 1, expectationLevel: 2 },
  ],
  presentation: { dayPreviewSize: 3 },
};

export const homeNextCalendar: ReleaseCalendar = {
  ...homeCalendar,
  month: "2026-11",
  window: { from: "2026-11-01", to: "2026-11-30" },
  navigation: { first: "2026-10", last: "2027-03", previous: "2026-10", next: "2026-12" },
  days: [
    { date: "2026-11-03", gameCount: 2, expectationLevel: 3 },
    { date: "2026-11-05", gameCount: 2, expectationLevel: 3 },
  ],
};

export const homeReleases: ReleasePage = {
  evaluatedOn: homeFeatured.evaluatedOn,
  window: { from: "2026-10-29", to: "2026-11-27" },
  activeFilters: { platformIds: [], regionIds: [] },
  availableFilters: { platforms: [PS5], regions: [WORLD] },
  items: [
    ...homeFeatured.items.filter(item => item.gameId !== "nun"),
    featuredGame("nun", "Remothered: Red Nun's Legacy", "2026-11-10"),
    featuredGame("atmosfar", "Atmosfar", "2026-11-27"),
  ],
  page: { number: 1, size: 7, totalItems: 52, totalPages: 8 },
};

export const homeArrivals: ReleasePage = {
  ...homeReleases,
  window: { from: "2026-09-29", to: "2026-10-28" },
  items: [
    featuredGame("wolf", "The Wolf Among Us Remastered", "2026-10-28"),
    featuredGame("ori", "Ori", "2026-09-29"),
    featuredGame("keeper", "Keeper", "2026-10-28"),
    featuredGame("fable", "Fable", "2026-10-14"),
  ].map(item => ({ ...item, releases: item.releases.map(release => ({ ...release, status: "released" as const })) })),
  page: { number: 1, size: 13, totalItems: 4, totalPages: 1 },
};

function rankedGame(position: number, title: string, source: "igdb_players" | "gameometro_community"): RankingItem {
  return {
    position,
    gameId: `ranked-${position}`,
    slug: `ranked-${position}`,
    canonicalTitle: title,
    primaryCover: fallbackCover,
    genres: [{ genreId: "rpg", name: "Rol" }],
    releaseSummary: { platforms: [PS5], totalPlatforms: 1, earliestKnownYear: 2015, latestKnownYear: 2015 },
    score:
      source === "igdb_players"
        ? {
            source: "igdb",
            kind: "player",
            value: 9.5 - position / 10,
            scale: 10,
            count: 5494 - position,
            attribution: { label: "Jugadores IGDB", sourceUrl: `https://www.igdb.com/games/ranked-${position}` },
            observedAt: "2026-10-20T08:00:00Z",
          }
        : { source: "gameometro", kind: "community", value: 10, scale: 10, count: 1 },
  };
}

/** A source's first TOPómetro page; the community ranking may hold no game yet. */
export function homeRanking(
  source: "igdb_players" | "gameometro_community",
  titles: readonly string[] = ["The Witcher 3: Wild Hunt", "The Legend of Zelda: Breath of the Wild", "Hollow Knight: Silksong"],
): GameRankingPage {
  return {
    source,
    minimumRatings: source === "igdb_players" ? 50 : 1,
    items: titles.map((title, index) => rankedGame(index + 1, title, source)),
    page: { number: 1, size: 20, totalItems: titles.length, totalPages: titles.length === 0 ? 0 : 1 },
  };
}

/** A player's library read for the home: what they are playing now and the counts of every state. */
export function homeLibrary(
  playing: readonly { id: string; title: string; since: string }[] = [],
  counts: Partial<LibraryPage["counts"]> = {},
): LibraryPage {
  const all = { wished: 0, backlog: 0, playing: playing.length, completed: 0, abandoned: 0, ...counts };
  return {
    items: playing.map(({ id, title, since }) => ({
      gameId: id,
      slug: id,
      canonicalTitle: title,
      primaryCover: fallbackCover,
      state: "playing",
      stateChangedAt: since,
      released: true,
    })),
    counts: { ...all, total: all.wished + all.backlog + all.playing + all.completed + all.abandoned },
    page: { number: 1, size: 3, totalItems: all.playing, totalPages: all.playing === 0 ? 0 : 1 },
    ratedWithoutState: 0,
  };
}

/** The first games of a player's wishlist, in their own order. */
export function homeWishlist(items: WishlistPage["items"] = [], totalItems = items.length): WishlistPage {
  return { items, page: { number: 1, size: 3, totalItems, totalPages: totalItems === 0 ? 0 : 1 } };
}

export function wishedGame(id: string, title: string, timing: "upcoming" | "released" | "undated", day?: string) {
  return {
    gameId: id,
    slug: id,
    canonicalTitle: title,
    primaryCover: fallbackCover,
    timing,
    releaseDate: day === undefined ? { precision: "unknown", value: null } : { precision: "day", value: day },
  } as const;
}

/** Only the total of a player's ratings is read on the home. */
export function homeRatings(totalItems = 0): PersonalRatingPage {
  return { items: [], page: { number: 1, size: 1, totalItems, totalPages: totalItems } };
}

type Handler = (url: URL) => Response | Promise<Response>;

export type HomeApi = Partial<
  Record<
    | "session" | "preferences" | "featured" | "calendar" | "releases" | "rankings" | "platforms" | "votes" | "visits"
    | "library" | "wishlist" | "ratings" | "annual" | "spanish",
    Handler
  >
>;

const defaults: Required<HomeApi> = {
  session: () => Response.json({ authenticated: false }),
  preferences: () => Response.json({ configured: true, platforms: [] }),
  featured: (url) => Response.json(url.searchParams.get("granularity") === "month" ? homeFeaturedMonth : homeFeatured),
  spanish: () => Response.json({
    window: { from: "2026-01-01", to: "2026-12-31" },
    selection: { status: "no_qualifying_releases" },
    items: [],
  }),
  annual: () => Response.json({
    window: { from: "2027-01-01", to: "2027-12-31" },
    selection: { status: "no_qualifying_releases" },
    items: [],
  }),
  calendar: (url) => Response.json(url.searchParams.get("month") === "2026-11" ? homeNextCalendar : homeCalendar),
  releases: url => Response.json(url.searchParams.has("includeFeaturedMedia") ? homeReleases : homeArrivals),
  rankings: (url) =>
    Response.json(homeRanking(url.searchParams.get("source") === "gameometro_community" ? "gameometro_community" : "igdb_players")),
  votes: () => Response.json({ items: [] }),
  visits: () => Response.json({ items: [] }),
  platforms: () => Response.json({ items: [PS5, { platformId: "ps4", name: "PlayStation 4" }] }),
  library: () => Response.json(homeLibrary()),
  wishlist: () => Response.json(homeWishlist()),
  ratings: () => Response.json(homeRatings()),
};

const routes: [string, keyof HomeApi][] = [
  ["/api/v1/session", "session"],
  ["/api/v1/me/platform-preferences", "preferences"],
  ["/api/v1/featured-releases", "featured"],
  ["/api/v1/featured-releases/current-year", "spanish"],
  ["/api/v1/next-year-highlights", "annual"],
  ["/api/v1/release-calendar", "calendar"],
  ["/api/v1/releases", "releases"],
  ["/api/v1/game-rankings", "rankings"],
  ["/api/v1/home-rankings/votes", "votes"],
  ["/api/v1/home-rankings/visits", "visits"],
  ["/api/v1/platforms", "platforms"],
  ["/api/v1/me/library", "library"],
  ["/api/v1/me/wishlist", "wishlist"],
  ["/api/v1/me/ratings", "ratings"],
];

/** Stubs the bounded reads the home composes, public and personal; any one can be replaced to fail or empty. */
export function stubHomeApi(api: HomeApi = {}) {
  const handlers = { ...defaults, ...api };
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const url = new URL(input instanceof Request ? input.url : String(input));
    if (url.pathname === "/api/v1/me/library/states") return Response.json({ entries: [] });
    if (url.pathname === "/api/v1/me/notifications") return Response.json({ items: [] });
    const route = routes.find(([path]) => url.pathname === path);
    return route === undefined ? new Response(null, { status: 404 }) : handlers[route[1]](url);
  });
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

/** The paths and queries the home read, in order. */
export function requestedPaths(fetchMock: ReturnType<typeof stubHomeApi>): string[] {
  return fetchMock.mock.calls.map((call) => {
    const url = new URL(call[0] instanceof Request ? call[0].url : String(call[0]));
    return url.pathname + url.search;
  });
}
