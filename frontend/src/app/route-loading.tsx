import { lazy, Suspense, type ComponentType } from "react";
import { useLocation } from "react-router-dom";

import { readGotyYear } from "../features/game-of-the-year/game-of-the-year-path";
import { HOME_PATH, legacyHomeRedirect } from "../features/home/home-path";
import { FEATURED_PATH, readFeaturedSearch } from "../features/releases/featured-search";
import { readReleasesSearch, RELEASES_PATH } from "../features/releases/releases-search";
import { SPANISH_GAMES_PATH, SPANISH_RELEASES_PATH } from "../features/spanish-games/spanish-games-path";
import { readGameSearchParams } from "../features/search/game-search-params";

// #656: each loading surface lives with its page's own chunk, fetched in parallel with the route's
// data read, so no page's code weighs on the shell every first visit downloads. A surface that does
// not arrive leaves the plain status: the page behind it may still load.
function loadingSurface<Props extends object>(load: () => Promise<ComponentType<Props>>) {
  return lazy(async () => ({ default: await load().catch((): ComponentType<Props> => PlainLoading) }));
}
const HomeLoading = loadingSurface(async () => (await import("../features/home/home-loading")).HomeLoading);
const FeaturedReleasesShell = loadingSurface(
  async () => (await import("../features/releases/featured-releases-shell")).FeaturedReleasesShell,
);
const ReleasesShell = loadingSurface(async () => (await import("../features/releases/releases-shell")).ReleasesShell);
const SpanishGamesSection = loadingSurface(
  async () => (await import("../features/spanish-games/spanish-games-section")).SpanishGamesSection,
);
const GameSearchShell = loadingSurface(async () => (await import("../features/search/game-search-shell")).GameSearchShell);
const GameOfTheYearLoading = loadingSurface(
  async () => (await import("../features/game-of-the-year/game-of-the-year-shell")).GameOfTheYearLoading,
);
const GameDetailsLoadingSurface = loadingSurface(async () => {
  const [{ GameDetailsLoading }, { BackToOrigin }] = await Promise.all([
    import("../features/game-details/game-details-loading"),
    import("../pages/game-details-page"),
  ]);
  return () => (
    <section className="game-details-section"><div className="page-container">
      <h1 className="sr-only">Detalle del juego</h1>
      <GameDetailsLoading message="Cargando el juego…" />
      <div className="game-details-back"><BackToOrigin /></div>
    </div></section>
  );
});

/** Preserve each public page's loading surface without mounting its query or command effects. */
export function RouteLoading() {
  return (
    <Suspense fallback={null}>
      <LoadingSurface />
    </Suspense>
  );
}

function LoadingSurface() {
  const location = useLocation();
  const params = new URLSearchParams(location.search);
  const state = { status: "loading" } as const;
  const onRetry = () => undefined; // Loading surfaces do not expose a retry action.

  // The home keeps its own surface; a former featured link still waits as Destacados.
  if (location.pathname === HOME_PATH && legacyHomeRedirect(params) === null) {
    return <HomeLoading />;
  }
  if (location.pathname === HOME_PATH || location.pathname === FEATURED_PATH) {
    return <FeaturedReleasesShell search={readFeaturedSearch(params)} state={state} onRetry={onRetry} />;
  }
  if (location.pathname === RELEASES_PATH) {
    return <ReleasesShell search={readReleasesSearch(params)} state={state} onRetry={onRetry} />;
  }
  if (location.pathname === SPANISH_GAMES_PATH) {
    return (
      <SpanishGamesSection view="featured">
        <FeaturedReleasesShell search={readFeaturedSearch(params, true)} state={state} onRetry={onRetry} />
      </SpanishGamesSection>
    );
  }
  if (location.pathname === SPANISH_RELEASES_PATH) {
    return (
      <SpanishGamesSection view="releases">
        <ReleasesShell search={readReleasesSearch(params, true)} state={state} onRetry={onRetry} />
      </SpanishGamesSection>
    );
  }
  if (location.pathname === "/search") {
    return <GameSearchShell params={readGameSearchParams(params)} state={state} onRetry={onRetry} />;
  }
  if (readGotyYear(location.pathname) !== null) {
    return <GameOfTheYearLoading />;
  }
  if (location.pathname.startsWith("/games/")) {
    return <GameDetailsLoadingSurface />;
  }
  return <PlainLoading />;
}

function PlainLoading() {
  return <p className="page-container" role="status">Cargando página…</p>;
}
