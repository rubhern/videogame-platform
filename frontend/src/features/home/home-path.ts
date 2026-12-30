import {
  FEATURED_PATH,
  featuredSearchPath,
  readFeaturedSearch,
} from "../releases/featured-search";
import { readDiscoveryPlatformKey } from "../platforms/platform-context";
import { legacyReleasesPath } from "../releases/releases-search";

/** The home (#382): Gameómetro's landing page and the brand link's destination. */
export const HOME_PATH = "/";

/** How `inicio` names the current period of each granularity; the default one needs no value. */
const CURRENT_PERIODS = { week: "semana", month: "mes" };

function periodParams(period: string | null): Record<string, string> {
  if (period === null) return {};
  if (period === CURRENT_PERIODS.week) return { granularity: "week" };
  if (period === CURRENT_PERIODS.month) return { granularity: "month" };
  return { [period.includes("-W") ? "week" : "month"]: period };
}

export function readHomeSearch(params: URLSearchParams) {
  const game = params.get("juego");
  const selected = game && game.length <= 100 ? game : null;
  return { selected, platformKey: readDiscoveryPlatformKey(params) };
}

export function homeSearchPath(selected: string | null, platform: string | undefined): string {
  const params = new URLSearchParams();
  if (selected !== null) params.set("juego", selected);
  if (platform !== undefined) params.set("plataforma", platform);
  const query = params.toString();
  return query === "" ? HOME_PATH : HOME_PATH + "?" + query;
}

/** Featured-period parameters the landing carried while it was Destacados (#151, #329). */
const FEATURED_PARAMETERS = ["week", "month", "granularity"] as const;

/**
 * Where a former landing link now lives. `view=recent|upcoming` reached the release lists and opens
 * the explorer (#285); an explicit featured period stays on Destacados (#385), which takes the
 * canonical form of what it reads. No former featured link ever becomes a ranking. Anything else is
 * the home itself, so null.
 */
export function legacyHomeRedirect(params: URLSearchParams): string | null {
  const releases = legacyReleasesPath(params);
  if (releases !== null) return releases;
  if (params.has("inicio") || params.has("fecha")) {
    const period = new URLSearchParams(periodParams(params.get("inicio")));
    const platform = readDiscoveryPlatformKey(params);
    if (platform) period.set("plataforma", platform);
    return featuredSearchPath(readFeaturedSearch(period));
  }
  return FEATURED_PARAMETERS.some((name) => params.has(name)) ? `${FEATURED_PATH}?${params.toString()}` : null;
}
