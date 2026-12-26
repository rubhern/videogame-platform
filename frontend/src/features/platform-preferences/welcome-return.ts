import { HOME_PATH } from "../home/home-path";
import { FEATURED_PATH } from "../releases/featured-search";
import { CALENDAR_PATH } from "../releases/release-calendar-search";
import { RELEASES_PATH } from "../releases/releases-search";
import { SPANISH_GAMES_PATH, SPANISH_RELEASES_PATH } from "../spanish-games/spanish-games-path";

/** The first-run choice of preferred platforms (#295). */
export const WELCOME_PATH = "/bienvenida";

const MAX_RETURN_LENGTH = 2048;

const DISCOVERY_PATHS: readonly string[] = [
  HOME_PATH, FEATURED_PATH, RELEASES_PATH, CALENDAR_PATH, SPANISH_GAMES_PATH, SPANISH_RELEASES_PATH,
];

/**
 * The discovery destination the welcome returns to. Only the home (#382), Destacados, the explorer,
 * the calendar and the Spanish Destacados and Lanzamientos (#614), with their own query, are ever
 * followed; anything else, encoded tricks and other origins included, returns to the home.
 */
export function safeWelcomeReturn(candidate: string | null): string {
  if (candidate === null || candidate.length > MAX_RETURN_LENGTH) return HOME_PATH;
  if (!candidate.startsWith("/") || candidate.startsWith("//") || /[\\#%\p{Cc}]/u.test(candidate)) {
    return HOME_PATH;
  }
  const queryStart = candidate.indexOf("?");
  const path = queryStart < 0 ? candidate : candidate.slice(0, queryStart);
  return DISCOVERY_PATHS.includes(path) ? candidate : HOME_PATH;
}

export function welcomePath(returnTo: string): string {
  const destination = safeWelcomeReturn(returnTo);
  return destination === HOME_PATH
    ? WELCOME_PATH
    : `${WELCOME_PATH}?${new URLSearchParams({ returnTo: destination }).toString()}`;
}
