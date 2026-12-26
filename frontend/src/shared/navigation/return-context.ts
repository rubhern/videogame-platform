import { isPlatformCataloguePath } from "../../features/platform-catalogue/platform-catalogue-search";
import { ANNUAL_RANKING_PATH, readPlatformRankingKey } from "../../features/rankings/ranking-search";
import { readGotyYear } from "../../features/game-of-the-year/game-of-the-year-path";
import { FEATURED_PATH, NEXT_YEAR_HIGHLIGHTS_PATH } from "../../features/releases/featured-search";
import { isSpanishGamesPath } from "../../features/spanish-games/spanish-games-path";
import { readPlatformUpcomingKey } from "../../features/upcoming-highlights/upcoming-highlights-path";
import { HOME_PATH, homeSearchPath, legacyHomeRedirect, readHomeSearch } from "../../features/home/home-path";
import type { Location } from "react-router-dom";

/**
 * Where a game page was opened from, so its back action can name and restore that screen (#285).
 *
 * The origin travels in the history entry's React Router state, never in the URL: a shared game
 * link stays clean and a personal search never leaks into it. A reload or browser history keeps
 * the entry's state; a direct link has none and falls back to Destacados. State is browser input,
 * so it is validated on every read and only ever names one of the product's own list routes.
 */
export type ReturnOrigin =
  | "home"
  | "featured"
  | "next-year-highlights"
  | "topometro"
  | "annual-ranking"
  | "goty"
  | "platform-catalogue"
  | "platform-upcoming"
  | "releases"
  | "release-calendar"
  | "spanish-games"
  | "search"
  | "my-ratings"
  | "rating-insights";

/**
 * The state a link into a game page carries. `dayFrame` keeps Explorar lanzamientos' day bar as it
 * was; it is presentation context, revalidated by the explorer when it returns.
 */
export type GameLinkState = { returnTo: { path: string; entry: string; dayFrame?: DayFrame } };

/** The state a return navigation carries: the history entry whose reading position it restores. */
export type ReturnNavigationState = { restoreEntry: string; dayFrame?: DayFrame };

type DayFrame = { from: string; to: string };

export type ReturnContext = {
  origin: ReturnOrigin;
  /** The origin's path and query, ready for a link. */
  path: string;
  label: string;
  state: ReturnNavigationState;
};

const ORIGINS: Record<string, ReturnOrigin> = {
  [HOME_PATH]: "home",
  [FEATURED_PATH]: "featured",
  [NEXT_YEAR_HIGHLIGHTS_PATH]: "next-year-highlights",
  "/lanzamientos": "releases",
  "/lanzamientos/calendario": "release-calendar",
  "/topometro": "topometro",
  [ANNUAL_RANKING_PATH]: "annual-ranking",
  "/search": "search",
  "/mis-puntuaciones": "my-ratings",
  "/mis-puntuaciones/estadisticas": "rating-insights",
};

const LABELS: Record<ReturnOrigin, string> = {
  home: "Volver al inicio",
  featured: "Volver a Destacados",
  "next-year-highlights": "Volver a Más esperados",
  releases: "Volver a lanzamientos",
  "release-calendar": "Volver al calendario",
  topometro: "Volver al TOPómetro",
  "annual-ranking": "Volver a Mejores juegos del año",
  goty: "Volver al GOTY",
  "platform-catalogue": "Volver al catálogo",
  "platform-upcoming": "Volver a Próximos destacados",
  "spanish-games": "Volver a videojuegos españoles",
  search: "Volver a resultados",
  "my-ratings": "Volver a mis puntuaciones",
  "rating-insights": "Volver a tus estadísticas",
};

/** Without a known origin the game page returns to Destacados. */
export const DEFAULT_RETURN: Pick<ReturnContext, "path" | "label"> = {
  path: FEATURED_PATH,
  label: LABELS.featured,
};

