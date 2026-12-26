import { keepPreviousData, useMutation, useQuery, useQueryClient, type QueryClient } from "@tanstack/react-query";
import { useEffect, useId, useRef, useState, type FormEvent, type ReactNode } from "react";
import { Link } from "react-router-dom";

import { SPANISH_GAMES_PATH } from "../spanish-games/spanish-games-path";
import { ADMINISTRATION_KEY, EDITORIAL_ATTENTION_KEY } from "./administration-api";
import { countries, countryName, SPAIN } from "./countries";
import { GamePicker } from "./game-picker";
import {
  correctStudioCountry, decideGameSpanishOrigin, getGameSpanishOrigin, getSpanishOriginOverview, getStudio,
  listGameDecisions, listStudios, removeGameDecision, removeStudioCorrection, SPANISH_ORIGIN_KEY,
  type Evidence, type GameDecisionKind, type OriginClassification, type Studio, type StudioFilter,
} from "./spanish-origin-api";
import { EvidenceFailure, EvidenceForm } from "./spanish-origin-form";

const number = new Intl.NumberFormat("es-ES", { useGrouping: "always" });
const date = new Intl.DateTimeFormat("es-ES", { dateStyle: "medium" });

const FILTERS: { value: StudioFilter; label: string }[] = [
  { value: "missing_country", label: "Sin país" },
  { value: "spanish", label: "Españoles" },
  { value: "corrected", label: "Corregidos" },
  { value: "all", label: "Todos" },
];

const STATUS: Record<OriginClassification["status"], string> = {
  spanish: "Español",
  not_spanish: "No español",
  unknown: "Origen desconocido",
};

const BASIS: Record<OriginClassification["basis"], string> = {
  game_exception: "decisión sobre el juego",
  studio_correction: "país corregido del estudio",
  provider: "país según IGDB",
  insufficient_evidence: "falta el país de algún estudio",
};

function classificationText({ status, basis }: OriginClassification): string {
  return `${STATUS[status]} · ${BASIS[basis]}`;
}

/** An operator's change can move games in every public view, so nothing public stays cached. */
function refresh(client: QueryClient) {
  void client.invalidateQueries({ queryKey: SPANISH_ORIGIN_KEY });
  void client.invalidateQueries({ queryKey: EDITORIAL_ATTENTION_KEY });
  void client.invalidateQueries({ predicate: ({ queryKey }) => queryKey[0] !== ADMINISTRATION_KEY[0], refetchType: "none" });
}

function LoadFailure({ onRetry }: { onRetry: () => void }) {
  return <p className="notice notice-danger" role="alert">
    No se pudo leer. <button className="button" type="button" onClick={onRetry}>Reintentar</button>
  </p>;
}

function Pager({ page, onPage, label }: {
  page: { number: number; totalPages: number }; onPage: (page: number) => void; label: string;
}) {
  if (page.totalPages <= 1) return null;
  return <nav aria-label={label} className="admin-control-actions">
    <button className="button" type="button" disabled={page.number <= 1} onClick={() => onPage(page.number - 1)}>Anterior</button>
    <span className="admin-quiet">Página {page.number} de {number.format(page.totalPages)}</span>
    <button className="button" type="button" disabled={page.number >= page.totalPages}
      onClick={() => onPage(page.number + 1)}>Siguiente</button>
  </nav>;
}

function Overview() {
  const query = useQuery({ queryKey: [...SPANISH_ORIGIN_KEY, "overview"], queryFn: ({ signal }) => getSpanishOriginOverview(signal), staleTime: 0 });
  if (query.isPending) return <p role="status">Cargando el resumen…</p>;
  if (query.isError) return <LoadFailure onRetry={() => void query.refetch()} />;
  const data = query.data;
  return <dl className="admin-facts">
    {([
      ["Videojuegos españoles", data.spanishGames],
      ["Estudios desarrolladores", data.studios],
      ["Sin país conocido", data.studiosWithoutCountry],
      ["Pendientes de consultar en IGDB", data.studiosPendingObservation],
      ["Estudios corregidos", data.correctedStudios],
      ["Juegos con decisión propia", data.decidedGames],
    ] as const).map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{number.format(value)}</dd></div>)}
  </dl>;
}

