import { PLATFORM_PARAM, PLATFORMS_PATH } from "../platforms/platform-context";
import { SPANISH_TOPOMETRO_PATH } from "../spanish-games/spanish-games-path";

/** One ranking surface. Legacy platform bookmarks resolve to the equivalent filter. */
export const TOPOMETRO_PATH = "/topometro";
export const ANNUAL_RANKING_PATH = `${TOPOMETRO_PATH}/mejores-del-ano`;
export const ANNUAL_PREFERRED_PLATFORM = "mis-plataformas";

const madridYear = new Intl.DateTimeFormat("es-ES", { year: "numeric", timeZone: "Europe/Madrid" });

export function annualRankingYear(): string {
  return madridYear.format(new Date());
}

export function annualRankingTitle(year?: number, indieOnly = false, spanish = false): string {
  if (spanish) return `Mejores videojuegos españoles de ${year ?? annualRankingYear()}`;
  return `Mejores ${indieOnly ? "indies" : "juegos"} de ${year ?? annualRankingYear()}`;
}

export function annualRankingPath(source: RankingSource, platformKey?: string, indieOnly = false): string {
  const params = new URLSearchParams();
  if (source !== DEFAULT_RANKING_SOURCE) params.set(SOURCE_PARAMETER, source);
  if (platformKey !== undefined) params.set(PLATFORM_PARAM, platformKey);
  if (indieOnly) params.set("indie", "true");
  const search = params.toString();
  return search === "" ? ANNUAL_RANKING_PATH : `${ANNUAL_RANKING_PATH}?${search}`;
}

/** The destination's own segment under a platform. */
const TOPOMETRO_SEGMENT = "topometro";

/** `/plataformas/<key>/topometro`, where the key is a featured family's or a platform's own ID. */
const PLATFORM_TOPOMETRO = new RegExp(`^${PLATFORMS_PATH}/([^/]+)/${TOPOMETRO_SEGMENT}$`);

export const PLATFORM_TOPOMETRO_ROUTE = `${PLATFORMS_PATH.slice(1)}/:platformKey/${TOPOMETRO_SEGMENT}`;

export type RankingSource = "igdb" | "gameometro";

/** IGDB players cover most released games, so a cold-start ranking is never empty (#386). */
export const DEFAULT_RANKING_SOURCE: RankingSource = "igdb";

const SOURCE_PARAMETER = "source";

/** The contract's name for each source; the URL keeps the shorter, readable one. */
export const API_RANKING_SOURCE = {
  igdb: "igdb_players",
  gameometro: "gameometro_community",
} as const satisfies Record<RankingSource, string>;

/** Anything but an explicit `gameometro` reads as the default ranking, never as an error. */
export function readRankingSource(params: URLSearchParams): RankingSource {
  return params.get(SOURCE_PARAMETER) === "gameometro" ? "gameometro" : DEFAULT_RANKING_SOURCE;
}

/**
 * The canonical path of a source's ranking, globally or on one platform; the default source
 * carries no parameter.
 */
export function rankingPath(source: RankingSource, platformKey?: string): string {
  const params = new URLSearchParams();
  if (source !== DEFAULT_RANKING_SOURCE) params.set(SOURCE_PARAMETER, source);
  if (platformKey) params.set(PLATFORM_PARAM, platformKey);
  return params.size ? `${TOPOMETRO_PATH}?${params}` : TOPOMETRO_PATH;
}

/** The platform key a pathname names as a platform TOPómetro, or null for any other path. */
export function readPlatformRankingKey(pathname: string): string | null {
  const match = PLATFORM_TOPOMETRO.exec(pathname);
  if (match?.[1] === undefined) return null;
  try {
    return decodeURIComponent(match[1]);
  } catch {
    return null;
  }
}

/**
 * `spanish` ranks only the games of **Videojuegos españoles** (#614). It has one address, where
 * naming a year, the current one included, is what makes the ranking annual.
 */
export type RankingFilters = { genre?: string | undefined; year?: number | undefined; spanish?: true };

/** Whether a Spanish ranking's address names a year. */
export function readsSpanishYear(params: URLSearchParams): boolean {
  return /^\d{4}$/.test(params.get("year") ?? "");
}

export function readSpanishRankingFilters(params: URLSearchParams): RankingFilters {
  const year = readsSpanishYear(params) ? Number(params.get("year")) : undefined;
  return {
    genre: params.get("genreId") || undefined,
    year: year === Number(annualRankingYear()) ? undefined : year,
    spanish: true,
  };
}

export function readRankingFilters(params: URLSearchParams, annual: boolean): RankingFilters {
  const value = params.get("year");
  const year = annual && value && /^\d{4}$/.test(value) ? Number(value) : undefined;
  const genre = annual && params.get("indie") === "true" ? "indie" : params.get("genreId") || undefined;
  return { genre, year };
}

/** Current annual Indie retains its existing shared link. Every platform is a filter. */
export function rankingDestination(source: RankingSource, platform: string | undefined, annual: boolean, filters: RankingFilters) {
  const { genre, year } = filters;
  if (filters.spanish) {
    const params = new URLSearchParams(rankingPath(source, platform).split("?")[1]);
    if (annual) params.set("year", String(year ?? annualRankingYear()));
    if (genre) params.set("genreId", genre);
    return params.size ? `${SPANISH_TOPOMETRO_PATH}?${params}` : SPANISH_TOPOMETRO_PATH;
  }
  const indie = annual && year === undefined && genre === "indie";
  const base = annual ? annualRankingPath(source, platform, indie) : rankingPath(source, platform);
  const [path, search] = base.split("?");
  const params = new URLSearchParams(search);
  if (annual && year !== undefined) params.set("year", String(year));
  if (genre && !indie) params.set("genreId", genre);
  return params.size ? `${path}?${params}` : base;
}

// A few imported editions carry their original game's date before the hardware shipped.
const hardwareLaunch: Readonly<Record<string, number>> = {
  "10000000-0000-4000-8000-000000000001": 2020,
  "10000000-0000-4000-8000-000000000002": 2025,
  "10000000-0000-4000-8000-000000000004": 2020,
};

export function rankingYears(platformIds: readonly string[], available?: readonly number[]) {
  const current = Number(annualRankingYear());
  const first = Math.min(...platformIds.map((id) => hardwareLaunch[id] ?? 0));
  return Array.from({ length: 10 }, (_, index) => current - index)
    .filter((year) => !platformIds.length || (year >= first && (!available || available.includes(year))));
}
