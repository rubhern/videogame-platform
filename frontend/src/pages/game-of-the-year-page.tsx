import { keepPreviousData, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link, useLocation } from "react-router-dom";

import type { GameDetails } from "../features/game-details/game-details-api";
import {
  GAME_OF_THE_YEAR_KEY, GameOfTheYearApiError, gameOfTheYearQueryOptions,
} from "../features/game-of-the-year/game-of-the-year-api";
import { GOTY_PATH, gotyPath, readGotyYear } from "../features/game-of-the-year/game-of-the-year-path";
import { GameOfTheYearLoading, GameOfTheYearShell } from "../features/game-of-the-year/game-of-the-year-shell";
import { AwardNomineeSlice, AwardWinner, type AwardGame } from "../features/game-of-the-year/award-nominee";
import { QuickRatePop } from "../features/rankings/quick-rate-pop";
import { useListRatingResume } from "../features/rankings/use-list-rating-resume";
import { useListPersonalRatings } from "../features/rankings/use-ranking-personal-ratings";
import { PlatformRatingDialog } from "../features/ratings/platform-rating-dialog";
import { useSession } from "../features/session/use-session";
import { useDocumentTitle } from "../shared/browser/use-document-title";
import { StageLight } from "../shared/ui/stage-light";

type Selection = {
  game: AwardGame;
  title: string;
  winner: boolean;
  anchor: HTMLButtonElement;
  details?: GameDetails;
};

function Notice({ kicker, title, children }: { kicker: string; title: string; children: React.ReactNode }) {
  return (
    <div className="page-container goty-state">
      <div className="notice notice-empty" role="status">
        <p className="notice-kicker">{kicker}</p>
        <h2>{title}</h2>
        {children}
      </div>
    </div>
  );
}

/**
 * The Game of the Year of The Game Awards (#615): one edition, its winner over its nominees, each
 * with both scores and the player's own. The edition is the operator's record of the official
 * announcement; scores and ratings never change it.
 */
