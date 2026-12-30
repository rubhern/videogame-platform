import type { QueryClient } from "@tanstack/react-query";
import { redirect, replace, type LoaderFunctionArgs } from "react-router-dom";

import {
  SPANISH_CATALOGUE_PATH, SPANISH_GAMES_PATH, SPANISH_RELEASES_PATH, SPANISH_TOPOMETRO_PATH, SPANISH_UPCOMING_PATH,
} from "../features/spanish-games/spanish-games-path";
import { gameDetailsQueryOptions } from "../features/game-details/game-details-api";
import { gameOfTheYearQueryOptions } from "../features/game-of-the-year/game-of-the-year-api";
import { readGotyYear } from "../features/game-of-the-year/game-of-the-year-path";
import { HOME_PATH, legacyHomeRedirect, readHomeSearch } from "../features/home/home-path";
import { homeReleasesQueryOptions } from "../features/home/home-releases";
import { getRatingInsights } from "../features/ratings/rating-insights-api";
import { initialMyRatingsQuery, listMyRatings } from "../features/ratings/my-ratings-api";
import { FEATURED_PATH, NEXT_YEAR_HIGHLIGHTS_PATH, readFeaturedSearch } from "../features/releases/featured-search";
import { nextYearHighlightsQueryOptions } from "../features/releases/featured-releases-api";
import { readReleasesSearch, RELEASES_PATH } from "../features/releases/releases-search";
import { featuredReleasesQueryOptions } from "../features/releases/use-featured-releases-query";
import { releasesQueryOptions } from "../features/releases/use-releases-query";
import {
  CALENDAR_PATH,
  readCalendarSearch,
  toCalendarQuery,
} from "../features/releases/release-calendar-search";
import { releaseCalendarQueryOptions } from "../features/releases/use-release-calendar-query";
import { resolvePlatformFilter } from "../features/platform-preferences/interests";
import { hasSearchableQuery, readGameSearchParams } from "../features/search/game-search-params";
import { gameSearchQueryOptions } from "../features/search/use-game-search-query";
import {
  DEFAULT_RANKING_SOURCE,
  readPlatformRankingKey,
  rankingDestination,
  readRankingFilters,
  ANNUAL_PREFERRED_PLATFORM,
  ANNUAL_RANKING_PATH,
  readRankingSource,
  readSpanishRankingFilters,
  readsSpanishYear,
  TOPOMETRO_PATH,
} from "../features/rankings/ranking-search";
import { madridDay } from "../features/releases/madrid-day";
import { gameRankingQueryOptions } from "../features/rankings/use-game-ranking-query";
import { getSession } from "../features/session/session-api";
import { SESSION_QUERY_KEY } from "../features/session/use-session";
import {
  explorerRequestSearch,
} from "../features/platform-preferences/discovery-requests";
import {
  loadInterests,
  PLATFORM_PREFERENCES_QUERY_KEY,
  platformListQueryOptions,
} from "../features/platform-preferences/use-platform-preferences";
import {
  allPlatforms,
  featuredPlatforms,
  readDiscoveryPlatformKey,
  PLATFORMS_PATH,
  resolvePlatformContext,
} from "../features/platforms/platform-context";
import {
  readPlatformCatalogueKey,
  readPlatformCatalogueSearch,
} from "../features/platform-catalogue/platform-catalogue-search";
import { platformGamesQueryOptions } from "../features/platform-catalogue/use-platform-games-query";
import { readPlatformUpcomingKey } from "../features/upcoming-highlights/upcoming-highlights-path";
import { upcomingHighlightsQueryOptions } from "../features/upcoming-highlights/use-upcoming-highlights-query";
import type { PlatformPreferences } from "../features/platform-preferences/platform-preferences-api";
import { welcomePath } from "../features/platform-preferences/welcome-return";
import type { InterestsSwitch } from "../features/platform-preferences/interests-switch";

/**
 * A platform destination's context: a featured family by its key, any other platform through the
 * public directory, which is read either way for **Cambiar plataforma**.
 */
async function readPlatformContext(queryClient: QueryClient, key: string) {
  const directory = await queryClient.fetchQuery(platformListQueryOptions()).catch(() => undefined);
  if (!key) return allPlatforms;
  const featured = featuredPlatforms.find(
    (platform) => platform.key === key || platform.platformIds.includes(key),
  );
  return featured ?? (directory === undefined ? null : resolvePlatformContext(key, directory.items));
}

