import { useQuery } from "@tanstack/react-query";
import { useId, useState, type FormEvent } from "react";

import { searchGames } from "../search/game-search-api";

const SEARCH_RESULTS = 5;

/** Finds one catalogued game by hand for an entry of an operator's file. */
export function GamePicker({ label, onPick, onCancel }: {
  label: string;
  onPick: (game: { gameId: string; title: string }) => void;
  onCancel: () => void;
}) {
  const searchId = useId();
  const [query, setQuery] = useState("");
  const [submitted, setSubmitted] = useState("");
  const results = useQuery({
    queryKey: ["catalogue-search", "editorial-picker", submitted],
    queryFn: ({ signal }) => searchGames({ q: submitted, page: 1, pageSize: SEARCH_RESULTS }, undefined, signal),
    enabled: submitted.length > 0,
    staleTime: 60_000,
  });

  function search(event: FormEvent) {
    event.preventDefault();
    setSubmitted(query.trim());
  }

  return <div className="admin-confirm" role="group" aria-label={label}>
    <form className="admin-request-form" onSubmit={search}>
      <div className="admin-field">
        <label htmlFor={searchId}>Buscar en el catálogo</label>
        <input id={searchId} type="search" value={query} autoFocus
          onChange={(event) => setQuery(event.target.value)} />
      </div>
      <div className="admin-confirm-actions">
        <button className="button" type="button" onClick={onCancel}>Cancelar</button>
        <button className="button button-primary" type="submit" disabled={query.trim().length === 0}>Buscar</button>
      </div>
    </form>
    {results.isFetching ? <p className="admin-quiet" role="status">Buscando…</p>
      : results.isError ? <p className="notice notice-danger" role="alert">La búsqueda no está disponible.</p>
        : results.data ? results.data.items.length === 0 ? <p className="admin-quiet" role="status">Sin resultados.</p>
          : <ul className="admin-facts">
            {results.data.items.map((game) => <li key={game.gameId}>
              <button className="button" type="button"
                onClick={() => onPick({ gameId: game.gameId, title: game.canonicalTitle })}>
                {game.canonicalTitle}
              </button>
            </li>)}
          </ul> : null}
  </div>;
}