function providerCountry(studio: Studio): string {
  if (studio.providerCountry !== undefined) return countryName(studio.providerCountry);
  return studio.providerObservedAt === undefined ? "Sin consultar" : "No lo indica";
}

function StudioEditor({ studio, csrfToken }: { studio: Studio; csrfToken: string }) {
  const client = useQueryClient();
  const id = useId();
  const [country, setCountry] = useState(studio.correction?.country ?? SPAIN);
  const save = useMutation({
    mutationFn: (evidence: Evidence) => correctStudioCountry(studio.studioId, country, evidence, csrfToken),
    onSuccess: () => refresh(client),
  });
  const remove = useMutation({
    mutationFn: () => removeStudioCorrection(studio.studioId, csrfToken),
    onSuccess: () => refresh(client),
  });
  return <>
    <dl className="admin-facts">
      <div><dt>País según IGDB</dt><dd>{providerCountry(studio)}</dd></div>
      <div><dt>País corregido</dt><dd>{studio.correction ? countryName(studio.correction.country) : "Sin corrección"}</dd></div>
      <div><dt>País que se aplica</dt><dd>
        <strong>{studio.effectiveCountry === undefined ? "Desconocido" : countryName(studio.effectiveCountry)}</strong>
      </dd></div>
    </dl>
    {studio.correction ? <div className="admin-block">
      <p>
        {studio.correction.justification}{" "}
        {studio.correction.evidenceUrl ? <a className="text-link" href={studio.correction.evidenceUrl} rel="noreferrer">Fuente</a> : null}{" "}
        <span className="admin-quiet">Corregido el {date.format(new Date(studio.correction.correctedAt))}</span>
      </p>
      <button className="button" type="button" disabled={remove.isPending} onClick={() => remove.mutate()}>
        {remove.isPending ? "Quitando…" : "Quitar la corrección y usar IGDB"}
      </button>
      {remove.isError ? <EvidenceFailure error={remove.error} /> : null}
    </div> : null}
    <EvidenceForm error={save.error} initial={studio.correction} onSubmit={(evidence) => save.mutate(evidence)}
      pending={save.isPending} submitLabel={studio.correction ? "Actualizar la corrección" : "Corregir el país"}>
      <div className="admin-field">
        <label htmlFor={`${id}-country`}>País del estudio</label>
        <select id={`${id}-country`} value={country} onChange={(event) => setCountry(Number(event.target.value))}>
          {countries.map((option) => <option key={option.country} value={option.country}>{option.name}</option>)}
        </select>
      </div>
    </EvidenceForm>
    {save.isSuccess ? <p className="notice" role="status">
      Corrección guardada. Se aplica ya a todos los juegos del estudio.
    </p> : null}
  </>;
}

/** A panel opened from a row further down: it takes the focus and gives it back when it closes. */
function OriginPanel({ label, title, onClose, children }: {
  label: string; title: ReactNode; onClose: () => void; children: ReactNode;
}) {
  const panel = useRef<HTMLElement>(null);
  const opener = useRef<Element | null>(null);
  useEffect(() => {
    opener.current ??= document.activeElement;
    panel.current?.focus();
  }, []);

  function close() {
    onClose();
    if (opener.current instanceof HTMLElement) opener.current.focus();
  }

  return <section aria-label={label} className="admin-run" ref={panel} tabIndex={-1}>
    <div className="admin-run-head">
      <h3>{title}</h3>
      <button className="button" type="button" onClick={close}>Cerrar</button>
    </div>
    {children}
  </section>;
}

