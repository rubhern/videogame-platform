import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useId, useRef, useState, type ChangeEvent } from "react";
import { Link } from "react-router-dom";

import { GAME_OF_THE_YEAR_KEY } from "../game-of-the-year/game-of-the-year-api";
import { GOTY_PATH } from "../game-of-the-year/game-of-the-year-path";
import {
  AdministrationError,
  deleteGameOfTheYearEdition,
  GAME_OF_THE_YEAR_EDITIONS_KEY,
  getGameOfTheYearEdition,
  getGameOfTheYearEditions,
  loadGameOfTheYear,
  previewGameOfTheYear,
  type GameOfTheYearAssignment,
  type GameOfTheYearEditionSummary,
  type GameOfTheYearPreview,
  type GameOfTheYearPreviewEdition,
  type GameOfTheYearPreviewNominee,
  type GameOfTheYearStatus,
  type GameOfTheYearWarning,
} from "./administration-api";
import { CopyPrompt } from "./copy-prompt";
import { GamePicker } from "./game-picker";

/** The years one file may hold, as the server enforces it. */
const MAX_EDITIONS = 20;
const FIRST_YEAR = 2003;
const LAST_YEAR = 2099;

const STATUSES: Record<GameOfTheYearStatus, string> = {
  nominees_pending: "Nominados sin anunciar",
  winner_pending: "Ganador sin anunciar",
  awarded: "Ganador anunciado",
};

const WARNINGS: Record<GameOfTheYearWarning, string> = {
  unmatched: "Sin coincidencia en el catálogo",
  ambiguous_title: "Varios juegos con ese título",
  duplicate_game: "Juego repetido en la edición",
};

const dateTime = new Intl.DateTimeFormat("es-ES", { dateStyle: "short", timeStyle: "short" });

/** The operator's choice for one nominee: another game, or showing it without one. */
type Choice = { kind: "game"; gameId: string; title: string } | { kind: "none" };
type Choices = Readonly<Record<string, Choice>>;

const place = (year: number, position: number) => `${year}-${position}`;

function failureMessage(error: unknown): { tone: "warning" | "danger"; text: string } {
  if (!(error instanceof AdministrationError)) return { tone: "danger", text: "No se pudo completar la operación." };
  switch (error.code) {
    case "GAME_OF_THE_YEAR_FILE_INVALID":
      return {
        tone: "warning",
        text: `El fichero no es válido${error.pointer ? ` (${error.pointer})` : ""}. Corrígelo e inténtalo de nuevo; no se ha guardado nada.`,
      };
    case "GAME_OF_THE_YEAR_EDITION_NOT_FOUND":
      return { tone: "warning", text: "Esa edición ya no existe. La relación de ediciones se ha actualizado." };
    case "CSRF_VALIDATION_FAILED":
      return { tone: "warning", text: "La comprobación de seguridad caducó. Recarga la página e inténtalo de nuevo; no se ha guardado nada." };
    case "ACCESS_DENIED":
      return { tone: "warning", text: "Tu cuenta ya no tiene el rol de operador del catálogo." };
    case "AUTHENTICATION_REQUIRED":
      return { tone: "warning", text: "Tu sesión ha caducado. Vuelve a iniciar sesión." };
    default:
      return {
        tone: "danger",
        text: `No se pudo completar la operación.${error.correlationId ? ` Referencia para soporte: ${error.correlationId}.` : ""}`,
      };
  }
}

function Failure({ error }: { error: unknown }) {
  const { tone, text } = failureMessage(error);
  return <p className={`notice notice-${tone}`} role="alert">{text}</p>;
}

function rangeError(from: number, to: number): string | null {
  const valid = (year: number) => Number.isInteger(year) && year >= FIRST_YEAR && year <= LAST_YEAR;
  if (!valid(from) || !valid(to)) return `Usa años entre ${FIRST_YEAR} y ${LAST_YEAR}.`;
  if (to < from) return "El último año no puede ser anterior al primero.";
  if (to - from >= MAX_EDITIONS) return `Un fichero lleva como máximo ${MAX_EDITIONS} ediciones.`;
  return null;
}

