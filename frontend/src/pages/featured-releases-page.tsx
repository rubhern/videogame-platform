import { WishlistActions } from "../features/wishlist/wishlist-controls";
import { resolvePlatformContext } from "../features/platforms/platform-context";
import { useEffect } from "react";
import { Navigate, useSearchParams } from "react-router-dom";

import {
  FeaturedReleasesShell,
  type FeaturedShellState,
} from "../features/releases/featured-releases-shell";
import {
  featuredSearchPath,
  isCanonicalFeaturedSearch,
  readFeaturedSearch,
  withoutPlatform,
} from "../features/releases/featured-search";
import { featuredTitle } from "../features/releases/featured-releases-view-model";
import { SpanishFeaturedFilters } from "../features/spanish-games/spanish-featured-filters";
import { FeaturedIndieHighlights } from "../features/releases/featured-indie-highlights";
import { useFeaturedReleasesQuery, useIndieHighlightsQuery } from "../features/releases/use-featured-releases-query";
import { resolvePlatformFilter } from "../features/platform-preferences/interests";
import { useInterests, usePlatformList } from "../features/platform-preferences/use-platform-preferences";
import { useInterestsSwitch } from "../features/platform-preferences/interests-switch";

/** Destacados of the whole catalogue or, with `spanish`, of **Videojuegos españoles** (#614). */
export function FeaturedReleasesPage({ spanish = false }: { spanish?: boolean }) {
  const [searchParams] = useSearchParams();
  const search = readFeaturedSearch(searchParams, spanish);
  const interests = useInterests();
  const { enabled } = useInterestsSwitch();
  const directory = usePlatformList(search.platform !== undefined);
  const platform = search.platform === undefined ? null : resolvePlatformContext(search.platform, directory.data ?? []);
  const platformFilter = resolvePlatformFilter(platform?.platformIds ?? [], enabled, interests);
  const query = useFeaturedReleasesQuery(
    search,
    platformFilter.platformIds,
    interests.status !== "pending" && (search.platform === undefined || platform !== null || !directory.isPending),
  );

  const view = query.isSuccess && !query.isPlaceholderData ? query.data : null;
  const indie = useIndieHighlightsQuery(spanish ? null : view, platformFilter.platformIds);
  const title = featuredTitle(search.granularity, view, spanish);
  useEffect(() => {
    const previousTitle = document.title;
    document.title = `${title} · Gameómetro`;
    return () => { document.title = previousTitle; };
  }, [title]);

  // A URL the contract does not accept, malformed or contradictory, takes the canonical form of
  // what it reads as, so the address always names the period shown.
  if (search.platform !== undefined && platform === null && directory.isSuccess) {
    return <Navigate replace to={featuredSearchPath(withoutPlatform(search))} />;
  }
  if (!isCanonicalFeaturedSearch(searchParams, spanish)) {
    return <Navigate replace to={featuredSearchPath(search)} />;
  }
  // A period outside the navigation bounds, which only the API's trusted date knows, returns to
  // the current period of the same granularity rather than presenting a new error state.
  if (search.period !== null && query.isError && query.error.code === "FILTER_INVALID") {
    return (
      <Navigate replace to={featuredSearchPath({ ...search, period: null })} />
    );
  }

  let state: FeaturedShellState;
  if (query.isPending) {
    state = { status: "loading" };
  } else if (query.isError) {
    state =
      query.error.code === "CATALOGUE_NOT_READY"
        ? { status: "catalogue-not-ready" }
        : {
            status: "error",
            message: "A Gameómetro le está costando un poco. Prueba más tarde",
            correlationId: query.error.correlationId,
            unsupportedFilter: query.error.code === "FILTER_INVALID" || query.error.code === "PLATFORM_NOT_SUPPORTED",
          };
  } else {
    state = {
      status: "ready",
      model: query.data,
      isRefreshing: query.isFetching,
      isPlaceholderData: query.isPlaceholderData,
    };
  }

  const generalGameIds = view?.lead ? [view.lead.gameId, ...view.others.map((item) => item.gameId)] : [];
  const indieModel = indie.data;
  const indieGameIds = view && indieModel?.lead
    ? [indieModel.lead, ...indieModel.others].map(item => item.gameId).filter(id => !generalGameIds.includes(id))
    : [];
  return (
    <WishlistActions batches={[generalGameIds, indieGameIds]}>
      <FeaturedReleasesShell
        filters={spanish ? (
          <SpanishFeaturedFilters interestsMode={platformFilter.mode} platform={platform} search={search} />
        ) : undefined}
        interestsMode={platformFilter.mode}
        onRetry={() => {
          void query.refetch();
        }}
        platform={platform ?? undefined}
        search={search}
        state={state}
      >
        {view === null || spanish ? null : (
          <FeaturedIndieHighlights
            generalLeadId={view.lead?.gameId}
            granularity={view.granularity}
            periodLabel={view.periodLabel}
            periodPhrase={view.periodPhrase}
            query={indie}
            restricted={platformFilter.platformIds.length > 0}
          />
        )}
      </FeaturedReleasesShell>
    </WishlistActions>
  );
}
