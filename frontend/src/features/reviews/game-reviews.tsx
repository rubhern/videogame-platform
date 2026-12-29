import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useId, useRef, useState } from "react";
import { Link } from "react-router-dom";

import { GameMeter } from "../../shared/score/game-meter";
import { thermalBand, thermalLabels } from "../../shared/score/thermal-band";
import type { GameDetails } from "../game-details/game-details-api";
import { publicProfilePath } from "../profile/public-profile-api";
import { formatPersonalScore } from "../ratings/personal-score";
import { authenticationStartUrl } from "../session/auth-entry";
import { useSession } from "../session/use-session";
import { MyReview } from "./my-review";
import { ReportReviewDialog } from "./report-review-dialog";
import { ReviewForm } from "./review-form";
import {
  gameReviewsKey,
  gameReviewsQueryOptions,
  getMyReview,
  myReviewKey,
  type GameReview,
  type PersonalReview,
} from "./reviews-api";

export const REVIEWS_ID = "resenas";

const date = new Intl.DateTimeFormat("es-ES", { day: "numeric", month: "short", year: "numeric", timeZone: "Europe/Madrid" });
const count = new Intl.NumberFormat("es-ES", { useGrouping: "always" });

/** The quiet way down from the community score; absent while the game has no public review. */
export function ReviewsLink({ gameId }: { gameId: string }) {
  const reviews = useQuery(gameReviewsQueryOptions(gameId, 1));
  const total = reviews.data?.page.totalItems ?? 0;
  if (total === 0) return null;
  return (
    <p className="review-jump">
      <a className="text-link" href={`#${REVIEWS_ID}`}>
        Leer {total === 1 ? "la reseña" : `${count.format(total)} reseñas`}
      </a>
    </p>
  );
}

function ReviewScore({ value }: { value: number }) {
  const band = thermalBand(value);
  return (
    <p className="review-score" data-thermal={band ?? undefined}>
      <GameMeter className="review-meter" value={value} />
      <strong><span className="sr-only">Su puntuación: </span>{formatPersonalScore(value)}<small>/10</small></strong>
      {band === null ? null : <span>{thermalLabels[band]}</span>}
    </p>
  );
}

function ReviewItem({ review, onReport }: { review: GameReview; onReport: () => void }) {
  const [revealed, setRevealed] = useState(false);
  const text = useRef<HTMLParagraphElement>(null);
  const { alias, profilePublic } = review.author;
  const name = alias === undefined ? "Jugador de Gameómetro" : `@${alias}`;
  return (
    <li className="review-item">
      <header className="review-item-head">
        <div>
          <h3>{alias !== undefined && profilePublic ? <Link to={publicProfilePath(alias)}>{name}</Link> : name}</h3>
          <p className="review-date">
            <time dateTime={review.publishedAt}>{date.format(new Date(review.publishedAt))}</time>
            {review.editedAt === undefined ? null : " · Editada"}
          </p>
        </div>
        {review.score === undefined ? null : <ReviewScore value={review.score} />}
      </header>
      {review.containsSpoilers && !revealed ? (
        <div className="review-spoiler">
          <p>Esta reseña cuenta detalles de la historia.</p>
          <button
            aria-label={`Mostrar spoilers de la reseña de ${name}`}
            className="button"
            onClick={() => {
              setRevealed(true);
              requestAnimationFrame(() => text.current?.focus());
            }}
            type="button"
          >
            Mostrar spoilers
          </button>
        </div>
      ) : (
        <p className="review-body" ref={text} tabIndex={revealed ? -1 : undefined}>{review.text}</p>
      )}
      <button aria-label={`Denunciar la reseña de ${name}`} className="text-link review-report" onClick={onReport} type="button">
        Denunciar
      </button>
    </li>
  );
}

const saved: Record<PersonalReview["status"], string> = {
  published: "Tu reseña se ha publicado.",
  pending: "Hemos recibido tu reseña. La revisaremos antes de publicarla.",
  rejected: "Tu reseña se ha guardado.",
  hidden: "Tu reseña se ha guardado, pero sigue oculta.",
};

/**
 * What players write about this game (UC-032): newest first, a bounded page at a time, with the
 * visitor's own review above. Reviews never touch the community score. The section is last on the
 * page, so a failed read leaves everything else in place.
 */