const MAX_PATH_LENGTH = 2048;
const ENTRY_KEY = /^[A-Za-z0-9_-]{1,64}$/;
const BASE = "https://gameometro.invalid";

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}

/** Only the shape of a frame of two calendar-day strings; the explorer validates the days. */
function readFrame(state: unknown): DayFrame | undefined {
  if (!isRecord(state) || !isRecord(state.dayFrame)) return undefined;
  const { from, to } = state.dayFrame;
  const day = /^\d{4}-\d{2}-\d{2}$/;
  return typeof from === "string" && typeof to === "string" && day.test(from) && day.test(to)
    ? { from, to }
    : undefined;
}

function readEntry(value: unknown): string | null {
  return typeof value === "string" && ENTRY_KEY.test(value) ? value : null;
}

/**
 * The history entry a location stands for when saving or restoring its reading position: a
 * return navigation stands for the entry it returns to, any other location for itself.
 */
export function historyEntry(location: Pick<Location, "key" | "state">): string {
  const state: unknown = location.state;
  return (isRecord(state) ? readEntry(state.restoreEntry) : null) ?? location.key;
}

/** Only a same-origin path to one of the list routes is a return target; anything else is none. */
function originOf(path: string): { origin: ReturnOrigin; path: string } | null {
  if (path.length > MAX_PATH_LENGTH || !path.startsWith("/") || path.startsWith("//")) return null;
  if (path.includes("\\")) return null;
  let url: URL;
  try {
    url = new URL(path, BASE);
  } catch {
    return null;
  }
  if (url.origin !== BASE) return null;
  // A former landing link names the explorer or a featured period.
  const legacy = url.pathname === HOME_PATH ? legacyHomeRedirect(url.searchParams) : null;
  if (legacy !== null) {
    return { origin: legacy.startsWith(FEATURED_PATH) ? "featured" : "releases", path: legacy };
  }
  // A platform's catalogue (#389), TOPómetro (#387) and upcoming highlights (#388) name their
  // platform in the path.
  const origin = isPlatformCataloguePath(url.pathname)
    ? "platform-catalogue"
    : readPlatformRankingKey(url.pathname) !== null
      ? "topometro"
      : readPlatformUpcomingKey(url.pathname) !== null
        ? "platform-upcoming"
        : readGotyYear(url.pathname) !== null
          ? "goty"
          : isSpanishGamesPath(url.pathname)
            ? "spanish-games"
            : ORIGINS[url.pathname];
  if (origin === undefined) return null;
  if (origin === "home") {
    const { featured, selected, platformKey } = readHomeSearch(url.searchParams);
    return { origin, path: homeSearchPath(featured, selected, platformKey) };
  }
  return { origin, path: `${url.pathname}${url.search}` };
}

/** The state a link into a game page carries from `location`, or none from any other screen. */
export function gameLinkState(
  location: Pick<Location, "pathname" | "search" | "key" | "state">,
): GameLinkState | undefined {
  const origin = originOf(`${location.pathname}${location.search}`);
  if (origin === null) return undefined;
  const dayFrame = readFrame(location.state);
  return {
    returnTo: {
      path: origin.path,
      entry: historyEntry(location),
      ...(dayFrame === undefined ? {} : { dayFrame }),
    },
  };
}

/** The validated origin of a game page's history entry, or null for a direct link or bad state. */
export function readReturnContext(state: unknown): ReturnContext | null {
  if (!isRecord(state) || !isRecord(state.returnTo)) return null;
  const { path, entry } = state.returnTo;
  const restoreEntry = readEntry(entry);
  const origin = typeof path === "string" ? originOf(path) : null;
  if (origin === null || restoreEntry === null) return null;
  const dayFrame = readFrame(state.returnTo);
  return {
    origin: origin.origin,
    path: origin.path,
    label: LABELS[origin.origin],
    state: { restoreEntry, ...(dayFrame === undefined ? {} : { dayFrame }) },
  };
}
