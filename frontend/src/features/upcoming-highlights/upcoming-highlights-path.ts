import { PLATFORM_PARAM, PLATFORMS_PATH } from "../platforms/platform-context";
import { SPANISH_UPCOMING_PATH } from "../spanish-games/spanish-games-path";

/** Platform in the path, one optional product genre in the query. */
export const GLOBAL_UPCOMING_PATH = "/lanzamientos/proximos";
const UPCOMING_SEGMENT = "proximos";

/** `/plataformas/<key>/proximos`, where the key is a featured family's or a platform's own ID. */
const UPCOMING_ROUTE = new RegExp(`^${PLATFORMS_PATH}/([^/]+)/${UPCOMING_SEGMENT}$`);

export const PLATFORM_UPCOMING_ROUTE = `${PLATFORMS_PATH.slice(1)}/:platformKey/${UPCOMING_SEGMENT}`;
export function platformUpcomingPath(platformKey: string, genreId = ""): string {
  const path = !platformKey ? GLOBAL_UPCOMING_PATH : `${PLATFORMS_PATH}/${encodeURIComponent(platformKey)}/${UPCOMING_SEGMENT}`;
  return genreId ? `${path}?${new URLSearchParams({ genreId })}` : path;
}

/** Próximos of **Videojuegos españoles** (#614): platform and genre both travel in the query. */
export function spanishUpcomingPath(platformKey: string, genreId = ""): string {
  const params = new URLSearchParams();
  if (platformKey) params.set(PLATFORM_PARAM, platformKey);
  if (genreId) params.set("genreId", genreId);
  return params.size ? `${SPANISH_UPCOMING_PATH}?${params}` : SPANISH_UPCOMING_PATH;
}

/** The platform key a pathname names as upcoming highlights, or null for any other path. */
export function readPlatformUpcomingKey(pathname: string): string | null {
  if (pathname === GLOBAL_UPCOMING_PATH) return "";
  const match = UPCOMING_ROUTE.exec(pathname);
  if (match?.[1] === undefined) return null;
  try {
    return decodeURIComponent(match[1]);
  } catch {
    return null;
  }
}
