import { keepPreviousData, skipToken, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";

import {
  getFeaturedReleases,
  type FeaturedReleasesQuery,
  type FeaturedReleasesResponse,
} from "./featured-releases-api";
import {
  toFeaturedReleasesViewModel,
  toIndieHighlights,
  type FeaturedReleasesViewModel,
} from "./featured-releases-view-model";
import type { FeaturedSearch } from "./featured-search";
import { msUntilNextMadridDay } from "./period-timeline";
import type { ReleasesApiError } from "./releases-api";

/**
 * The request names the granularity and, for a period other than the current one, the period,
 * plus the explicit platforms the page resolved (#295); the public read never sees a session.
 */
function toQuery(search: FeaturedSearch, platformIds: readonly string[]): FeaturedReleasesQuery {
  const platforms = platformIds.length === 0 ? {} : { platformIds: [...platformIds] };
  if (search.period === null) return { granularity: search.granularity, ...platforms };
  return search.granularity === "week"
    ? { week: search.period, ...platforms }
    : { month: search.period, ...platforms };
}

export function featuredReleasesQueryOptions(
  search: FeaturedSearch,
  platformIds: readonly string[] = [],
) {
  return {
    queryKey: ["featured-releases", search.granularity, search.period, [...platformIds]],
    queryFn: () => getFeaturedReleases(toQuery(search, platformIds)),
  };
}

/** Read again a few seconds past midnight, so the server's own clock has reached the new day. */
const NEW_DAY_GRACE_MS = 5_000;

/**
 * Owns the server state for UC-010. The previous period stays rendered while another loads, so
 * the period selector stays in place instead of collapsing into the initial loading state.
 *
 * The temporal G reads "today" from the response's evaluated date. While the page stays open
 * across midnight in `Europe/Madrid`, the featured releases are read again, so the scale (and the
 * landing route's period) follow the API's new day. The browser's clock only times that read; the
 * new response's evaluated date remains the authority.
 */
export function useFeaturedReleasesQuery(
  search: FeaturedSearch,
  platformIds: readonly string[] = [],
  enabled = true,
) {
  const queryClient = useQueryClient();

  useEffect(() => {
    let timer: ReturnType<typeof setTimeout>;
    const scheduleNextDay = () => {
      timer = setTimeout(() => {
        void queryClient.invalidateQueries({ queryKey: ["featured-releases"] });
        scheduleNextDay();
      }, msUntilNextMadridDay(new Date()) + NEW_DAY_GRACE_MS);
    };
    scheduleNextDay();
    return () => clearTimeout(timer);
  }, [queryClient]);

  return useQuery<FeaturedReleasesResponse, ReleasesApiError, FeaturedReleasesViewModel>({
    ...featuredReleasesQueryOptions(search, platformIds),
    enabled,
    refetchOnMount: false,
    select: toFeaturedReleasesViewModel,
    placeholderData: keepPreviousData,
  });
}

/** Request the resolved Madrid window, including across day and year changes. */
export function useIndieHighlightsQuery(view: FeaturedReleasesViewModel | null, platformIds: readonly string[]) {
  const search = view && { granularity: view.granularity, period: view.period };
  return useQuery<FeaturedReleasesResponse, ReleasesApiError, ReturnType<typeof toIndieHighlights>>({
    queryKey: ["featured-releases", "indie", search, [...platformIds]],
    queryFn: search === null ? skipToken : () => getFeaturedReleases({ ...toQuery(search, platformIds), indieOnly: true }),
    refetchOnMount: false,
    select: toIndieHighlights,
  });
}
