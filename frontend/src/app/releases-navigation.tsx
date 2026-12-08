import { Link } from "react-router-dom";

import { NEXT_YEAR_HIGHLIGHTS_PATH } from "../features/releases/featured-search";
import { NavigationDisclosure } from "./navigation-disclosure";
import { NextYearNavigationLabel } from "./next-year-navigation-label";
import { TopometroNavigationLabel } from "./topometro-navigation-label";
import { PlatformShortcuts } from "./platform-shortcuts";
import { PLATFORMS_PATH, usePrimaryDestinations } from "./primary-destinations";

/**
 * The visible primary navigation from tablet width: three disclosures in the same interaction and
 * surface language. **Lanzamientos** holds Destacados, Más esperados, Explorar and Calendario; **Lo mejor**
 * holds TOPómetro (#386), named by its own lockup, and is where the next rankings will go (owner
 * decision, 2026-11-26); **Plataformas** holds the four catalogue shortcuts and the index.
 * Narrower screens carry the same sections in the compact `NavigationMenu` (#358).
 */
export function ReleasesNavigation() {
  const { releases, releasesActive, bestActive, rankings, current } = usePrimaryDestinations();

  return (
    <nav aria-label="Principal" className="primary-nav">
      <NavigationDisclosure label="Lanzamientos" current={releasesActive ? "true" : undefined} mountOnOpen>
        {releases.map(destination => (
          <Link className={destination.path === NEXT_YEAR_HIGHLIGHTS_PATH ? "account-option navigation-option-with-readout" : "account-option"} key={destination.path} to={destination.to}
            aria-current={current(destination.path)}>
            {destination.path === NEXT_YEAR_HIGHLIGHTS_PATH
              ? <NextYearNavigationLabel label={destination.label} />
              : destination.label}
          </Link>
        ))}
      </NavigationDisclosure>
      <NavigationDisclosure label="Lo mejor" current={bestActive ? "true" : undefined}>
        {rankings.map(({ path, scope }) => (
          <Link className="account-option navigation-option-with-readout" key={path} to={path}
            aria-current={current(path)}>
            <TopometroNavigationLabel scope={scope} />
          </Link>
        ))}
      </NavigationDisclosure>
      <NavigationDisclosure label="Plataformas" current={current(PLATFORMS_PATH)} panelClassName="platforms-panel">
        <PlatformShortcuts />
      </NavigationDisclosure>
    </nav>
  );
}
