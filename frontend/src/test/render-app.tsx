import { render } from "@testing-library/react";
import { createMemoryRouter, RouterProvider, type Location, type RouteObject } from "react-router-dom";

import { AppProviders } from "../app/app-providers";
import { createAppQueryClient } from "../app/query-client";
import { appRoutes } from "../app/router";
import { createInterestsSwitch } from "../features/platform-preferences/interests-switch";

/**
 * Production routes load each page as its own chunk (#656). Tests resolve every chunk once, up
 * front, so a rendered app is synchronous as before; a route whose module lacks its page fails here.
 */
async function resolveLazyRoutes(routes: RouteObject[]): Promise<RouteObject[]> {
  return Promise.all(
    routes.map(async ({ lazy, children, ...route }) => {
      if (lazy !== undefined && typeof lazy !== "function") throw new Error("Unexpected lazy route map.");
      const loaded = lazy === undefined ? {} : await lazy();
      if (lazy !== undefined && loaded.Component == null && loaded.element == null) {
        throw new Error(`Route ${route.path ?? "(index)"} loads no page.`);
      }
      const resolved = { ...route, ...loaded } as RouteObject;
      return children === undefined ? resolved : ({ ...resolved, children: await resolveLazyRoutes(children) } as RouteObject);
    }),
  );
}

const testRoutes = await resolveLazyRoutes(appRoutes);

/** Starts the app at a path, or at a history entry carrying React Router state. */
export function renderApp(initialPath: string | Partial<Location> = "/") {
  const router = createMemoryRouter(testRoutes, { initialEntries: [initialPath] });
  const queryClient = createAppQueryClient();
  const interests = createInterestsSwitch();

  return {
    router,
    interests,
    ...render(
      <AppProviders interests={interests} queryClient={queryClient}>
        <RouterProvider router={router} />
      </AppProviders>,
    ),
  };
}