function StudioPanel({ studioId, csrfToken, onClose, onGame }: {
  studioId: string; csrfToken: string; onClose: () => void; onGame: (gameId: string) => void;
}) {
  const [page, setPage] = useState(1);
  const query = useQuery({
    queryKey: [...SPANISH_ORIGIN_KEY, "studio", studioId, page],
    queryFn: ({ signal }) => getStudio(studioId, page, signal),
    placeholderData: keepPreviousData, staleTime: 0,
  });
  if (query.isPending) return <p role="status">Cargando el estudio…</p>;
  if (query.isError) return <LoadFailure onRetry={() => void query.refetch()} />;
  const { studio, games, page: metadata } = query.data;
  return <OriginPanel label={`Estudio ${studio.name}`} onClose={onClose} title={studio.name}>
    <StudioEditor csrfToken={csrfToken}
      key={`${studio.studioId}-${studio.correction?.correctedAt ?? ""}`} studio={studio} />
    <h4>{metadata.totalItems === 1 ? "1 juego desarrollado" : `${number.format(metadata.totalItems)} juegos desarrollados`}</h4>
    <div className="admin-table-scroll" role="region" aria-label={`Juegos de ${studio.name}`} tabIndex={0}>
      <table className="admin-table">
        <thead><tr><th scope="col">Juego</th><th scope="col">Año</th><th scope="col">Clasificación</th><th scope="col">Decisión</th></tr></thead>
        <tbody>
          {games.map((game) => <tr key={game.gameId}>
            <td><Link className="text-link" to={`/games/${game.gameId}/${game.slug}`}>{game.canonicalTitle}</Link></td>
            <td>{game.firstReleaseYear ?? "Sin fecha"}</td>
            <td>{classificationText(game.classification)}</td>
            <td><button className="button" type="button" onClick={() => onGame(game.gameId)}>
              Revisar <span className="sr-only">{game.canonicalTitle}</span>
            </button></td>
          </tr>)}
        </tbody>
      </table>
    </div>
    <Pager label={`Páginas de juegos de ${studio.name}`} onPage={setPage} page={metadata} />
  </OriginPanel>;
}

function Studios({ csrfToken, onGame }: { csrfToken: string; onGame: (gameId: string) => void }) {
  const id = useId();
  const [draft, setDraft] = useState("");
  const [search, setSearch] = useState<{ q: string; filter: StudioFilter; page: number }>({ q: "", filter: "missing_country", page: 1 });
  const [selected, setSelected] = useState<string | null>(null);
  const query = useQuery({
    queryKey: [...SPANISH_ORIGIN_KEY, "studios", search],
    queryFn: ({ signal }) => listStudios({ filter: search.filter, page: search.page, ...(search.q ? { q: search.q } : {}) }, signal),
    placeholderData: keepPreviousData, staleTime: 0,
  });

  function submit(event: FormEvent) {
    event.preventDefault();
    setSelected(null);
    // A name is looked up among every studio: whoever types one is after that studio.
    setSearch({ q: draft.trim(), filter: draft.trim() ? "all" : search.filter, page: 1 });
  }

  return <section className="admin-section" aria-labelledby={`${id}-title`}>
    <h2 id={`${id}-title`}>Estudios</h2>
    <p className="admin-lead">
      IGDB indica el país de cada estudio. Si falta o no es correcto, corrígelo aquí: la corrección vale para
      todos sus juegos y ninguna sincronización la cambia. Primero aparecen los estudios con más interés.
    </p>
    <form className="admin-request-form" onSubmit={submit} role="search" aria-label="Buscar estudios">
      <div className="admin-request-fields">
        <div className="admin-field">
          <label htmlFor={`${id}-name`}>Nombre del estudio</label>
          <input id={`${id}-name`} type="search" maxLength={100} value={draft} onChange={(event) => setDraft(event.target.value)} />
        </div>
        <div className="admin-field">
          <label htmlFor={`${id}-filter`}>Mostrar</label>
          <select id={`${id}-filter`} value={search.filter}
            onChange={(event) => { setSelected(null); setSearch({ ...search, filter: event.target.value as StudioFilter, page: 1 }); }}>
            {FILTERS.map((filter) => <option key={filter.value} value={filter.value}>{filter.label}</option>)}
          </select>
        </div>
      </div>
      <div className="admin-control-actions"><button className="button button-primary" type="submit">Buscar</button></div>
    </form>
    {selected === null ? null : <StudioPanel csrfToken={csrfToken} key={selected} onClose={() => setSelected(null)}
      onGame={onGame} studioId={selected} />}
    {query.isPending ? <p role="status">Cargando estudios…</p>
      : query.isError ? <LoadFailure onRetry={() => void query.refetch()} />
        : query.data.items.length === 0 ? <p className="admin-quiet" role="status">Ningún estudio coincide.</p>
          : <>
            <div className="admin-table-scroll" role="region" aria-label="Resultados de estudios" tabIndex={0}>
              <table className="admin-table">
                <caption>{query.data.page.totalItems === 1 ? "1 estudio" : `${number.format(query.data.page.totalItems)} estudios`}</caption>
                <thead><tr>
                  <th scope="col">Estudio</th><th scope="col">País según IGDB</th><th scope="col">País corregido</th>
                  <th scope="col">Juegos</th><th scope="col">Acciones</th>
                </tr></thead>
                <tbody>
                  {query.data.items.map((studio) => <tr key={studio.studioId}>
                    <td>{studio.name}</td>
                    <td>{providerCountry(studio)}</td>
                    <td>{studio.correction ? <strong>{countryName(studio.correction.country)}</strong> : "—"}</td>
                    <td>{number.format(studio.developedGames)}</td>
                    <td><button className="button" type="button" aria-expanded={selected === studio.studioId}
                      onClick={() => setSelected(studio.studioId)}>
                      Ver y corregir <span className="sr-only">{studio.name}</span>
                    </button></td>
                  </tr>)}
                </tbody>
              </table>
            </div>
            <Pager label="Páginas de estudios" page={query.data.page}
              onPage={(page) => { setSelected(null); setSearch({ ...search, page }); }} />
          </>}
  </section>;
}