function PromptSection({ version, template, now }: { version: string; template: string; now: Date }) {
  const id = useId();
  const [from, setFrom] = useState(String(now.getUTCFullYear()));
  const [to, setTo] = useState(String(now.getUTCFullYear()));
  const error = rangeError(Number(from), Number(to));
  const years = error !== null ? "" : from === to ? from : `${from} to ${to}`;
  const prompt = template.replaceAll("{{YEARS}}", years);
  const errorId = `${id}-error`;
  const field = (name: "from" | "to", label: string, value: string, change: (value: string) => void) => (
    <div className="admin-field">
      <label htmlFor={`${id}-${name}`}>{label}</label>
      <input id={`${id}-${name}`} type="number" inputMode="numeric" min={FIRST_YEAR} max={LAST_YEAR} value={value}
        aria-invalid={error ? true : undefined} aria-describedby={error ? errorId : undefined}
        onChange={(event) => change(event.target.value)} />
    </div>
  );

  return <section className="admin-section" aria-labelledby={`${id}-title`}>
    <h2 id={`${id}-title`}>Prompt para el modelo</h2>
    <p className="admin-lead">
      Elige los años, copia el prompt y pégalo en un modelo con búsqueda web. El modelo entrega un fichero JSON
      descargable, que se carga abajo. Versión del prompt: <span className="admin-code">{version}</span>.
    </p>
    <div className="admin-request-fields">
      {field("from", "Primer año", from, setFrom)}
      {field("to", "Último año", to, setTo)}
    </div>
    {error ? <p className="admin-field-error" id={errorId}>{error}</p> : null}
    <div className="admin-field">
      <label htmlFor={`${id}-prompt`}>Prompt</label>
      <textarea id={`${id}-prompt`} className="admin-prompt" readOnly rows={14} value={prompt} />
    </div>
    <CopyPrompt key={prompt} prompt={prompt} disabled={error !== null} />
  </section>;
}

function chosenGame(nominee: GameOfTheYearPreviewNominee, choice: Choice | undefined): string {
  if (choice?.kind === "none") return "Sin enlace: solo su título";
  if (choice?.kind === "game") return `${choice.title} (elegido a mano)`;
  if (!nominee.match) return "Sin enlace: solo su título";
  return `${nominee.match.title} (${nominee.match.matchedBy === "igdb_slug" ? "por IGDB" : "por título"})`;
}

function PreviewEditionTable({ edition, choices, onChoose }: {
  edition: GameOfTheYearPreviewEdition;
  choices: Choices;
  onChoose: (key: string, choice: Choice | null) => void;
}) {
  const [picking, setPicking] = useState<number | null>(null);
  return <section className="admin-run" aria-label={`GOTY ${edition.year}`}>
    <div className="admin-run-head">
      <h3>GOTY {edition.year}</h3>
      <p className="admin-run-time">{STATUSES[edition.status]}</p>
    </div>
    <p>
      {edition.replaces ? "Sustituirá la edición ya cargada" : "Edición nueva"} · <a href={edition.sourceUrl}>Fuente oficial</a>
    </p>
    {edition.nominees.length === 0 ? null : (
      <div className="admin-table-scroll" role="region" aria-label={`Nominados de ${edition.year}`} tabIndex={0}>
        <table className="admin-table">
          <caption>{edition.nominees.length} nominados en {edition.year}</caption>
          <thead>
            <tr>
              <th scope="col">Título</th>
              <th scope="col">Resultado</th>
              <th scope="col">Juego del catálogo</th>
              <th scope="col">Avisos y acciones</th>
            </tr>
          </thead>
          <tbody>
            {edition.nominees.map((nominee) => {
              const key = place(edition.year, nominee.position);
              const choice = choices[key];
              return <tr key={nominee.position}>
                <td>{nominee.title}</td>
                <td>{nominee.winner ? <strong>Ganador</strong> : "Nominado"}</td>
                <td>{chosenGame(nominee, choice)}</td>
                <td>
                  {choice === undefined && nominee.warnings.length > 0 ? <ul className="admin-warning">
                    {nominee.warnings.map((warning) => <li key={warning}>{WARNINGS[warning]}</li>)}
                  </ul> : null}
                  <div className="admin-control-actions">
                    <button className="button" type="button" onClick={() => setPicking(nominee.position)}>
                      Elegir juego{" "}<span className="sr-only">para {nominee.title}</span>
                    </button>
                    {choice !== undefined
                      ? <button className="button" type="button" onClick={() => onChoose(key, null)}>Deshacer</button>
                      : nominee.match
                        ? <button className="button" type="button" onClick={() => onChoose(key, { kind: "none" })}>Quitar enlace</button>
                        : null}
                  </div>
                  {picking === nominee.position ? <GamePicker label={`Elegir juego para ${nominee.title}`}
                    onCancel={() => setPicking(null)}
                    onPick={(game) => { onChoose(key, { kind: "game", ...game }); setPicking(null); }} /> : null}
                </td>
              </tr>;
            })}
          </tbody>
        </table>
      </div>
    )}
  </section>;
}