export function GameReviews({ game }: { game: GameDetails }) {
  const { gameId } = game;
  const titleId = useId();
  const client = useQueryClient();
  const session = useSession();
  const authenticated = session.data?.authenticated === true;
  const [page, setPage] = useState(1);
  const [writing, setWriting] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [reported, setReported] = useState<GameReview | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const own = useRef<HTMLElement>(null);
  const reviews = useQuery(gameReviewsQueryOptions(gameId, page));
  const personal = useQuery({
    queryKey: myReviewKey(gameId),
    queryFn: ({ signal }) => getMyReview(gameId, signal),
    enabled: authenticated,
    retry: false,
    staleTime: 0,
  });
  const mine = authenticated ? (personal.data ?? null) : null;
  const total = reviews.data?.page.totalItems;
  const pages = reviews.data?.page.totalPages ?? 0;
  // A published review already stands above the list; an older public version keeps its place.
  const items = (reviews.data?.items ?? []).filter(
    (review) => mine?.status !== "published" || review.reviewId !== mine.reviewId,
  );
  const eligible = game.ratingEligibility.eligible;

  function refresh() {
    setPage(1);
    void client.invalidateQueries({ queryKey: gameReviewsKey(gameId) });
  }

  function turn(next: number) {
    setPage(next);
    heading.current?.focus({ preventScroll: true });
    heading.current?.scrollIntoView({ block: "start" });
  }

  /** Stops a read that started before the write, so it cannot bring the old answer back. */
  async function remember(review: PersonalReview | null) {
    await client.cancelQueries({ queryKey: myReviewKey(gameId) });
    client.setQueryData(myReviewKey(gameId), review);
    setWriting(false);
    setNotice(review === null ? "Tu reseña se ha eliminado." : saved[review.status]);
    refresh();
    focusSoon(review === null ? heading : own);
  }

  const focusSoon = (target: typeof heading | typeof own) =>
    requestAnimationFrame(() => target.current?.focus());

  return (
    <section aria-labelledby={titleId} className="game-reviews" id={REVIEWS_ID}>
      <div className="review-intro">
        <h2 id={titleId} ref={heading} tabIndex={-1}>Reseñas</h2>
        <p className="review-total">
          {total === undefined
            ? reviews.isError ? "No disponibles ahora" : "Cargando reseñas…"
            : total === 0 ? "Todavía no hay ninguna"
              : total === 1 ? "1 reseña de jugadores" : `${count.format(total)} reseñas de jugadores`}
        </p>
        {writing || mine !== null || session.isPending || (authenticated && !personal.isSuccess) ? null
          : !eligible ? <p className="review-hint">Podrás escribir la tuya cuando el juego esté a la venta.</p>
            : authenticated ? (
              <button className="button button-primary" onClick={() => { setNotice(null); setWriting(true); }} type="button">
                Escribir reseña
              </button>
            ) : (
              <a className="button button-primary" href={authenticationStartUrl(`/games/${gameId}/${game.slug}`)}>
                Escribir reseña <span className="sr-only">(iniciar sesión)</span>
              </a>
            )}
        {authenticated && personal.isError ? (
          <p className="review-error" role="status">
            No se pudo comprobar si ya tienes una reseña.{" "}
            <button className="text-link" onClick={() => void personal.refetch()} type="button">Reintentar</button>
          </p>
        ) : null}
      </div>

      <div className="review-main">
        <p className="review-notice" role="status">{notice}</p>
        {writing ? (
          <ReviewForm
            authenticated={authenticated}
            game={game}
            onCancel={() => { setWriting(false); focusSoon(mine === null ? heading : own); }}
            onSaved={(review) => void remember(review)}
            review={mine}
          />
        ) : mine === null ? null : (
          <MyReview
            focusRef={own}
            onDeleted={() => void remember(null)}
            onEdit={() => { setNotice(null); setWriting(true); }}
            review={mine}
          />
        )}

        {reviews.isPending ? null : reviews.data === undefined ? (
          <p className="review-error" role="status">
            No se pudieron cargar las reseñas.{" "}
            <button className="text-link" onClick={() => void reviews.refetch()} type="button">Reintentar</button>
          </p>
        ) : total === 0 ? (
          mine !== null || writing ? null : (
            <p className="review-empty">
              {eligible
                ? "¿Ya lo has jugado? Cuenta qué te ha parecido y ayuda a otros a decidirse."
                : "Las reseñas empezarán cuando el juego llegue a los jugadores."}
            </p>
          )
        ) : (
          <>
            <ul aria-busy={reviews.isPlaceholderData} className="review-list" role="list">
              {items.map((review) => (
                <ReviewItem key={review.reviewId} onReport={() => { setNotice(null); setReported(review); }} review={review} />
              ))}
            </ul>
            {pages > 1 || page > 1 ? (
              <nav aria-label="Páginas de reseñas" className="review-pages">
                {page > 1 ? (
                  <button className="button view-action view-action-back" onClick={() => turn(page - 1)} type="button">
                    <span aria-hidden="true">←</span> Anterior
                  </button>
                ) : null}
                <span className="result-count">Página {count.format(page)} de {count.format(Math.max(pages, page))}</span>
                {page < pages ? (
                  <button className="button view-action" onClick={() => turn(page + 1)} type="button">
                    Siguiente <span aria-hidden="true">→</span>
                  </button>
                ) : null}
              </nav>
            ) : null}
          </>
        )}
      </div>

      {reported === null ? null : (
        <ReportReviewDialog
          onClose={() => setReported(null)}
          onSent={() => { setReported(null); setNotice("Gracias. Revisaremos la denuncia."); }}
          review={reported}
        />
      )}
    </section>
  );
}
