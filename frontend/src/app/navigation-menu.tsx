import { useId, type CSSProperties } from "react";
import { Link } from "react-router-dom";

import { NEXT_YEAR_HIGHLIGHTS_PATH } from "../features/releases/featured-search";
import { HeaderSheet } from "./header-sheet";
import { NextYearNavigationLabel } from "./next-year-navigation-label";
import { RankingNavigationLabel } from "./ranking-navigation-label";
import { PlatformShortcuts } from "./platform-shortcuts";
import { GOTY_PATH, usePrimaryDestinations } from "./primary-destinations";

/** Orders the sheet's staggered entrance; the CSS reads it only when motion is allowed. */
const step = (index: number) => ({ "--menu-step": index }) as CSSProperties;

/**
 * Shared desktop dropdown and phone sheet (#358): one **Menú** button, opening
 * the primary sections only. Each section is a small heading over uniform rows: **Lanzamientos**
 * with its release destinations, **Lo mejor** with the rankings and GOTY, **Plataformas** with its four
 * catalogue shortcuts and the index, and **Videojuegos españoles** (#614) with its five views.
 */
export function NavigationMenu({ above = false }: { above?: boolean }) {
  const { releases, rankings, spanishGames, current, releasesActive, bestActive, spanishGamesActive, platformsActive } = usePrimaryDestinations();
  const releasesId = useId();
  const bestId = useId();
  const platformsId = useId();
  const spanishGamesId = useId();

  return (
    <HeaderSheet className="navigation-menu" above={above} label="Menú"
      trigger={<><span className="navigation-menu-glyph" aria-hidden="true"><span /><span /><span /></span>Menú</>}>
      <nav aria-label="Principal">
        <div className="header-sheet-group" style={step(0)}>
          <h2 className="header-sheet-label" id={releasesId} aria-current={releasesActive || undefined}>Lanzamientos</h2>
          <ul className="header-sheet-rows navigation-menu-section-rows" aria-labelledby={releasesId}>
            {releases.map(destination => (
              <li key={destination.path}>
                <Link className="header-sheet-row" to={destination.to} aria-current={current(destination.path)}>
                  {destination.path === NEXT_YEAR_HIGHLIGHTS_PATH
                    ? <NextYearNavigationLabel label={destination.label} />
                    : destination.label}
                </Link>
              </li>
            ))}
          </ul>
        </div>
        <div className="header-sheet-group" style={step(1)}>
          <h2 className="header-sheet-label" id={bestId} aria-current={bestActive || undefined}>Lo mejor</h2>
          <ul className="header-sheet-rows navigation-menu-section-rows" aria-labelledby={bestId}>
            {rankings.map(({ path, year, indieOnly }) => (
              <li key={path}>
                <Link className="header-sheet-row" to={path} aria-current={current(path)}>
                  <RankingNavigationLabel year={year} indieOnly={indieOnly} />
                </Link>
              </li>
            ))}
            <li>
              <Link className="header-sheet-row" to={GOTY_PATH} aria-current={current(GOTY_PATH)}>GOTY</Link>
            </li>
          </ul>
        </div>
        <div className="header-sheet-group" style={step(2)}>
          <h2 className="header-sheet-label" id={platformsId} aria-current={platformsActive || undefined}>Plataformas</h2>
          <PlatformShortcuts />
        </div>
        <div className="header-sheet-group" style={step(3)}>
          <h2 className="header-sheet-label" id={spanishGamesId} aria-current={spanishGamesActive || undefined}>Videojuegos españoles</h2>
          <ul className="header-sheet-rows navigation-menu-section-rows" aria-labelledby={spanishGamesId}>
            {spanishGames.map(({ path, label }) => (
              <li key={path}>
                <Link className="header-sheet-row" to={path} aria-current={current(path)}>
                  {label}{" "}<span className="sr-only">de videojuegos españoles</span>
                </Link>
              </li>
            ))}
          </ul>
        </div>
      </nav>
    </HeaderSheet>
  );
}