type Choice = "automatic" | GameDecisionKind;

const CHOICES: { value: Choice; label: string }[] = [
  { value: "automatic", label: "Automático" },
  { value: "include", label: "Incluir como videojuego español" },
  { value: "exclude", label: "Excluir como videojuego español" },
];

/** One game's studios, classification and decision, wherever an operator needs to review it. */
export function GamePanel({ gameId, csrfToken, onClose }: { gameId: string; csrfToken: string; onClose: () => void }) {
  const query = useQuery({
    queryKey: [...SPANISH_ORIGIN_KEY, "game", gameId],
    queryFn: ({ signal }) => getGameSpanishOrigin(gameId, signal),
    staleTime: 0,
  });
  if (query.isPending) return <p role="status">Cargando el juego…</p>;
  if (query.isError) return <LoadFailure onRetry={() => void query.refetch()} />;
  const { game, developers, decision } = query.data;
  return <OriginPanel label={`Origen de ${game.canonicalTitle}`} onClose={onClose}
    title={<Link className="text-link" to={`/games/${game.gameId}/${game.slug}`}>{game.canonicalTitle}</Link>}>
    <p role="status">{classificationText(game.classification)}</p>
    <ul className="admin-facts">
      {developers.length === 0 ? <li>IGDB no acredita ningún desarrollador.</li> : developers.map((studio) => <li key={studio.studioId}>
        <strong>{studio.name}</strong>: {studio.effectiveCountry === undefined ? "país desconocido" : countryName(studio.effectiveCountry)}
        {studio.correction ? " (corregido)" : ""}
      </li>)}
    </ul>
    <GameDecision csrfToken={csrfToken} decision={decision} gameId={gameId}
      key={decision?.decidedAt ?? "automatic"} />
  </OriginPanel>;
}

function GameDecision({ gameId, decision, csrfToken }: {
  gameId: string;
  decision: { decision: GameDecisionKind; justification: string; evidenceUrl?: string } | undefined;
  csrfToken: string;
}) {
  const client = useQueryClient();
  const id = useId();
  const current: Choice = decision?.decision ?? "automatic";
  const [choice, setChoice] = useState<Choice>(current);
  const save = useMutation({
    mutationFn: (evidence: Evidence | null) => choice === "automatic" || evidence === null
      ? removeGameDecision(gameId, csrfToken)
      : decideGameSpanishOrigin(gameId, choice, evidence, csrfToken),
    onSuccess: () => refresh(client),
  });
  const options = <fieldset className="admin-choices">
    <legend>Clasificación de este juego</legend>
    {CHOICES.map(({ value, label }) => <label key={value} htmlFor={`${id}-${value}`}>
      <input checked={choice === value} id={`${id}-${value}`} name={`${id}-choice`} type="radio" value={value}
        onChange={() => { save.reset(); setChoice(value); }} />
      {label}
    </label>)}
  </fieldset>;

  if (choice === "automatic") {
    return <div className="admin-evidence-form">
      {options}
      <p className="admin-quiet">Se aplica el país de sus estudios.</p>
      {current === "automatic" ? null : <div className="admin-control-actions">
        <button className="button button-primary" type="button" disabled={save.isPending} onClick={() => save.mutate(null)}>
          {save.isPending ? "Guardando…" : "Volver a la clasificación automática"}
        </button>
      </div>}
      {save.isError ? <EvidenceFailure error={save.error} /> : null}
    </div>;
  }
  return <EvidenceForm error={save.error} initial={decision} onSubmit={(evidence) => save.mutate(evidence)}
    pending={save.isPending} submitLabel={choice === "include" ? "Incluir el juego" : "Excluir el juego"}>
    {options}
  </EvidenceForm>;
}

