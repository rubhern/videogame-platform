import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";

import { useGameLinkState } from "../../shared/navigation/use-game-link-state";
import { FeaturedArtFrame } from "../releases/featured-art";
import { nextYearHighlightsQueryOptions } from "../releases/featured-releases-api";
import { featuredCardArt } from "../releases/featured-releases-view-model";
import { NEXT_YEAR_HIGHLIGHTS_PATH } from "../releases/featured-search";
import { HomeSectionHead } from "./home-section";

export function HomeNextYearHighlights() {
  const { data } = useQuery({ ...nextYearHighlightsQueryOptions, staleTime: 60_000 });
  const linkState = useGameLinkState();
  const games = data?.items.filter(item => item.releases.some(release => release.releaseDate.precision === "day"));
  if (!data || !games?.length) return null;

  const year = data.window.from.slice(0, 4);
  return (
    <section className="home-next-year" aria-labelledby="home-next-year-title">
      <HomeSectionHead
        id="home-next-year-title"
        title={`Más esperados de ${year}`}
        action={{ label: "Ver la lista completa", to: NEXT_YEAR_HIGHLIGHTS_PATH }}
      />
      <ul className="home-next-year-list" role="list">
        {games.slice(0, 3).map((item) => (
          <li key={item.gameId}>
            <Link
              className="home-next-year-game"
              state={linkState}
              to={`/games/${item.gameId}/${item.slug}`}
            >
              <div aria-hidden="true" className="home-next-year-art">
                <FeaturedArtFrame art={featuredCardArt(item)} scale="card" />
              </div>
              <span>{item.canonicalTitle}</span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