export function GameOfTheYearPage() {
  const { pathname } = useLocation();
  const year = readGotyYear(pathname) ?? undefined;
  // Another edition replaces this one in place, so the year selector never leaves the page.
  const query = useQuery({ ...gameOfTheYearQueryOptions(year), placeholderData: keepPreviousData });
  const queryClient = useQueryClient();
  const session = useSession();
  const csrfToken = session.data?.authenticated === true ? session.data.csrfToken : null;
  const edition = query.data?.edition;
  const years = query.data?.years ?? [];
  const nominees = edition?.nominees ?? [];
  const gameIds = nominees.flatMap(({ game }) => (game === undefined ? [] : [game.gameId])).sort();
  const personalOf = useListPersonalRatings([gameIds], csrfToken !== null);
  const [selection, setSelection] = useState<Selection | null>(null);
  const shown = edition?.year;
  useDocumentTitle(shown === undefined ? "GOTY: el Juego del Año · Gameómetro" : `GOTY ${shown} · Gameómetro`);
  // A visitor who rates here signs in and comes back to this same edition.
  const returnTo = shown === undefined ? GOTY_PATH : gotyPath(shown, years[0]);

  function refresh() {
    void queryClient.invalidateQueries({ queryKey: GAME_OF_THE_YEAR_KEY });
  }

  const resume = useListRatingResume({
    context: "goty",
    csrfToken,
    onSaved: refresh,
    sessionPending: session.isPending,
    titleOf: (gameId) => nominees.find(({ game }) => game?.gameId === gameId)?.title ?? null,
  });

  function close(current: Selection, changed: boolean) {
    setSelection(null);
    current.anchor.focus({ preventScroll: true });
    if (changed) refresh();
  }

  if (query.isPending) return <GameOfTheYearLoading />;
  if (query.isError && (query.data === undefined || query.isPlaceholderData)) {
    const missing = query.error instanceof GameOfTheYearApiError &&
      (query.error.code === "GAME_OF_THE_YEAR_EDITION_NOT_FOUND" || query.error.code === "FILTER_INVALID");
    return (
      <GameOfTheYearShell year={undefined} years={[]}>
        {missing ? (
          <Notice kicker="Edición no disponible" title={`No tenemos el GOTY ${year ?? ""}`.trimEnd()}>
            <Link className="button button-primary" to={GOTY_PATH}>Ver la última edición</Link>
          </Notice>
        ) : (
          <div className="page-container goty-state">
            <div className="notice notice-danger" role="alert">
              <p className="notice-kicker">No disponible</p>
              <h2>No se pudo cargar el GOTY</h2>
              <button className="button button-danger" onClick={() => void query.refetch()} type="button">Reintentar</button>
              {query.error.correlationId === null ? null : (
                <p className="notice-reference">Referencia para soporte: {query.error.correlationId}</p>
              )}
            </div>
          </div>
        )}
      </GameOfTheYearShell>
    );
  }
  if (edition === undefined) {
    return (
      <GameOfTheYearShell year={undefined} years={[]}>
        <Notice kicker="Próximamente" title="Todavía no hay ninguna edición del GOTY">
          <p>Aquí verás al ganador y a los nominados al Juego del Año de The Game Awards.</p>
        </Notice>
      </GameOfTheYearShell>
    );
  }

  const winner = nominees.find((nominee) => nominee.winner);
  const others = nominees.filter((nominee) => !nominee.winner);
  const own = selection === null ? null : personalOf(selection.game.gameId);
  const rate = (isWinner: boolean) => (game: AwardGame, title: string, anchor: HTMLButtonElement) =>
    setSelection({ game, title, winner: isWinner, anchor });

  return (
    <GameOfTheYearShell year={edition.year} years={years}>
      {resume.notice === null ? null : (
        <div className="page-container">
          <p className="quick-rate-notice" data-tone={resume.notice.tone} role="status">{resume.notice.text}</p>
        </div>
      )}
      {/* Keyed by edition, so each one makes its own entrance. */}
      <div className="goty-edition" data-status={edition.status} key={edition.year}>
        {winner === undefined ? (
          <StageLight images={others.flatMap(({ game }) =>
            game === undefined || game.image.kind === "fallback" ? [] : [game.image.compactUrl])} />
        ) : (
          <AwardWinner nominee={winner} onRate={rate(true)} personalOf={personalOf} />
        )}
        {edition.status === "nominees_pending" ? (
          <Notice kicker={`GOTY ${edition.year}`} title="Los nominados todavía no se han anunciado">
            <p>Los publicaremos aquí cuando The Game Awards los anuncie.</p>
          </Notice>
        ) : (
          <section aria-labelledby="goty-nominees" className="goty-nominees">
            <div className="page-container goty-nominees-head">
              <h2 id="goty-nominees">Nominados</h2>
              {edition.status === "winner_pending" ? (
                <p>El ganador se anunciará en la gala de The Game Awards.</p>
              ) : null}
            </div>
            <ul className="goty-slices" role="list">
              {others.map((nominee) => (
                <AwardNomineeSlice key={nominee.title} nominee={nominee} onRate={rate(false)} personalOf={personalOf} />
              ))}
            </ul>
          </section>
        )}
        <p className="page-container goty-source">
          {edition.status === "nominees_pending" ? "Edición según " : "Ganador y nominados según "}
          <a href={edition.sourceUrl}>The Game Awards</a>. Las notas son de la comunidad de Gameómetro y de los
          jugadores de IGDB, y no influyen en el premio.
        </p>
      </div>
      {selection !== null && selection.details === undefined && own !== null ? (
        <QuickRatePop
          anchor={selection.anchor}
          context="goty"
          csrfToken={csrfToken}
          game={{ gameId: selection.game.gameId, slug: selection.game.slug, title: selection.title }}
          kicker={`${selection.winner ? "Ganador" : "Nominado"} del GOTY ${edition.year}`}
          onClose={(changed) => close(selection, changed)}
          onPlatforms={(details) => setSelection({ ...selection, details })}
          returnTo={returnTo}
          state={own}
        />
      ) : null}
      {selection?.details !== undefined ? (
        <PlatformRatingDialog
          csrfToken={csrfToken}
          game={selection.details}
          onClose={(saved) => close(selection, saved !== null)}
          rating={own?.status === "known" ? own.rating : null}
          returnTo={returnTo}
        />
      ) : null}
      {resume.recovered === null ? null : (
        <PlatformRatingDialog
          csrfToken={csrfToken}
          game={resume.recovered.details}
          onClose={resume.clearRecovered}
          rating={resume.recovered.rating}
          recoveredPlatforms={resume.recovered.platforms}
          returnTo={returnTo}
        />
      )}
    </GameOfTheYearShell>
  );
}
