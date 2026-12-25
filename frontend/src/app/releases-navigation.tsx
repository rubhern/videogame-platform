import { Link } from "react-router-dom";

import { NEXT_YEAR_HIGHLIGHTS_PATH } from "../features/releases/featured-search";
import { NavigationDisclosure } from "./navigation-disclosure";
import { NextYearNavigationLabel } from "./next-year-navigation-label";
import { RankingNavigationLabel } from "./ranking-navigation-label";
import { PlatformShortcuts } from "./platform-shortcuts";
import { GOTY_PATH, PLATFORMS_PATH, usePrimaryDestinations } from "./primary-destinations";

/**
 * The visible primary navigation from tablet width: four disclosures in the same interaction and
 * surface language. **Lanzamientos** holds Destacados, Más esperados, Explorar and Calendario; **Lo mejor**
 * holds TOPómetro (#386), the general and Indie annual rankings and GOTY; **Plataformas** holds the four catalogue shortcuts and the index;
 * **Videojuegos españoles** (#614) holds that section's five views.
 * Narrower screens carry the same sections in the compact `NavigationMenu` (#358).
 */
export function ReleasesNavigation() {
  const { releases, releasesActive, bestActive, rankings, spanishGames, spanishGamesActive, current } = usePrimaryDestinations();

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
        {rankings.map(({ path, year, indieOnly }) => (
          <Link className={year ? "account-option navigation-option-with-readout" : "account-option"} key={path} to={path}
            aria-current={current(path)}>
            <RankingNavigationLabel year={year} indieOnly={indieOnly} />
          </Link>
        ))}
        <Link className="account-option" to={GOTY_PATH} aria-current={current(GOTY_PATH)}>GOTY</Link>
      </NavigationDisclosure>
      <NavigationDisclosure label="Plataformas" current={current(PLATFORMS_PATH)} panelClassName="platforms-panel">
        <PlatformShortcuts />
      </NavigationDisclosure>
      <NavigationDisclosure label="Videojuegos españoles" current={spanishGamesActive ? "true" : undefined}>
        {spanishGames.map(({ path, label }) => (
          <Link className="account-option" key={path} to={path} aria-current={current(path)}>
            {label}{" "}<span className="sr-only">de videojuegos españoles</span>
          </Link>
        ))}
      </NavigationDisclosure>
    </nav>
  );
}
