import { GameMeter } from "../../shared/score/game-meter";
import { toDiscoveryScores } from "../../shared/score/discovery-scores-model";
import { thermalBand, thermalLabels } from "../../shared/score/thermal-band";
import type { AwardGame } from "./award-nominee";

const decimal = new Intl.NumberFormat("es-ES", { minimumFractionDigits: 1, maximumFractionDigits: 1 });
const integer = new Intl.NumberFormat("es-ES", { useGrouping: "always" });

function counted(count: number, singular: string, plural: string): string {
  return `${integer.format(count)} ${count === 1 ? singular : plural}`;
}

/**
 * Both readings of a nominee, always in the same order: Gameómetro's community in its temperature,
 * then the IGDB players in neutral ink. A source without a score says so and keeps its place.
 */
export function AwardScores({ game, title, scale }: { game: AwardGame; title: string; scale: "winner" | "nominee" }) {
  const scores = toDiscoveryScores(game.scores);
  const community = scores.find((score) => score.source === "gameometro") ?? null;
  const external = scores.find((score) => score.source === "igdb") ?? null;
  const band = community === null ? null : thermalBand(community.value);
  const winner = scale === "winner";
  const mark = <img alt="" height="32" src="/assets/providers/igdb.svg" width="64" />;

  return (
    <ul aria-label={`Puntuaciones de ${title}`} className="goty-scores" data-scale={scale}>
      <li className="goty-score" data-thermal={band ?? undefined}>
        <GameMeter className="goty-score-mark" value={community?.value ?? null} />
        <p className="goty-score-reading">
          <span className={winner ? "goty-score-source" : "sr-only"}>Gameómetro{winner ? null : ": "}</span>
          {community === null ? (
            <strong className="goty-score-none">Sin nota todavía</strong>
          ) : (
            <strong>
              {decimal.format(community.value)}
              <span className={winner ? "goty-score-scale" : "sr-only"}>/10</span>
              {band === null ? null : <span className="sr-only">, {thermalLabels[band]}</span>}
            </strong>
          )}
          {community === null ? null : (
            <span className="goty-score-count">{counted(community.count, "puntuación", "puntuaciones")}</span>
          )}
        </p>
      </li>
      <li className="goty-score">
        {external?.source === "igdb" ? (
          <a
            aria-label={`Jugadores IGDB: fuente de la puntuación de ${title}`}
            className="goty-score-mark goty-score-attribution"
            href={external.attributionUrl}
          >
            {mark}
          </a>
        ) : (
          <span className="goty-score-mark goty-score-attribution">{mark}</span>
        )}
        <p className="goty-score-reading">
          <span className={winner ? "goty-score-source" : "sr-only"}>Jugadores IGDB{winner ? null : ": "}</span>
          {external === null ? (
            <strong className="goty-score-none">Sin nota</strong>
          ) : (
            <strong>
              {decimal.format(external.value)}
              <span className={winner ? "goty-score-scale" : "sr-only"}>/10</span>
            </strong>
          )}
          {external === null ? null : (
            <span className="goty-score-count">{counted(external.count, "valoración", "valoraciones")}</span>
          )}
        </p>
      </li>
    </ul>
  );
}
