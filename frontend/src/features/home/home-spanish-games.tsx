import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";

import { useGameLinkState } from "../../shared/navigation/use-game-link-state";
import { FeaturedArtFrame } from "../releases/featured-art";
import { featuredCardArt } from "../releases/featured-releases-view-model";
import { readFeaturedSearch } from "../releases/featured-search";
import { featuredReleasesQueryOptions } from "../releases/use-featured-releases-query";
import { SPANISH_GAMES_PATH } from "../spanish-games/spanish-games-path";
import { HomeSectionHead } from "./home-section";

/** The section's own opening view, so following the link finds its read already done. */
const opening = readFeaturedSearch(new URLSearchParams(), true);

/** The year's three leading games of **Videojuegos españoles** (#614) and the way into the section. */
export function HomeSpanishGames() {
  const { data } = useQuery({ ...featuredReleasesQueryOptions(opening), staleTime: 60_000 });
  const linkState = useGameLinkState();
  if (data === undefined || data.items.length === 0) return null;

  return (
    <section aria-labelledby="home-spanish-games-title" className="home-next-year home-spanish-games">
      <HomeSectionHead
        action={{ label: "Ver videojuegos españoles", to: SPANISH_GAMES_PATH }}
        id="home-spanish-games-title"
        title={`Videojuegos españoles de ${data.window.from.slice(0, 4)}`}
      />
      <ul className="home-next-year-list" role="list">
        {data.items.slice(0, 3).map((item) => (
          <li key={item.gameId}>
            <Link className="home-next-year-game" state={linkState} to={`/games/${item.gameId}/${item.slug}`}>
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
