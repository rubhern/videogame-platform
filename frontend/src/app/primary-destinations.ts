import { useLocation } from "react-router-dom";

import { GOTY_PATH, readGotyYear } from "../features/game-of-the-year/game-of-the-year-path";
import { GLOBAL_UPCOMING_PATH } from "../features/upcoming-highlights/upcoming-highlights-path";
import { FEATURED_PATH, NEXT_YEAR_HIGHLIGHTS_PATH } from "../features/releases/featured-search";
import { CALENDAR_PATH } from "../features/releases/release-calendar-search";
import { readReleasesSearch, RELEASES_PATH, releasesSearchPath } from "../features/releases/releases-search";
import { PLATFORMS_PATH } from "../features/platforms/platform-context";
import { useMadridDay } from "../features/releases/madrid-day";
import { isSpanishGamesPath, spanishGamesDestinations } from "../features/spanish-games/spanish-games-path";
import { ANNUAL_RANKING_PATH, rankingDestination, readRankingFilters, TOPOMETRO_PATH } from "../features/rankings/ranking-search";

/** The Plataformas index (#287); a selected platform stays on the same path. */
export { GOTY_PATH, PLATFORMS_PATH };

export type ReleaseDestination = { label: string; path: string; to: string };

/**
 * The primary sections, shared by the desktop and phone menus so both
 * name, order and mark the same destinations: **Lanzamientos** (Destacados, Más esperados, Explorar,
 * Calendario), **Lo mejor** (general and annual rankings, and GOTY), **Plataformas** and
 * **Videojuegos españoles** (#614), whose five views each keep one plain address.
 */
export function usePrimaryDestinations() {
  const location = useLocation();
  const today = useMadridDay();
  const releases: ReleaseDestination[] = [
    { label: "Destacados", path: FEATURED_PATH, to: FEATURED_PATH },
    { label: "Próximos destacados", path: GLOBAL_UPCOMING_PATH, to: GLOBAL_UPCOMING_PATH },
    { label: "Más esperados", path: NEXT_YEAR_HIGHLIGHTS_PATH, to: NEXT_YEAR_HIGHLIGHTS_PATH },
    {
      label: "Explorar", path: RELEASES_PATH,
      // Explorar from the explorer itself keeps its filters and returns to the first page.
      to: location.pathname === RELEASES_PATH
        ? releasesSearchPath(readReleasesSearch(new URLSearchParams(location.search)), { page: 1 })
        : RELEASES_PATH,
    },
    { label: "Calendario", path: CALENDAR_PATH, to: CALENDAR_PATH },
  ];
  const calendarYear = Number(today.slice(0, 4));
  const previousYear = Number(today.slice(5, 7)) < 6 ? calendarYear - 1 : undefined;
  const year = String(previousYear ?? calendarYear);
  const annualRanking = rankingDestination("igdb", undefined, true, { year: previousYear });
  const indieRanking = rankingDestination("igdb", undefined, true, { year: previousYear, genre: "indie" });
  const rankings = [
    { path: TOPOMETRO_PATH, year: null, indieOnly: false },
    { path: annualRanking, year, indieOnly: false },
    { path: indieRanking, year, indieOnly: true },
  ];
  const onAnnualRanking = location.pathname === ANNUAL_RANKING_PATH;
  const selected = readRankingFilters(new URLSearchParams(location.search), onAnnualRanking);
  const onMenuYear = onAnnualRanking && String(selected.year ?? calendarYear) === year;
  const onIndieRanking = onMenuYear && selected.genre === "indie";
  const onAward = readGotyYear(location.pathname) !== null;
  const current = (path: string) => {
    if (path === indieRanking) return onIndieRanking ? "page" as const : undefined;
    if (path === annualRanking) return onMenuYear && !onIndieRanking ? "page" as const : undefined;
    if (location.pathname === path) return "page" as const;
    // A past edition is still inside the section its entry opens on the newest one.
    if (path === GOTY_PATH && onAward) return "true" as const;
    return path === PLATFORMS_PATH && location.pathname.startsWith(`${path}/`)
      ? ("true" as const)
      : undefined;
  };
  return {
    releases,
    releasesActive: releases.some(destination => destination.path === location.pathname),
    rankings,
    platformsActive: Boolean(current(PLATFORMS_PATH)),
    spanishGames: spanishGamesDestinations,
    spanishGamesActive: isSpanishGamesPath(location.pathname),
    bestActive: onAnnualRanking || onAward || location.pathname === TOPOMETRO_PATH,
    current,
  };
}
