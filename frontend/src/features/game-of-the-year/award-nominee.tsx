import { useState, type CSSProperties } from "react";
import { Link } from "react-router-dom";

import { toWordmark } from "../../shared/catalogue/title-wordmark";
import { useGameLinkState } from "../../shared/navigation/use-game-link-state";
import { ineligibleReasons } from "../ratings/rating-eligibility";
import type { ListPersonalRating } from "../rankings/use-ranking-personal-ratings";
import { AwardRateButton } from "./award-rate-button";
import { AwardScores } from "./award-scores";
import type { GameOfTheYearResponse } from "./game-of-the-year-api";
import { WinnerLaurel } from "./award-marks";

export type AwardNominee = NonNullable<GameOfTheYearResponse["edition"]>["nominees"][number];
export type AwardGame = NonNullable<AwardNominee["game"]>;

type NomineeProps = {
  nominee: AwardNominee;
  personalOf: (gameId: string) => ListPersonalRating;
  onRate: (game: AwardGame, title: string, anchor: HTMLButtonElement) => void;
};

/** Where a frame narrower than the image keeps it: the operator's choice across, the heads down. */
function framing(game: AwardGame): CSSProperties {
  return { objectPosition: `${game.imagePosition}% 18%` };
}

function GameLink({ nominee, children }: { nominee: AwardNominee; children: React.ReactNode }) {
  const state = useGameLinkState();
  return nominee.game === undefined ? children : (
    <Link state={state} to={`/games/${nominee.game.gameId}/${nominee.game.slug}`}>{children}</Link>
  );
}

function RateAction({ nominee, scale, personalOf, onRate }: NomineeProps & { scale: "winner" | "nominee" }) {
  const { game, title } = nominee;
  if (game === undefined) return <p className="goty-note">Todavía no está en nuestro catálogo</p>;
  if (!game.ratingEligibility.eligible) {
    return <p className="goty-note">{ineligibleReasons[game.ratingEligibility.reason]}</p>;
  }
  return (
    <AwardRateButton
      onOpen={({ currentTarget }) => onRate(game, title, currentTarget)}
      scale={scale}
      state={personalOf(game.gameId)}
      title={title}
    />
  );
}

/** The winner's stage: its landscape art across the page, or its cover shown whole over its light. */
function WinnerArt({ game }: { game: AwardGame }) {
  const [failed, setFailed] = useState(false);
  const { image } = game;
  if (failed || image.kind === "fallback") return null;
  const cover = image.kind === "cover";
  const compact = image.compactUrl === image.url ? undefined : `${image.compactUrl} 1280w, ${image.url} 1920w`;
  return (
    <>
      <span className="goty-art-light" style={{ "--art": `url(${JSON.stringify(image.compactUrl)})` } as CSSProperties} />
      <img
        alt=""
        className={cover ? "goty-art-cover" : "goty-art-scene"}
        fetchPriority="high"
        onError={() => setFailed(true)}
        sizes="100vw"
        src={image.url}
        srcSet={cover ? undefined : compact}
        style={cover ? undefined : framing(game)}
      />
    </>
  );
}

/** The edition's winner, above everything else on the page. */
export function AwardWinner(props: NomineeProps) {
  const { nominee } = props;
  const { game, title } = nominee;
  const wordmark = toWordmark(title);
  return (
    <section aria-labelledby="goty-winner" className="goty-winner">
      <div aria-hidden="true" className="goty-art">
        {game === undefined ? null : <WinnerArt game={game} key={game.gameId} />}
      </div>
      <div className="page-container goty-lead">
        <p className="goty-kicker"><WinnerLaurel />Ganador del GOTY</p>
        <h2 className="goty-title" id="goty-winner">
          <GameLink nominee={nominee}>
            {wordmark.main}
            {wordmark.sub === null ? null : (
              <><span className="sr-only">{wordmark.delimiter} </span><span className="goty-subtitle">{wordmark.sub}</span></>
            )}
          </GameLink>
        </h2>
        <div className="goty-facts">
          {game === undefined ? null : <AwardScores game={game} scale="winner" title={title} />}
          <RateAction {...props} scale="winner" />
        </div>
      </div>
    </section>
  );
}

/** One nominee as a slice of its own art. */
export function AwardNomineeSlice(props: NomineeProps) {
  const { nominee } = props;
  const { game, title } = nominee;
  const [failed, setFailed] = useState(false);
  return (
    <li className="goty-nominee">
      {game === undefined || failed || game.image.kind === "fallback" ? null : (
        <img
          alt=""
          className="goty-nominee-art"
          decoding="async"
          onError={() => setFailed(true)}
          src={game.image.compactUrl}
          style={framing(game)}
        />
      )}
      <div className="goty-nominee-body">
        <h3><GameLink nominee={nominee}>{title}</GameLink></h3>
        {game === undefined ? null : <AwardScores game={game} scale="nominee" title={title} />}
        <RateAction {...props} scale="nominee" />
      </div>
    </li>
  );
}
