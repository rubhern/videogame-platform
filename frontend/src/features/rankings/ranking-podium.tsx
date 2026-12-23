import type { ReactNode } from "react";
import { Link } from "react-router-dom";

import { useMediaQuery } from "../../shared/browser/use-media-query";
import { PlatformMarks } from "../../shared/catalogue/platform-marks";
import { useGameLinkState } from "../../shared/navigation/use-game-link-state";
import { CatalogueCover } from "../../shared/ui/catalogue-cover";
import { hiddenPlatformsLabel } from "../search/game-search-view-model";
import { WishlistButton } from "../wishlist/wishlist-controls";
import type { RankedGame } from "./game-ranking-view-model";
import { PodiumPlatforms } from "./podium-platforms";
import { RankingReading, RankingValue } from "./ranking-reading";

/**
 * Places 1–3 of the ranked sequence on one stage. Reading and focus order run 1, 2, 3;
 * the stage sets the winner between its two followers. Places are told apart by height, scale and
 * how strongly their step catches the light, never by a colour that could read as a score.
 */
export function RankingPodium({
  games,
  stamp,
}: {
  games: readonly RankedGame[];
  /** The player's own mark on each game (#574). */
  stamp?: (game: RankedGame) => ReactNode;
}) {
  const linkState = useGameLinkState();
  const compact = useMediaQuery("(width < 620px)");
  return (
    <ol aria-label="Podio" className="ranking-podium" data-places={games.length}>
      {games.map((game) => {
        const gamePath = `/games/${game.gameId}/${game.slug}`;
        return (
          <li className="podium-place" data-place={game.position} key={game.gameId} value={game.position}>
            <article className="catalogue-card podium-card">
              <div className="podium-stage">
                <CatalogueCover caption={false} cover={game.cover} linkState={linkState} priority to={gamePath} />
                {compact ? <RankingValue reading={game.reading} visual /> : null}
                <div aria-hidden="true" className="podium-step">
                  <span className="podium-numeral">{game.position}</span>
                </div>
              </div>
              <div className="podium-record">
                {compact ? <span aria-hidden="true" className="podium-rank">{game.position}</span> : null}
                <div className="wishlist-title">
                  <h3 className="card-title podium-title">
                    <Link state={linkState} to={gamePath}>
                      <span className="sr-only">{`Puesto ${game.position}:`}</span>{" "}
                      {game.title}
                    </Link>
                  </h3>
                  <WishlistButton compact gameId={game.gameId} title={game.title} />
                </div>
                <div className="podium-meta">
                  <p className="podium-year">
                    <span className="sr-only">{game.yearLabel}</span>
                    <span aria-hidden="true">{game.year}</span>
                  </p>
                  {game.platforms.length === 0 ? null : compact ? (
                    <PodiumPlatforms game={game} />
                  ) : (
                    <PlatformMarks
                      label={`Plataformas de ${game.title}`}
                      marks={game.platforms.map((platform) => ({ key: platform.id, ...platform }))}
                      more={{ count: game.hiddenPlatformCount, label: hiddenPlatformsLabel(game.hiddenPlatformCount) }}
                    />
                  )}
                </div>
                <RankingReading reading={game.reading} title={game.title} variant="podium" />
                {stamp?.(game)}
              </div>
            </article>
          </li>
        );
      })}
    </ol>
  );
}