/** Complete the destination's read before the router restores its entry's scroll offset.
 * TanStack Query still owns data/errors; scroll offsets stay in memory; browser storage stays empty.
 *
 * Release discovery first resolves the visitor's preferred platforms (#295), so its read is already
 * the personal one. A signed-in visitor who has never chosen is offered the first-run choice once
 * per document, on the way into discovery only: rating returns land on a game page and personal or
 * search pages never redirect. The destination travels with the offer and is restored after it.
 */
export function routeReadiness(queryClient: QueryClient, interestsSwitch: InterestsSwitch) {
  let welcomeOffered = false;
  return async ({ request, params }: LoaderFunctionArgs) => {
    const url = new URL(request.url);
    // Former landing links resolve before hydration, so a pending destination keeps its loading
    // surface instead of mounting a redirect-only page with an empty outlet.
    const legacy = url.pathname === HOME_PATH ? legacyHomeRedirect(url.searchParams) : null;
    if (legacy !== null) return replace(legacy);
    if (url.pathname === HOME_PATH) {
      // The home is a way into discovery too: the first-run choice is offered here
      // once per document, and returns here. Its bounded public reads run side by side and share
      // their destinations' cache entries, so Back restores its height; a failed one only leaves
      // its own preview to retry.
      const interests = await loadInterests(queryClient);
      const preferences = queryClient.getQueryData<PlatformPreferences>(PLATFORM_PREFERENCES_QUERY_KEY);
      if (!welcomeOffered && preferences?.configured === false) {
        welcomeOffered = true;
        return redirect(welcomePath(url.pathname + url.search));
      }
      const { platformKey } = readHomeSearch(url.searchParams);
      const platform = platformKey === undefined ? null : await readPlatformContext(queryClient, platformKey);
      const { platformIds } = resolvePlatformFilter(platform?.platformIds ?? [], interestsSwitch.enabled(), interests);
      await Promise.all([
        queryClient.prefetchQuery(homeReleasesQueryOptions(madridDay(), platformIds)),
        ...([DEFAULT_RANKING_SOURCE, "gameometro"] as const).map((source) =>
          queryClient.ensureInfiniteQueryData(gameRankingQueryOptions(source)).catch(() => undefined),
        ),
        queryClient.prefetchQuery(platformListQueryOptions()),
      ]);
    } else if (url.pathname === NEXT_YEAR_HIGHLIGHTS_PATH) {
      await queryClient.prefetchQuery(nextYearHighlightsQueryOptions);
    } else if (url.pathname === FEATURED_PATH || url.pathname === RELEASES_PATH || url.pathname === CALENDAR_PATH ||
      url.pathname === SPANISH_GAMES_PATH || url.pathname === SPANISH_RELEASES_PATH) {
      const interests = await loadInterests(queryClient);
      const preferences = queryClient.getQueryData<PlatformPreferences>(PLATFORM_PREFERENCES_QUERY_KEY);
      if (!welcomeOffered && preferences?.configured === false) {
        welcomeOffered = true;
        return redirect(welcomePath(url.pathname + url.search));
      }
      if (url.pathname === FEATURED_PATH || url.pathname === SPANISH_GAMES_PATH) {
        const search = readFeaturedSearch(url.searchParams, url.pathname === SPANISH_GAMES_PATH);
        const platform = search.platform === undefined ? null : await readPlatformContext(queryClient, search.platform);
        await queryClient.prefetchQuery(
          featuredReleasesQueryOptions(
            search,
            resolvePlatformFilter(
              platform?.platformIds ?? [],
              interestsSwitch.enabled(),
              interests,
            ).platformIds,
          ),
        );
      } else if (url.pathname === CALENDAR_PATH) {
        const search = readCalendarSearch(url.searchParams);
        const { platformIds } = resolvePlatformFilter(
          search.platformIds,
          interestsSwitch.enabled(),
          interests,
        );
        if (!search.wishedOnly) {
          await queryClient.prefetchQuery(releaseCalendarQueryOptions(toCalendarQuery(search, platformIds)));
        }
      } else {
        const search = readReleasesSearch(url.searchParams, url.pathname === SPANISH_RELEASES_PATH);
        if (!search.wishedOnly) {
          await queryClient.prefetchQuery(
            releasesQueryOptions(explorerRequestSearch(search, interestsSwitch.enabled(), interests)),
          );
        }
      }
    } else if (url.pathname === ANNUAL_RANKING_PATH || url.pathname === TOPOMETRO_PATH || url.pathname === SPANISH_TOPOMETRO_PATH) {
      const spanish = url.pathname === SPANISH_TOPOMETRO_PATH;
      const annual = spanish ? readsSpanishYear(url.searchParams) : url.pathname === ANNUAL_RANKING_PATH;
      const key = readDiscoveryPlatformKey(url.searchParams);
      const source = readRankingSource(url.searchParams);
      const filters = spanish ? readSpanishRankingFilters(url.searchParams) : readRankingFilters(url.searchParams, annual);
      const prefetch = (ids: readonly string[]) =>
        queryClient.ensureInfiniteQueryData(
          gameRankingQueryOptions(source, ids, annual ? madridDay() : undefined, filters),
        ).catch(() => undefined);
      if (key === ANNUAL_PREFERRED_PLATFORM) {
        const interests = await loadInterests(queryClient);
        if (interests.status === "ready") {
          await prefetch(interests.platforms.map((option) => option.platformId).sort());
        }
      } else if (key === undefined) {
        await prefetch([]);
      } else {
        const platform = await readPlatformContext(queryClient, key);
        if (platform !== null) await prefetch(platform.platformIds);
      }
    } else if (url.pathname === SPANISH_CATALOGUE_PATH) {
      const context = await readPlatformContext(queryClient, readDiscoveryPlatformKey(url.searchParams) ?? "");
      if (context !== null) {
        await queryClient.prefetchQuery(
          platformGamesQueryOptions(readPlatformCatalogueSearch(url.searchParams, true), context),
        );
      }
    } else if (url.pathname === SPANISH_UPCOMING_PATH) {
      const context = await readPlatformContext(queryClient, readDiscoveryPlatformKey(url.searchParams) ?? "");
      if (context !== null) {
        await queryClient.prefetchQuery(
          upcomingHighlightsQueryOptions(context, url.searchParams.get("genreId") ?? "", true),
        );
      }
    } else if (readPlatformCatalogueKey(url.pathname) !== null) {
      // A platform's catalogue (#389) reads the directory to resolve a platform outside the
      // featured four, then the page the URL names, so Back restores its height.
      const context = await readPlatformContext(queryClient, readPlatformCatalogueKey(url.pathname) ?? "");
      if (context !== null) {
        await queryClient
          .prefetchQuery(
            platformGamesQueryOptions(readPlatformCatalogueSearch(url.searchParams), context),
          )
          .catch(() => undefined);
      }
    } else if (readPlatformRankingKey(url.pathname) !== null) {
      return replace(rankingDestination(readRankingSource(url.searchParams),
        readPlatformRankingKey(url.pathname) ?? undefined, false, readRankingFilters(url.searchParams, false)));
    } else if (readPlatformUpcomingKey(url.pathname) !== null) {
      // A platform's upcoming highlights (#388) resolve their platform the same way, then read
      // the one bounded ranking, so Back and the game page's way back restore their height.
      const context = await readPlatformContext(queryClient, readPlatformUpcomingKey(url.pathname) ?? "");
      if (context !== null) {
        await queryClient.prefetchQuery(upcomingHighlightsQueryOptions(context, url.searchParams.get("genreId") ?? "")).catch(() => undefined);
      }
    } else if (readGotyYear(url.pathname) !== null) {
      await queryClient.prefetchQuery(gameOfTheYearQueryOptions(readGotyYear(url.pathname) ?? undefined));
    } else if (url.pathname === PLATFORMS_PATH) {
      // The public directory (#287): Otras and its chosen card restore their height on Back.
      await queryClient.prefetchQuery(platformListQueryOptions());
    } else if (url.pathname === "/search") {
      const search = readGameSearchParams(url.searchParams);
      if (hasSearchableQuery(search)) await queryClient.prefetchQuery(gameSearchQueryOptions(search));
    } else if (params.gameId) {
      await queryClient.prefetchQuery(gameDetailsQueryOptions(params.gameId));
    } else if (url.pathname === "/mis-puntuaciones" || url.pathname === "/mis-puntuaciones/estadisticas") {
      const session = await queryClient.fetchQuery({
        queryKey: SESSION_QUERY_KEY,
        queryFn: ({ signal }) => getSession(undefined, signal),
      }).catch(() => null);
      if (session?.authenticated) {
        // gcTime: 0 is intentional. Do not create an unobserved personal query:
        // its collection timer can race the page's first subscription. Hand the
        // bounded, abortable read to the page, which seeds its observed query.
        if (url.pathname === "/mis-puntuaciones/estadisticas") {
          const data = await getRatingInsights(request.signal).catch(() => null);
          return data ? { data, sessionProof: session.csrfToken } : null;
        }
        return listMyRatings(initialMyRatingsQuery, request.signal).catch(() => null);
      }
    }
    return null;
  };
}
