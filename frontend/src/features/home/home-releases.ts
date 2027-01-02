import { shiftDay } from "../releases/day-bar";
import { getReleases, type ReleasePage } from "../releases/releases-api";
import { defaultReleasesSearch, toReleasesQuery } from "../releases/releases-search";
import { toReleaseListItem, type ReleaseListItem } from "../releases/releases-view-model";

const WINDOW_DAYS = 30;
const UPCOMING_COUNT = 7;
const RECENT_COUNT = 6;

/** Mirror the anonymous first paint in FirstPaintImages.home. PostgreSQL ranks and groups games. */
export function homeReleasesQueryOptions(day: string, platformIds: readonly string[], period: "upcoming" | "recent" = "upcoming") {
  const upcoming = period === "upcoming";
  return {
    queryKey: ["home-releases", period, day, platformIds],
    queryFn: async ({ signal }: { signal: AbortSignal }) => {
      const read = (today: string) => getReleases({ exactDatesOnly: true, ...toReleasesQuery({
        ...defaultReleasesSearch,
        sort: "hype",
        from: shiftDay(today, upcoming ? 1 : 1 - WINDOW_DAYS),
        to: upcoming ? shiftDay(today, WINDOW_DAYS) : today,
        platformIds: [...platformIds],
        // A game can arrive on one platform and still be upcoming on another.
        pageSize: upcoming ? UPCOMING_COUNT : RECENT_COUNT + UPCOMING_COUNT,
        includeFeaturedMedia: upcoming,
      }) }, undefined, false, signal);
      // The local Madrid day is a hint. Correct clock skew or a midnight crossing once.
      const page = await read(day);
      return page.evaluatedOn === day ? page : read(page.evaluatedOn);
    },
  };
}

/** Order only the visible cards. Stable ties keep the catalogue's interest order. */
export function byReleaseDay(a: ReleaseListItem, b: ReleaseListItem) {
  const first = a.releaseGroups[0]?.day ?? "";
  const second = b.releaseGroups[0]?.day ?? "";
  return first < second ? -1 : first > second ? 1 : 0;
}

export function recentArrivals(page: ReleasePage, upcoming: ReleaseListItem[]) {
  const excluded = new Set(upcoming.map(game => game.gameId));
  return page.items
    .filter(game => !excluded.has(game.gameId) && game.releases.some(release => release.status === "released"))
    .slice(0, RECENT_COUNT)
    .map(toReleaseListItem)
    .sort((a, b) => byReleaseDay(b, a));
}
