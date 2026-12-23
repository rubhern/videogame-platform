import { Link } from "react-router-dom";

import { BrandMark } from "../../shared/brand/brand-logo";
import { type RankingSource } from "./ranking-search";

const SOURCES: readonly { source: RankingSource; label: string }[] = [
  { source: "igdb", label: "Jugadores IGDB" },
  { source: "gameometro", label: "Comunidad Gameómetro" },
];

/** Both links retain the active platform, year and genre. */
export function RankingSourceSwitch({ source, pathForSource }: {
  source: RankingSource;
  pathForSource: (source: RankingSource) => string;
}) {
  return (
    <div className="ranking-sources">
      <nav aria-label="Puntuaciones del TOPómetro">
        <ul className="ranking-source-list">
          {SOURCES.map((entry) => (
            <li key={entry.source}>
              <Link
                aria-current={entry.source === source ? "true" : undefined}
                className="ranking-source"
                data-source={entry.source}
                preventScrollReset
                to={pathForSource(entry.source)}
              >
                {entry.source === "igdb" ? (
                  <img alt="" className="ranking-source-mark" height="22" src="/assets/providers/igdb.svg" width="44" />
                ) : (
                  <BrandMark className="ranking-source-mark" />
                )}
                <span>{entry.label}</span>
              </Link>
            </li>
          ))}
        </ul>
      </nav>
    </div>
  );
}
