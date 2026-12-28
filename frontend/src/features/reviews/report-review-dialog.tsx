import { useMutation } from "@tanstack/react-query";
import { useId, useState } from "react";

import { ReviewDialog } from "./review-dialog";
import { ReviewError, reportReview, reviewReasons, type GameReview, type ReviewReason } from "./reviews-api";

const reasons = Object.entries(reviewReasons) as [ReviewReason, string][];

function reportFailure(error: Error): string {
  if (error instanceof ReviewError) {
    if (error.status === 429) return "Has enviado varias denuncias seguidas. Espera unos minutos y vuelve a intentarlo.";
    if (error.status === 404) return "Esta reseña ya no está publicada, así que no hace falta denunciarla.";
  }
  return "No se pudo enviar la denuncia. Inténtalo de nuevo o escribe a hola@gameometro.com.";
}

/** Anyone may report, without an account; the review stays visible until it is reviewed. */
export function ReportReviewDialog({ review, onClose, onSent }: {
  review: GameReview;
  onClose: () => void;
  onSent: () => void;
}) {
  const id = useId();
  const [reason, setReason] = useState<ReviewReason | null>(null);
  const [details, setDetails] = useState("");
  const send = useMutation({
    mutationFn: (chosen: ReviewReason) => reportReview(review.reviewId, chosen, details.trim()),
    onSuccess: onSent,
  });
  const author = review.author.alias === undefined ? "" : ` de @${review.author.alias}`;

  return (
    <ReviewDialog
      actions={
        <>
          <button className="button" disabled={send.isPending} onClick={onClose} type="button">Cancelar</button>
          <button className="button button-primary" disabled={reason === null || send.isPending} form={id} type="submit">
            {send.isPending ? "Enviando…" : "Enviar denuncia"}
          </button>
        </>
      }
      busy={send.isPending}
      onClose={onClose}
      title={`Denunciar reseña${author}`}
    >
      <form
        className="review-report-form"
        id={id}
        onSubmit={(event) => {
          event.preventDefault();
          if (reason !== null && !send.isPending) send.mutate(reason);
        }}
      >
        <fieldset disabled={send.isPending}>
          <legend>¿Qué ocurre?</legend>
          {reasons.map(([value, label]) => (
            <label key={value}>
              <input checked={reason === value} name={`${id}-reason`} onChange={() => setReason(value)} type="radio" />
              {label}
            </label>
          ))}
        </fieldset>
        <label className="review-report-details">
          Detalles (opcional)
          <textarea
            disabled={send.isPending}
            maxLength={500}
            onChange={(event) => setDetails(event.target.value)}
            rows={3}
            value={details}
          />
        </label>
      </form>
      <p>Revisaremos la denuncia. La reseña seguirá visible mientras tanto. No incluyas datos personales.</p>
      {send.error ? <p className="review-error" role="alert">{reportFailure(send.error)}</p> : null}
    </ReviewDialog>
  );
}
