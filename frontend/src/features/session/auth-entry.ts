import { readGotyYear } from "../game-of-the-year/game-of-the-year-path";
import { ANNUAL_RANKING_PATH } from "../rankings/ranking-search";
import { NEXT_YEAR_HIGHLIGHTS_PATH } from "../releases/featured-search";

/** Presentation guard; the BFF independently validates every destination before storing it. */
export function safeReturnTo(candidate: string | null): string {
  if (!candidate || candidate.length > 2048 || !candidate.startsWith("/")) return "/";
  const queryStart = candidate.indexOf("?");
  const path = queryStart < 0 ? candidate : candidate.slice(0, queryStart);
  const query = queryStart < 0 ? "" : candidate.slice(queryStart + 1);
  // Mirrors the BFF allowlist: Destacados's periods (plus the pre-#285 list keys it still
  // redirects), the release explorer's and the calendar's choices, search and the personal pages.
  const keys = path === "/" ? ["inicio", "fecha", "plataforma", "granularity", "week", "month", "view", "weeks", "platformIds", "regionIds", "page", "pageSize"]
    : path === "/lanzamientos/destacados" ? ["granularity", "week", "month", "plataforma"]
    : path === "/lanzamientos" ? ["from", "to", "sort", "includeApproximateDates", "platformIds", "regionIds", "page", "pageSize", "wishedOnly"]
    : path === "/lanzamientos/calendario" ? ["month", "day", "platformIds", "regionIds", "page", "wishedOnly"]
    : path === ANNUAL_RANKING_PATH ? ["source", "plataforma"]
    : path === "/topometro" || /^\/plataformas\/[a-z0-9-]{1,100}\/topometro$/u.test(path ?? "") ? ["source"]
    : path === "/mis-deseados" ? ["page"]
    : path === "/mis-juegos" ? ["estado", "page"]
    : path === "/search" ? ["q", "page", "pageSize"]
      : path === NEXT_YEAR_HIGHLIGHTS_PATH || readGotyYear(path) !== null || path === "/mi-perfil" || path === "/mis-puntuaciones" || path === "/mis-plataformas" || path === "/mis-puntuaciones/estadisticas" ? []
        : path === "/administracion/catalogo" ? ["tab", "year", "month"]
        : /^\/games\/[a-z0-9-]{1,100}(?:\/[a-z0-9-]{1,200})?$/.test(path ?? "") ? ["platformId", "regionId"]
          : null;
  if (!keys || candidate.includes("#") || candidate.includes("\\")) return "/";
  for (const [key, value] of new URLSearchParams(query)) {
    if (!keys.includes(key) || /[\p{Cc}\\%]/u.test(value)) return "/";
  }
  return candidate;
}

/** Full document navigation to the BFF; React never owns an authentication screen. */
export function authenticationStartUrl(returnTo: string, register = false): string {
  const params = new URLSearchParams({ returnTo: safeReturnTo(returnTo) });
  if (register) params.set("intent", "register");
  return `/auth/start?${params}`;
}
