import { Navigate, useLocation } from "react-router-dom";

import { legacyHomeRedirect } from "../features/home/home-path";
import { HomeNextYearHighlights } from "../features/home/home-next-year-highlights";
import { HomePersonal } from "../features/home/home-personal";
import { HomePlatforms } from "../features/home/home-platforms";
import { HomeSpanishGames } from "../features/home/home-spanish-games";
import { HomeIntro, PreviewBoundary } from "../features/home/home-section";
import { HomeTopometroPreview } from "../features/home/home-topometro-preview";
import { HomeWeeklyRankings } from "../features/home/home-weekly-rankings";
import { HomeReleaseDiscovery } from "../features/home/home-release-discovery";
import { SiteStructuredData } from "../features/home/site-structured-data";
import { useDocumentTitle } from "../shared/browser/use-document-title";

export function HomePage() {
  const location = useLocation();
  const legacy = legacyHomeRedirect(new URLSearchParams(location.search));

  useDocumentTitle("Gameómetro – Lanzamientos y ranking de videojuegos");

  if (legacy !== null) {
    return <Navigate replace state={location.state} to={`${legacy}${location.hash}`} />;
  }

  return (
    <div className="home-page">
      <SiteStructuredData />
      <div className="home-stage">
        <div className="page-container">
          <HomeIntro />
          <PreviewBoundary name="Lanzamientos">
            <HomeReleaseDiscovery />
          </PreviewBoundary>
          <PreviewBoundary name="Más esperados">
            <HomeNextYearHighlights />
          </PreviewBoundary>
        </div>
      </div>
      <div className="page-container home-sections">
        <PreviewBoundary name="El TOPómetro">
          <HomeTopometroPreview />
        </PreviewBoundary>
        <PreviewBoundary name="Plataformas">
          <HomePlatforms />
        </PreviewBoundary>
        <PreviewBoundary name="Videojuegos españoles">
          <HomeSpanishGames />
        </PreviewBoundary>
        <PreviewBoundary name="Tu espacio">
          <HomePersonal />
        </PreviewBoundary>
        <PreviewBoundary name="Pulso de la semana">
          <HomeWeeklyRankings />
        </PreviewBoundary>
      </div>
    </div>
  );
}
