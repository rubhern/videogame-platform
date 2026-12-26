import { readDiscoveryPlatformKey, PLATFORM_PARAM } from "../platforms/platform-context";
import { SPANISH_GAMES_PATH } from "../spanish-games/spanish-games-path";

/**
 * Navigable state of the featured releases (#151, #329): the calendar week, month or current year they
 * represent. It lives in the URL so a period stays shareable and survives browser navigation.
 * No period means the current period, which the API derives in `Europe/Madrid`; the browser
 * never decides "today", and the API alone states which periods may be offered. A value outside
 * the contract shape never reaches the API: the page returns to the current period instead, as it
 * does when the API rejects a period outside its navigation bounds.
 */
export type FeaturedGranularity = "week" | "month" | "year";

/** Stable release-attention destination, independent of the home and future TOPómetro. */
export const FEATURED_PATH = "/lanzamientos/destacados";
export const INDIE_FRAGMENT = "#indies";
export const NEXT_YEAR_HIGHLIGHTS_PATH = `${FEATURED_PATH}/mas-esperados`;

/**
 * The granularity Destacados and the home open on (owner decision, 2026-12-23; the week before
 * that, #329). Both routes, the switch and the canonical URLs follow this value. The server's
 * `FirstPaintImages` preloads the home's lead for the same period.
 */
export const DEFAULT_FEATURED_GRANULARITY: FeaturedGranularity = "month";

export type FeaturedSearch = {
  granularity: FeaturedGranularity;
  /** `YYYY-Www` for a week, `YYYY-MM` for a month, or null for the current period. */
  period: string | null;
  platform?: string;
  /** One product genre; only the Spanish section offers it. */
  genreId?: string;
  /** Destacados of **Videojuegos españoles** (#614), which opens on the year and has no week. */
  spanish?: true;
};

const GENRE_PARAM = "genreId";
const MAX_GENRE_CODE_POINTS = 100;

/** The granularity a section opens on, which its plain address stands for. */
function defaultGranularity(spanish: boolean): FeaturedGranularity {
  return spanish ? "year" : DEFAULT_FEATURED_GRANULARITY;
}

const MONTH = /^(?!0000)\d{4}-(0[1-9]|1[0-2])$/;
const WEEK = /^(?!0000)\d{4}-W(0[1-9]|[1-4]\d|5[0-3])$/;

function readGranularity(value: string | null): FeaturedGranularity | null {
  return value === "week" || value === "month" || value === "year" ? value : null;
}

/**
 * Reads the URL's period. A period names its own granularity; `granularity` alone selects the
 * current period. Anything else, malformed or contradictory, reads as the default.
 */
export function readFeaturedSearch(params: URLSearchParams, spanish = false): FeaturedSearch {
  const week = params.get("week");
  const month = params.get("month");
  const named = readGranularity(params.get("granularity"));
  const platform = readDiscoveryPlatformKey(params);
  const genreId = spanish ? readGenre(params.get(GENRE_PARAM)) : undefined;
  const context = {
    ...(platform === undefined ? {} : { platform }),
    ...(genreId === undefined ? {} : { genreId }),
    ...(spanish ? { spanish: true as const } : {}),
  };
  if (!spanish && week !== null && month === null && WEEK.test(week) && (named === null || named === "week")) {
    return { granularity: "week", period: week, ...context };
  }
  if (month !== null && week === null && MONTH.test(month) && (named === null || named === "month")) {
    return { granularity: "month", period: month, ...context };
  }
  if (week === null && month === null && named !== null && !(spanish && named === "week")) {
    return { granularity: named, period: null, ...context };
  }
  return { granularity: defaultGranularity(spanish), period: null, ...context };
}

function readGenre(value: string | null): string | undefined {
  const genre = value?.trim() ?? "";
  return genre === "" || Array.from(genre).length > MAX_GENRE_CODE_POINTS ? undefined : genre;
}

function featuredPath(search: Pick<FeaturedSearch, "spanish">): string {
  return search.spanish ? SPANISH_GAMES_PATH : FEATURED_PATH;
}

/**
 * The canonical route of a featured state: the Destacados route for the current period of the
 * default granularity, `?granularity=` for the other granularities, and the period alone otherwise.
 */
export function featuredSearchPath(search: FeaturedSearch): string {
  const params = new URLSearchParams();
  if (search.granularity !== "year" && search.period !== null) {
    params.set(search.granularity === "week" ? "week" : "month", search.period);
  } else if (search.granularity !== defaultGranularity(search.spanish === true)) {
    params.set("granularity", search.granularity);
  }
  if (search.platform !== undefined) params.set(PLATFORM_PARAM, search.platform);
  if (search.genreId !== undefined) params.set(GENRE_PARAM, search.genreId);
  const query = params.toString();
  return query === "" ? featuredPath(search) : `${featuredPath(search)}?${query}`;
}

/** The same period and scope on every platform. */
export function withoutPlatform({ granularity, period, genreId, spanish }: FeaturedSearch): FeaturedSearch {
  return {
    granularity,
    period,
    ...(genreId === undefined ? {} : { genreId }),
    ...(spanish === undefined ? {} : { spanish }),
  };
}

/** Whether the URL already is the canonical route of what it reads as. */
export function isCanonicalFeaturedSearch(params: URLSearchParams, spanish = false): boolean {
  const search = readFeaturedSearch(params, spanish);
  const current = params.toString();
  return featuredSearchPath(search) ===
    (current === "" ? featuredPath(search) : `${featuredPath(search)}?${current}`);
}
