import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { RouterProvider } from "react-router-dom";

import { AppProviders } from "./app/app-providers";
import { createAppQueryClient } from "./app/query-client";
import { createAppRouter } from "./app/router";
import { analyticsConfigurationQueryOptions } from "./features/analytics/analytics-api";
import { createInterestsSwitch } from "./features/platform-preferences/interests-switch";
import "./styles/index.css";

// Once per document startup, outside React's development StrictMode lifecycle.
const displayRevision = /^[0-9a-f]{40}$/.test(__SOURCE_REVISION__)
  ? __SOURCE_REVISION__.slice(0, 12)
  : __SOURCE_REVISION__;
console.info(`Gameómetro ${__APPLICATION_VERSION__} — revision ${displayRevision}`);

// The server writes the landing route's title for clients that run no JavaScript (ADR-0049).
// Screens restore the title they found when they unmount, so the app starts from the site's own
// name: a landing page's title must never outlive it during in-app navigation.
document.title = "Gameómetro";

const rootElement = document.getElementById("root");

if (rootElement === null) {
  throw new Error("The frontend root element is missing.");
}

const queryClient = createAppQueryClient();
const interests = createInterestsSwitch();
const router = createAppRouter(queryClient, interests);

// The consent notice sits in the page flow above the header and depends on this configuration.
// Painting once it is known keeps the notice from pushing the whole page down when it appears
// (layout shift, #656). A slow or failed read leaves analytics off and never holds the page long.
const FIRST_PAINT_WAIT_MS = 800;
const analyticsConfiguration = queryClient.prefetchQuery(analyticsConfigurationQueryOptions());
void Promise.race([
  analyticsConfiguration,
  new Promise((resolve) => setTimeout(resolve, FIRST_PAINT_WAIT_MS)),
]).then(() => {
  createRoot(rootElement).render(
    <StrictMode>
      <AppProviders interests={interests} queryClient={queryClient}>
        <RouterProvider router={router} />
      </AppProviders>
    </StrictMode>,
  );
});