function assignments(preview: GameOfTheYearPreview, choices: Choices): GameOfTheYearAssignment[] {
  return preview.editions.flatMap(({ year, nominees }) => nominees.flatMap(({ position }): GameOfTheYearAssignment[] => {
    const choice = choices[place(year, position)];
    if (choice === undefined) return [];
    return [choice.kind === "game" ? { year, position, gameId: choice.gameId } : { year, position }];
  }));
}

function yearList(editions: readonly { year: number }[]): string {
  return new Intl.ListFormat("es-ES").format(editions.map(({ year }) => String(year)));
}

function useRefreshEditions() {
  const queryClient = useQueryClient();
  return () => {
    void queryClient.invalidateQueries({ queryKey: GAME_OF_THE_YEAR_EDITIONS_KEY });
    void queryClient.invalidateQueries({ queryKey: GAME_OF_THE_YEAR_KEY });
  };
}

function LoadSection({ csrfToken }: { csrfToken: string }) {
  const id = useId();
  const refresh = useRefreshEditions();
  const [content, setContent] = useState("");
  const [choices, setChoices] = useState<Choices>({});
  const feedback = useRef<HTMLDivElement>(null);
  const preview = useMutation<GameOfTheYearPreview, AdministrationError, string>({
    mutationFn: (text) => previewGameOfTheYear(text, csrfToken),
    onSuccess: () => setChoices({}),
  });
  const load = useMutation({
    mutationFn: (current: GameOfTheYearPreview) => loadGameOfTheYear(content, assignments(current, choices), csrfToken),
    onSettled: () => {
      refresh();
      feedback.current?.focus();
    },
    onSuccess: () => { preview.reset(); setContent(""); setChoices({}); },
  });

  function change(text: string) {
    setContent(text);
    preview.reset();
    load.reset();
  }

  function readFile(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    if (file) void file.text().then(change);
  }

  function choose(key: string, choice: Choice | null) {
    setChoices((previous) => {
      const others = Object.entries(previous).filter(([entry]) => entry !== key);
      return Object.fromEntries(choice === null ? others : [...others, [key, choice]]);
    });
  }

  const current = preview.data;
  return <section className="admin-section" aria-labelledby={`${id}-title`}>
    <h2 id={`${id}-title`}>Cargar ediciones</h2>
    <p className="admin-lead">
      Elige el fichero JSON con uno o varios años, o pega su contenido. La previsualización empareja cada juego con
      el catálogo sin guardar nada; después puedes corregirlo y cargarlo. Cada año del fichero sustituye por completo
      a su edición y los demás no cambian.
    </p>
    <div className="admin-field">
      <label htmlFor={`${id}-file`}>Fichero</label>
      <input id={`${id}-file`} type="file" accept=".json,.txt,application/json,text/plain" onChange={readFile} />
    </div>
    <div className="admin-field">
      <label htmlFor={`${id}-content`}>Contenido del fichero</label>
      <textarea id={`${id}-content`} className="admin-prompt" rows={8} value={content}
        onChange={(event) => change(event.target.value)} />
    </div>
    <div className="admin-control-actions">
      <button className="button" type="button" disabled={content.trim().length === 0 || preview.isPending}
        onClick={() => { load.reset(); preview.mutate(content); }}>
        {preview.isPending ? "Previsualizando…" : "Previsualizar"}
      </button>
    </div>
    {preview.isError ? <Failure error={preview.error} /> : null}
    {current ? <>
      <div className="admin-runs">
        {current.editions.map((edition) => (
          <PreviewEditionTable key={edition.year} edition={edition} choices={choices} onChoose={choose} />
        ))}
      </div>
      <div className="admin-control-actions">
        <button className="button button-primary" type="button" disabled={load.isPending} onClick={() => load.mutate(current)}>
          {load.isPending ? "Cargando…" : current.editions.length === 1 ? "Cargar edición" : `Cargar ${current.editions.length} ediciones`}
        </button>
      </div>
    </> : null}
    <div className="admin-request-feedback" ref={feedback} tabIndex={-1}>
      {load.isError ? <Failure error={load.error} />
        : load.isSuccess ? <p className="notice" role="status">
          GOTY {yearList(load.data)} {load.data.length === 1 ? "cargado" : "cargados"}. <Link to={GOTY_PATH}>Ver la sección GOTY</Link>
        </p> : null}
    </div>
  </section>;
}

