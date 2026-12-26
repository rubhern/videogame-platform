import type { QueryClient } from "@tanstack/react-query";
import type { ComponentType } from "react";
import { createBrowserRouter, type RouteObject } from "react-router-dom";

import { GLOBAL_CATALOGUE_PATH, PLATFORM_CATALOGUE_ROUTE } from "../features/platform-catalogue/platform-catalogue-search";
import { ANNUAL_RANKING_PATH, PLATFORM_TOPOMETRO_ROUTE } from "../features/rankings/ranking-search";
import { GOTY_ROUTE } from "../features/game-of-the-year/game-of-the-year-path";
import { GLOBAL_UPCOMING_PATH, PLATFORM_UPCOMING_ROUTE } from "../features/upcoming-highlights/upcoming-highlights-path";
import { NEXT_YEAR_HIGHLIGHTS_PATH } from "../features/releases/featured-search";
import { loadModule } from "../shared/browser/load-module";
import { legalRoutes } from "../shared/legal/legal-routes";
import type { InterestsSwitch } from "../features/platform-preferences/interests-switch";
import { routeReadiness } from "./route-readiness";
import { RouteError } from "./route-error";
import { RouteLoading } from "./route-loading";
import { AppShell } from "./app-shell";
import { MemoryScrollRestoration } from "./memory-scroll-restoration";
import { navigationLoadingDemoRoutes } from "./navigation-loading-demo";
import {
  SPANISH_CATALOGUE_PATH, SPANISH_GAMES_PATH, SPANISH_RELEASES_PATH, SPANISH_TOPOMETRO_PATH, SPANISH_UPCOMING_PATH,
  type SpanishGamesView,
} from "../features/spanish-games/spanish-games-path";

/** A view of **Videojuegos españoles** (#614): an existing page read through the section's scope. */
function spanishGames(
  view: SpanishGamesView,
  load: () => Promise<ComponentType<{ spanish?: boolean }>>,
): NonNullable<RouteObject["lazy"]> {
  return async () => {
    const [{ SpanishGamesSection }, Page] = await Promise.all([
      import("../features/spanish-games/spanish-games-section"), load(),
    ]);
    return { Component: () => <SpanishGamesSection view={view}><Page spanish /></SpanishGamesSection> };
  };
}

