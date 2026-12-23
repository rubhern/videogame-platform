import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";

import { platformListQueryOptions } from "../platform-preferences/use-platform-preferences";
import { featuredPlatforms, otherPlatforms } from "../platforms/platform-context";
import { GAME_RANKING_KEY } from "../rankings/game-ranking-api";
import { AdministrationError, getProductSettings, PRODUCT_SETTINGS_KEY, updateProductSettings, type ProductSettingUpdate } from "./administration-api";

const sources = { igdb: "IGDB", community: "Gameómetro" };
const keys = ["igdb", "community"] as const;
type Draft = { revision: number; igdb: string; community: string };

function ScopeEditor({ scope, csrfToken }: { scope: string; csrfToken: string }) {
  const client = useQueryClient();
  const [draft, setDraft] = useState<Draft>();
  const queryKey = [...PRODUCT_SETTINGS_KEY, scope];
  const query = useQuery({
    queryKey,
    queryFn: ({ signal }) => getProductSettings(signal, undefined, scope),
    staleTime: 0,
  });
  const save = useMutation({
    mutationFn: ({ revision, changes }: { revision: number; changes: ProductSettingUpdate[] }) =>
      updateProductSettings(revision, changes, csrfToken),
    onSuccess: (updated) => {
      client.setQueryData(queryKey, updated);
      setDraft(undefined);
      void client.invalidateQueries({ queryKey: PRODUCT_SETTINGS_KEY, exact: true });
      void client.invalidateQueries({ queryKey: GAME_RANKING_KEY });
    },
    onError: (error) => {
      if (error instanceof AdministrationError && error.code === "PRODUCT_SETTINGS_REVISION_CONFLICT") {
        setDraft(undefined);
        void client.invalidateQueries({ queryKey: PRODUCT_SETTINGS_KEY });
      }
    },
  });
  if (query.isPending) return <p role="status">Cargando mínimos…</p>;
  if (query.isError) return <p role="alert">No se pudieron leer los mínimos. <button className="button" type="button"
    onClick={() => void query.refetch()}>Reintentar</button></p>;

  const saved = query.data.rankingMinimums;
  const values = draft ?? { revision: query.data.revision, igdb: String(saved?.igdb ?? ""), community: String(saved?.community ?? "") };
  const changes = keys.filter((source) => values[source] !== String(saved?.[source] ?? ""))
    .map((source) => ({ key: `rankings.${source}.${scope}`, ...(values[source] ? { value: Number(values[source]) } : {}) }));
  return <form onSubmit={(event) => {
    event.preventDefault();
    if (changes.length && !save.isPending) save.mutate({ revision: values.revision, changes });
  }}>
    <div className="admin-settings-grid">
      {keys.map((source) => <div className="admin-field admin-setting" key={source}>
        <label htmlFor={`minimum-${source}`}>Mínimo específico de {sources[source]}</label>
        <div className="admin-setting-control">
          <input id={`minimum-${source}`} type="number" min={1} max={100000} step={1} inputMode="numeric"
            aria-describedby="ranking-scope-help" placeholder="Heredado" disabled={save.isPending}
            value={values[source]} onChange={(event) => {
              save.reset();
              setDraft({ ...values, [source]: event.target.value });
            }} />
        </div>
      </div>)}
    </div>
    <div className="admin-control-actions">
      <button className="button" type="button" disabled={!draft || save.isPending}
        onClick={() => { setDraft(undefined); save.reset(); }}>Descartar cambios específicos</button>
      <button className="button button-primary" type="submit" disabled={!changes.length || save.isPending}>
        {save.isPending ? "Guardando…" : "Guardar mínimos específicos"}
      </button>
    </div>
    {save.isSuccess && <p className="notice" role="status">Mínimos específicos guardados.</p>}
    {save.isError && <p className="notice notice-warning" role="alert">
      {save.error instanceof AdministrationError && save.error.code === "PRODUCT_SETTINGS_REVISION_CONFLICT"
        ? "Los ajustes cambiaron. Revisa los valores actualizados e inténtalo de nuevo."
        : "No se pudieron guardar los mínimos. Revisa los valores y tu sesión."}
    </p>}
  </form>;
}

export function RankingMinimums({ csrfToken }: { csrfToken: string }) {
  const [scope, setScope] = useState("");
  const directory = useQuery(platformListQueryOptions());
  const items = directory.data?.items ?? [];
  const platforms = [...featuredPlatforms, ...otherPlatforms(items)];
  const directIds = new Set(platforms.flatMap((item) => item.platformIds));
  const preferredOnly = items.filter((item) => !directIds.has(item.platformId));
  return <section className="admin-section" aria-labelledby="ranking-scopes">
    <h2 id="ranking-scopes">Por plataforma o género</h2>
    <p className="admin-lead">Para cada fuente se aplica el menor mínimo entre la lista, la plataforma y el género.
      Con un mínimo general de 100, 50 en PS5 y 30 en Carreras, bastan 30 puntuaciones al combinar ambos filtros.</p>
    <div className="admin-field">
      <label htmlFor="ranking-scope">Plataforma o género</label>
      <select id="ranking-scope" value={scope} onChange={(event) => setScope(event.target.value)}>
        <option value="">Elige una plataforma o un género</option>
        <optgroup label="Plataformas">
          {platforms.map((platform) => <option key={platform.key} value={`platform-${platform.platformIds[0]}`}>{platform.name}</option>)}
        </optgroup>
        <optgroup label="Géneros">
          {directory.data?.genres?.map((genre) => <option key={genre.genreId} value={`genre-${genre.genreId}`}>{genre.name}</option>)}
        </optgroup>
        {preferredOnly.length > 0 && <optgroup label="Otras de Mis plataformas">
          {preferredOnly.map((item) => <option key={item.platformId} value={`platform-${item.platformId}`}>{item.name}</option>)}
        </optgroup>}
      </select>
      <p className="admin-quiet" id="ranking-scope-help">De 1 a 100.000. Deja el campo vacío y guarda para quitar la excepción de esa fuente.</p>
    </div>
    {directory.isError && <button className="button" type="button" onClick={() => void directory.refetch()}>Reintentar carga de filtros</button>}
    {scope && <ScopeEditor key={scope} scope={scope} csrfToken={csrfToken} />}
  </section>;
}
