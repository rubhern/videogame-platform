import type { MouseEventHandler } from "react";

import { thermalBand, thermalLabels } from "../../shared/score/thermal-band";
import { formatPersonalScore } from "../ratings/personal-score";
import type { ListPersonalRating } from "../rankings/use-ranking-personal-ratings";

/** The player's own score of a nominee: **Puntuar**, or their score in its own temperature. */
export function AwardRateButton({ title, state, scale, onOpen }: {
  title: string;
  state: ListPersonalRating;
  scale: "winner" | "nominee";
  onOpen: MouseEventHandler<HTMLButtonElement>;
}) {
  const value = state.status === "known" ? (state.rating?.contribution ?? null) : null;
  const band = value === null ? null : thermalBand(value);
  const label = band === null ? "" : thermalLabels[band];
  const score = value === null ? "" : formatPersonalScore(value);

  return (
    <button
      aria-haspopup="dialog"
      aria-label={
        value === null
          ? state.status === "checking" ? `Tu puntuación de ${title}: comprobando` : `Puntuar ${title}`
          : `Tu puntuación de ${title}: ${label} ${score}/10. Cambiar`
      }
      className="goty-rate"
      data-scale={scale}
      data-state={value === null ? "open" : "rated"}
      data-thermal={band ?? undefined}
      onClick={onOpen}
      type="button"
    >
      {value === null ? "Puntuar" : scale === "winner" ? `Tu puntuación: ${score} · ${label}` : (
        <><span className="goty-rate-caption">Tu puntuación</span> {score}/10</>
      )}
    </button>
  );
}
