import type { ReactNode } from "react";
import { Link } from "react-router-dom";

import { spanishGamesDestinations, type SpanishGamesView } from "./spanish-games-path";
import { useCurrentInSight } from "./use-current-in-sight";

/**
 * The section's own navigation: its five views as native links to their plain addresses, so each
 * one stays a permanent, shareable page and a filter never travels into another view.
 */
function SpanishGamesNavigation({ view }: { view: SpanishGamesView }) {
  const list = useCurrentInSight<HTMLElement>(view);

  return (
    <nav aria-label="Videojuegos españoles" className="platform-navigation-links spanish-games-navigation" ref={list}>
      {spanishGamesDestinations.map((destination) => (
        <Link
          aria-current={destination.view === view ? "page" : undefined}
          key={destination.view}
          to={destination.path}
        >
          {destination.label}
        </Link>
      ))}
    </nav>
  );
}

/** What makes a game Spanish here, in the product's own words, folded at the foot of every view. */
function SpanishGamesCriteria() {
  return (
    <details className="spanish-games-criteria">
      <summary>¿Qué es un videojuego español para Gameómetro?</summary>
      <div className="spanish-games-criteria-body">
        <p>
          El que desarrolla, en solitario o con otros, al menos un estudio de España. No cuentan la
          nacionalidad de la editora, el idioma ni dónde transcurre la historia.
        </p>
        <p>
          Partimos del país de cada estudio según IGDB. Si falta o no es correcto, lo revisamos a
          mano con fuentes públicas, así que puede que aún no estén todos.{" "}
          <Link className="text-link" to="/contacto">¿Echas alguno en falta? Cuéntanoslo</Link>
        </p>
      </div>
    </details>
  );
}

/** The frame every view of **Videojuegos españoles** (#614) shares around an existing screen. */
export function SpanishGamesSection({ view, children }: { view: SpanishGamesView; children: ReactNode }) {
  return (
    <div className="spanish-games" data-view={view}>
      <div className="page-container spanish-games-head">
        <SpanishGamesNavigation view={view} />
      </div>
      {children}
      <div className="page-container">
        <SpanishGamesCriteria />
      </div>
    </div>
  );
}
