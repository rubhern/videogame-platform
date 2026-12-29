import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState, type Ref } from "react";

import { sessionQueryOptions } from "../session/use-session";
import { ReviewDialog } from "./review-dialog";
import { deleteMyReview, myReviewKey, ReviewError, reviewReasons, type PersonalReview } from "./reviews-api";

const states: Record<PersonalReview["status"], string> = {
  published: "Publicada",
  pending: "Pendiente de revisión",
  rejected: "No aprobada",
  hidden: "Oculta",
};

function Explanation({ review }: { review: PersonalReview }) {
  if (review.status === "published") return null;
  if (review.status === "pending") {
    return (
      <p className="review-state-text">
        {review.publiclyVisible
          ? "Tus cambios esperan revisión. Mientras tanto se sigue viendo la versión anterior."
          : "Solo tú puedes verla por ahora. Aparecerá aquí en cuanto la revisemos."}
      </p>
    );
  }
  return (
    <div className="review-state-text">
      {review.moderation ? (
        <p>
          Motivo: {reviewReasons[review.moderation.reason].toLocaleLowerCase("es-ES")}.
          {review.moderation.note ? ` ${review.moderation.note}` : ""}
        </p>
      ) : null}
      <p>
        {review.publiclyVisible
          ? "Se sigue viendo la versión anterior. "
          : "Solo tú puedes verla. "}
        Puedes editarla y volver a enviarla, o escribir a{" "}
        <a href="mailto:hola@gameometro.com">hola@gameometro.com</a> si no estás de acuerdo.
      </p>
    </div>
  );
}

/** The author's own review with its real state: only the author sees why it is not public. */
export function MyReview({ review, focusRef, onEdit, onDeleted }: {
  review: PersonalReview;
  focusRef: Ref<HTMLElement>;
  onEdit: () => void;
  onDeleted: () => void;
}) {
  const client = useQueryClient();
  const [confirming, setConfirming] = useState(false);
  const remove = useMutation({
    mutationFn: async () => {
      const session = await client.fetchQuery(sessionQueryOptions());
      if (!session.authenticated) throw new ReviewError(401, "AUTHENTICATION_REQUIRED", null);
      await deleteMyReview(review.gameId, review.entityTag, session.csrfToken);
    },
    onSuccess: () => {
      setConfirming(false);
      onDeleted();
    },
    onError: (error) => {
      if (error instanceof ReviewError && (error.status === 412 || error.status === 404)) {
        void client.invalidateQueries({ queryKey: myReviewKey(review.gameId) });
      }
    },
  });
  const failure =
    remove.error instanceof ReviewError && remove.error.status === 401
      ? "Tu sesión ha caducado. Vuelve a iniciar sesión."
      : remove.error instanceof ReviewError && remove.error.status === 412
        ? "Tu reseña cambió en otra sesión. Revísala antes de eliminarla."
        : "No se pudo eliminar la reseña. Inténtalo de nuevo.";

  return (
    <article aria-label="Tu reseña" className="review-mine" data-state={review.status} ref={focusRef} tabIndex={-1}>
      <header className="review-item-head">
        <div>
          <h3>Tu reseña</h3>
          <p className="review-state">{states[review.status]}</p>
        </div>
      </header>
      <Explanation review={review} />
      <p className="review-body">{review.text}</p>
      {review.containsSpoilers ? <p className="review-date">Marcada con spoilers</p> : null}
      <div className="review-actions">
        <button className="button" onClick={onEdit} type="button">Editar</button>
        <button className="button button-danger" onClick={() => { remove.reset(); setConfirming(true); }} type="button">
          Eliminar
        </button>
      </div>
      {confirming ? (
        <ReviewDialog
          actions={
            <>
              <button className="button" disabled={remove.isPending} onClick={() => setConfirming(false)} type="button">
                Cancelar
              </button>
              <button className="button button-danger" disabled={remove.isPending} onClick={() => remove.mutate()} type="button">
                {remove.isPending ? "Eliminando…" : "Eliminar reseña"}
              </button>
            </>
          }
          busy={remove.isPending}
          onClose={() => setConfirming(false)}
          title="¿Eliminar tu reseña?"
        >
          <p>Dejará de verse y no se podrá recuperar. Tu puntuación no cambia.</p>
          {remove.error ? <p className="review-error" role="alert">{failure}</p> : null}
        </ReviewDialog>
      ) : null}
    </article>
  );
}