function EditionDetail({ year }: { year: number }) {
  const detail = useQuery({
    queryKey: [...GAME_OF_THE_YEAR_EDITIONS_KEY, year],
    queryFn: ({ signal }) => getGameOfTheYearEdition(year, signal),
  });
  if (detail.isPending) return <p className="admin-quiet" role="status">Cargando nominados…</p>;
  if (detail.isError) return <Failure error={detail.error} />;
  return <ol className="admin-facts">
    {detail.data.nominees.map((nominee) => <li key={nominee.position}>
      {nominee.winner ? <strong>{nominee.title} · Ganador</strong> : nominee.title}
      <span className="admin-quiet">{nominee.game ? ` (catálogo: ${nominee.game.title})` : " (sin juego del catálogo)"}</span>
    </li>)}
  </ol>;
}

function LoadedEditions({ editions, csrfToken }: { editions: GameOfTheYearEditionSummary[]; csrfToken: string }) {
  const id = useId();
  const refresh = useRefreshEditions();
  const [open, setOpen] = useState<number | null>(null);
  const [confirming, setConfirming] = useState<number | null>(null);
  const remove = useMutation({
    mutationFn: (year: number) => deleteGameOfTheYearEdition(year, csrfToken),
    onSettled: () => {
      setConfirming(null);
      refresh();
    },
  });

  return <section className="admin-section" aria-labelledby={`${id}-title`}>
    <h2 id={`${id}-title`}>Ediciones cargadas</h2>
    <p className="admin-lead">La sección GOTY muestra las diez más recientes y se abre en la última.</p>
    {remove.isError ? <Failure error={remove.error} /> : null}
    {editions.length === 0 ? <p className="admin-quiet">Todavía no hay ediciones cargadas.</p>
      : <ul className="admin-runs">
        {editions.map((edition) => <li key={edition.year} className="admin-run">
          <div className="admin-run-head">
            <h3>GOTY {edition.year}</h3>
            <p className="admin-run-time">Cargada {dateTime.format(new Date(edition.loadedAt))}</p>
          </div>
          <p>
            {edition.winnerTitle ? <><strong>{edition.winnerTitle}</strong> · </> : null}
            {STATUSES[edition.status]} · {edition.nomineeCount} nominados · <a href={edition.sourceUrl}>Fuente oficial</a>
          </p>
          {edition.unmatchedCount > 0 ? <p className="admin-warning">
            {edition.unmatchedCount === 1
              ? "1 juego se muestra solo con su título: no está enlazado al catálogo."
              : `${edition.unmatchedCount} juegos se muestran solo con su título: no están enlazados al catálogo.`}
          </p> : null}
          <div className="admin-control-actions">
            <button className="button" type="button" aria-expanded={open === edition.year}
              onClick={() => setOpen(open === edition.year ? null : edition.year)}>
              {open === edition.year ? "Ocultar nominados" : "Ver nominados"}{" "}<span className="sr-only">de {edition.year}</span>
            </button>
            <button className="button button-danger" type="button" onClick={() => setConfirming(edition.year)}>
              Eliminar{" "}<span className="sr-only">GOTY {edition.year}</span>
            </button>
          </div>
          {confirming === edition.year ? <div className="admin-confirm" role="group" aria-label={`Eliminar GOTY ${edition.year}`}>
            <p>¿Eliminar la edición de {edition.year}? Dejará de aparecer en la sección GOTY.</p>
            <div className="admin-confirm-actions">
              <button className="button" type="button" autoFocus onClick={() => setConfirming(null)}>Conservar edición</button>
              <button className="button button-danger" type="button" disabled={remove.isPending}
                onClick={() => remove.mutate(edition.year)}>Sí, eliminar</button>
            </div>
          </div> : null}
          {open === edition.year ? <EditionDetail year={edition.year} /> : null}
        </li>)}
      </ul>}
  </section>;
}

/**
 * Interés editorial · GOTY (#615): the prompt that prepares a Game of the Year file, its preview
 * and load, and the loaded editions. The server validates, matches and stores.
 */
export function GameOfTheYearEditions({ csrfToken, now }: { csrfToken: string; now: Date }) {
  const overview = useQuery({
    queryKey: GAME_OF_THE_YEAR_EDITIONS_KEY,
    queryFn: ({ signal }) => getGameOfTheYearEditions(signal),
    staleTime: 0,
  });
  if (overview.isPending) return <p className="result-count" role="status">Cargando las ediciones del GOTY…</p>;
  if (overview.isError) return <div className="notice notice-danger" role="alert">
    <p>No se pudieron leer las ediciones del GOTY.</p>
    <button className="button button-danger" type="button" onClick={() => { void overview.refetch(); }}>Reintentar</button>
  </div>;
  return <>
    <PromptSection {...overview.data.prompt} now={now} />
    <LoadSection csrfToken={csrfToken} />
    <LoadedEditions editions={overview.data.editions} csrfToken={csrfToken} />
  </>;
}