// #656: each destination is its own chunk. A first visit downloads only the shell and the page it
// opens, and React Router fetches that chunk in parallel with the route's data read.
export const appRoutes: RouteObject[] = [
  {
    path: "/",
    element: <AppShell />,
    // Only a failure of the shell itself reaches this one; each page has its own inside the shell.
    errorElement: <main><RouteError /></main>,
    children: [
      { index: true, lazy: async () => ({ Component: (await import("../pages/home-page")).HomePage }) },
      { path: "lanzamientos/destacados", lazy: async () => ({ Component: (await import("../pages/featured-releases-page")).FeaturedReleasesPage }) },
      { path: NEXT_YEAR_HIGHLIGHTS_PATH, lazy: async () => ({ Component: (await import("../pages/next-year-highlights-page")).NextYearHighlightsPage }) },
      { path: "lanzamientos", lazy: async () => ({ Component: (await import("../pages/releases-page")).ReleasesPage }) },
      { path: "lanzamientos/calendario", lazy: async () => ({ Component: (await import("../pages/release-calendar-page")).ReleaseCalendarPage }) },
      { path: "topometro", lazy: async () => ({ Component: (await import("../pages/topometro-page")).TopometroPage }) },
      { path: ANNUAL_RANKING_PATH.slice(1), lazy: async () => ({ Component: (await import("../pages/topometro-page")).TopometroPage }) },
      { path: GOTY_ROUTE, lazy: async () => ({ Component: (await import("../pages/game-of-the-year-page")).GameOfTheYearPage }) },
      { path: "plataformas", lazy: async () => ({ Component: (await import("../pages/platforms-page")).PlatformsPage }) },
      { path: GLOBAL_CATALOGUE_PATH, lazy: async () => ({ Component: (await import("../pages/platform-catalogue-page")).PlatformCataloguePage }) },
      { path: PLATFORM_CATALOGUE_ROUTE, lazy: async () => ({ Component: (await import("../pages/platform-catalogue-page")).PlatformCataloguePage }) },
      { path: PLATFORM_TOPOMETRO_ROUTE, lazy: async () => ({ Component: (await import("../pages/topometro-page")).TopometroPage }) },
      { path: GLOBAL_UPCOMING_PATH, lazy: async () => ({ Component: (await import("../pages/platform-upcoming-page")).PlatformUpcomingPage }) },
      { path: PLATFORM_UPCOMING_ROUTE, lazy: async () => ({ Component: (await import("../pages/platform-upcoming-page")).PlatformUpcomingPage }) },
      { path: SPANISH_GAMES_PATH, lazy: spanishGames("featured", async () => (await import("../pages/featured-releases-page")).FeaturedReleasesPage) },
      { path: SPANISH_UPCOMING_PATH, lazy: spanishGames("upcoming", async () => (await import("../pages/platform-upcoming-page")).PlatformUpcomingPage) },
      { path: SPANISH_RELEASES_PATH, lazy: spanishGames("releases", async () => (await import("../pages/releases-page")).ReleasesPage) },
      { path: SPANISH_CATALOGUE_PATH, lazy: spanishGames("catalogue", async () => (await import("../pages/platform-catalogue-page")).PlatformCataloguePage) },
      { path: SPANISH_TOPOMETRO_PATH, lazy: spanishGames("topometro", async () => (await import("../pages/topometro-page")).TopometroPage) },
      { path: "search", lazy: async () => ({ Component: (await import("../pages/search-page")).SearchPage }) },
      { path: "mis-deseados", lazy: async () => ({ Component: (await import("../pages/my-wishlist-page")).MyWishlistPage }) },
      { path: "mis-juegos", lazy: async () => ({ Component: (await import("../pages/my-library-page")).MyLibraryPage }) },
      { path: "mis-puntuaciones", lazy: async () => ({ Component: (await import("../pages/my-ratings-page")).MyRatingsPage }) },
      { path: "mis-puntuaciones/estadisticas", lazy: async () => ({ Component: (await import("../pages/rating-insights-page")).RatingInsightsPage }) },
      { path: "mi-perfil", lazy: async () => ({ Component: (await import("../pages/my-profile-page")).MyProfilePage }) },
      { path: "baja-avisos", lazy: async () => ({ Component: (await import("../pages/wishlist-email-unsubscribe-page")).WishlistEmailUnsubscribePage }) },
      { path: "u/:alias", lazy: async () => ({ Component: (await import("../pages/public-profile-page")).PublicProfilePage }) },
      { path: "mi-perfil/borrado", lazy: async () => ({ Component: (await import("../pages/my-profile-page")).AccountDeletionPage }) },
      { path: "mis-plataformas", lazy: async () => ({ Component: (await import("../pages/my-platforms-page")).MyPlatformsPage }) },
      { path: "bienvenida", lazy: async () => ({ Component: (await import("../pages/welcome-page")).WelcomePage }) },
      { path: "administracion/catalogo", lazy: async () => ({ Component: (await import("../pages/catalogue-administration-page")).CatalogueAdministrationPage }) },
      { path: "games/:gameId/:slug?", lazy: async () => ({ Component: (await import("../pages/game-details-page")).GameDetailsPage }) },
      { path: "sobre-gameometro", lazy: async () => ({ Component: (await import("../pages/about-page")).AboutPage }) },
      { path: "contacto", lazy: async () => ({ Component: (await import("../pages/contact-page")).ContactPage }) },
      ...legalRoutes(),
      ...(import.meta.env.DEV ? navigationLoadingDemoRoutes : []),
      { path: "*", lazy: async () => ({ Component: (await import("../pages/not-found-page")).NotFoundPage }) },
    ],
  },
];

function withScrollRestoration(child: RouteObject): Pick<RouteObject, "element" | "lazy"> {
  const { lazy } = child;
  if (typeof lazy !== "function") {
    return { element: <>{child.element}<MemoryScrollRestoration /></> };
  }
  return {
    lazy: async () => {
      const { Component, ...rest } = await loadModule(lazy);
      return Component ? { ...rest, element: <><Component /><MemoryScrollRestoration /></> } : rest;
    },
  };
}

export function createAppRouter(queryClient: QueryClient, interests: InterestsSwitch) {
  const loader = routeReadiness(queryClient, interests);
  return createBrowserRouter(
    appRoutes.map(route => {
      if (route.index || !route.children) return route;
      return {
        ...route,
        children: route.children.map(child => ({
          ...child,
          // Initial restoration needs the ready page's height, not its fallback.
          ...withScrollRestoration(child),
          loader: child.loader ?? loader,
          errorElement: <RouteError />,
          ...(child.index ? {
            shouldRevalidate: ({ currentUrl, nextUrl, defaultShouldRevalidate }) =>
              currentUrl.pathname === nextUrl.pathname && currentUrl.search !== nextUrl.search
                ? false
                : defaultShouldRevalidate,
          } satisfies Pick<RouteObject, "shouldRevalidate"> : {}),
          ...(child.path?.startsWith("games/") ? {
            // The public game read has no query parameters. Consuming an auth
            // marker must not refetch over a rating command's returned aggregate.
            shouldRevalidate: ({ currentUrl, nextUrl, defaultShouldRevalidate }) =>
              currentUrl.pathname === nextUrl.pathname
                ? false
                : defaultShouldRevalidate,
          } satisfies Pick<RouteObject, "shouldRevalidate"> : {}),
          // A destination must mount once, after its read. Mounting it as its own
          // fallback can resume rating commands before hydration then discard them.
          hydrateFallbackElement: <RouteLoading />,
        })),
      };
    }),
  );
}