function Decisions({ onGame }: { onGame: (gameId: string) => void }) {
  const [page, setPage] = useState(1);
  const query = useQuery({
    queryKey: [...SPANISH_ORIGIN_KEY, "decisions", page],
    queryFn: ({ signal }) => listGameDecisions(page, signal),
    placeholderData: keepPreviousData, staleTime: 0,
  });
  if (query.isPending) return <p role="status">Cargando decisiones…</p>;
  if (query.isError) return <LoadFailure onRetry={() => void query.refetch()} />;
  if (query.data.items.length === 0) return <p className="admin-quiet">Ningún juego tiene una decisión propia.</p>;
  return <>
    <div className="admin-table-scroll" role="region" aria-label="Juegos con decisión propia" tabIndex={0}>
      <table className="admin-table">
        <caption>Juegos con decisión propia, los últimos primero</caption>
        <thead><tr><th scope="col">Juego</th><th scope="col">Decisión</th><th scope="col">Justificación</th><th scope="col">Acciones</th></tr></thead>
        <tbody>
          {query.data.items.map(({ game, decision }) => <tr key={game.gameId}>
            <td>{game.canonicalTitle}</td>
            <td>{decision.decision === "include" ? "Incluido" : "Excluido"}</td>
            <td>
              {decision.justification}{" "}
              {decision.evidenceUrl ? <a className="text-link" href={decision.evidenceUrl} rel="noreferrer">Fuente</a> : null}
            </td>
            <td><button className="button" type="button" onClick={() => onGame(game.gameId)}>
              Revisar <span className="sr-only">{game.canonicalTitle}</span>
            </button></td>
          </tr>)}
        </tbody>
      </table>
    </div>
    <Pager label="Páginas de decisiones" onPage={setPage} page={query.data.page} />
  </>;
}

/**
 * Which games are Spanish (#614, UC-031): the provider's country of each studio beside the
 * operator's correction, and the decision that includes or excludes one game over both.
 */
export function SpanishOrigin({ csrfToken }: { csrfToken: string }) {
  const id = useId();
  const [picking, setPicking] = useState(false);
  const [gameId, setGameId] = useState<string | null>(null);

  function openGame(next: string) {
    setPicking(false);
    setGameId(next);
    document.getElementById(`${id}-games`)?.scrollIntoView?.({ block: "start" });
  }

  return <>
    <section className="admin-section" aria-labelledby={`${id}-overview`}>
      <div className="admin-section-head">
        <h2 id={`${id}-overview`}>Videojuegos españoles</h2>
        <Link className="button" to={SPANISH_GAMES_PATH}>Ver la sección</Link>
      </div>
      <p className="admin-lead">
        Un juego es español si lo desarrolla al menos un estudio de España. Manda la decisión sobre el juego;
        después, el país corregido de cada estudio y, por último, el que indica IGDB.
      </p>
      <Overview />
    </section>
    <Studios csrfToken={csrfToken} onGame={openGame} />
    <section className="admin-section" aria-labelledby={`${id}-games`}>
      <h2 id={`${id}-games`}>Decisiones por juego</h2>
      <p className="admin-lead">
        Para los casos que el país de sus estudios no resuelve, como la participación de la división española de
        una compañía internacional.
      </p>
      {picking ? <GamePicker label="Elegir un juego" onCancel={() => setPicking(false)} onPick={(game) => openGame(game.gameId)} />
        : <div className="admin-control-actions">
          <button className="button button-primary" type="button" onClick={() => { setGameId(null); setPicking(true); }}>Buscar un juego</button>
        </div>}
      {gameId === null ? null : <GamePanel csrfToken={csrfToken} gameId={gameId} key={gameId} onClose={() => setGameId(null)} />}
      <Decisions onGame={openGame} />
    </section>
  </>;
}
