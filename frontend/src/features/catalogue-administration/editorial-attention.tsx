import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useId, useRef, useState, type ChangeEvent, type FormEvent } from "react";

import { searchGames } from "../search/game-search-api";
import { nextYearHighlightsQueryOptions } from "../releases/featured-releases-api";
import {
  AdministrationError,
  deleteEditorialAttentionList,
  EDITORIAL_ATTENTION_KEY,
  getEditorialAttention,
  getEditorialAttentionList,
  loadEditorialAttention,
  previewEditorialAttention,
  type EditorialAttentionAssignment,
  type EditorialAttentionListSummary,
  type EditorialAttentionPreview,
  type EditorialAttentionPreviewEntry,
  type EditorialAttentionWarning,
} from "./administration-api";

/** The longest range one list may cover, as the server enforces it. */
const MAX_RANGE_DAYS = 92;
const SEARCH_RESULTS = 5;
type AnnualWindow = { from: string; to: string };

const WARNINGS: Record<EditorialAttentionWarning, string> = {
  unmatched: "Sin coincidencia en el catálogo",
  ambiguous_title: "Varios juegos con ese título",
  no_release_in_range: "Sin lanzamiento en el periodo: no cuenta",
  release_date_differs: "La fecha del fichero no coincide con el catálogo",
  duplicate_game: "Juego repetido: se conserva la puntuación más alta",
};

const day = new Intl.DateTimeFormat("es-ES", { dateStyle: "medium", timeZone: "UTC" });
const dateTime = new Intl.DateTimeFormat("es-ES", { dateStyle: "short", timeStyle: "short" });

function isoDay(date: Date): string {
  return date.toISOString().slice(0, 10);
}

/** The next calendar month: the range an operator usually prepares. */
function nextMonth(now: Date): { from: string; to: string } {
  const from = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth() + 1, 1));
  const to = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth() + 2, 0));
  return { from: isoDay(from), to: isoDay(to) };
}

function rangeError(from: string, to: string): string | null {
  if (!from || !to) return "Indica las dos fechas.";
  const days = (Date.parse(to) - Date.parse(from)) / 86_400_000;
  if (Number.isNaN(days) || days < 0) return "La fecha final no puede ser anterior a la inicial.";
  if (days >= MAX_RANGE_DAYS) return "Un periodo abarca como máximo 92 días.";
  return null;
}

function formatDay(value: string): string {
  return day.format(new Date(`${value}T00:00:00Z`));
}

function period(list: { from: string; to: string }): string {
  return `${formatDay(list.from)} – ${formatDay(list.to)}`;
}

/** The operator's choice for one entry: the automatic match, another game, or leaving it out. */
type Choice = { kind: "match" } | { kind: "game"; gameId: string; title: string } | { kind: "exclude" };

function failureMessage(error: AdministrationError): { tone: "warning" | "danger"; text: string } {
  switch (error.code) {
    case "EDITORIAL_ATTENTION_FILE_INVALID":
      return {
        tone: "warning",
        text: `El fichero no es válido${error.pointer ? ` (${error.pointer})` : ""}. Corrígelo o pide al modelo una respuesta nueva; no se ha guardado nada.`,
      };
    case "EDITORIAL_ATTENTION_RANGE_CONFLICT":
      return { tone: "warning", text: "Otra lista cubre parte de ese periodo. Elimínala antes de cargar esta; no se ha guardado nada." };
    case "EDITORIAL_ATTENTION_LIST_NOT_FOUND":
      return { tone: "warning", text: "Esa lista ya no existe. La relación de listas se ha actualizado." };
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
  const message = error instanceof AdministrationError ? failureMessage(error)
    : { tone: "danger" as const, text: "No se pudo completar la operación." };
  return <p className={`notice notice-${message.tone}`} role="alert">{message.text}</p>;
}

function CopyPrompt({ prompt, disabled = false }: {
  prompt: string; disabled?: boolean;
}) {
  const [copied, setCopied] = useState<"done" | "failed" | null>(null);
  async function copy() {
    try {
      await navigator.clipboard.writeText(prompt);
      setCopied("done");
    } catch {
      setCopied("failed");
    }
  }

  return <div className="admin-control-actions">
      <button className="button button-primary" type="button" disabled={disabled}
        onClick={() => { void copy(); }}>Copiar prompt</button>
      <p className="admin-quiet" role="status">
        {copied === "done" ? "Prompt copiado." : copied === "failed" ? "No se pudo copiar: selecciona el texto y cópialo a mano." : ""}
      </p>
    </div>;
}

function PromptSection({ version, template, now, annual }: {
  version: string; template: string; now: Date; annual?: AnnualWindow;
}) {
  const initial = nextMonth(now);
  const [from, setFrom] = useState(initial.from);
  const [to, setTo] = useState(initial.to);
  const error = annual ? null : rangeError(from, to);
  const prompt = template.replaceAll("{{FROM}}", annual?.from ?? from).replaceAll("{{TO}}", annual?.to ?? to);
  const id = useId();
  const errorId = `${id}-error`;
  const Heading = annual ? "h3" : "h2";

  return <section className="admin-section" aria-labelledby={`${id}-title`}>
    <Heading id={`${id}-title`}>Prompt para el modelo</Heading>
    <p className="admin-lead">
      {annual ? "Copia el prompt anual y pégalo en un modelo con búsqueda web. " : "Elige el periodo, copia el prompt y pégalo en un modelo con búsqueda web. "}El modelo entrega un
      fichero JSON descargable, que se carga abajo. Versión del prompt: <span className="admin-code">{version}</span>.
    </p>
    {!annual && <div className="admin-request-fields">
      <div className="admin-field">
        <label htmlFor={`${id}-from`}>Desde</label>
        <input id={`${id}-from`} type="date" value={from} aria-invalid={error ? true : undefined}
          aria-describedby={error ? errorId : undefined}
          onChange={(event) => { setFrom(event.target.value); }} />
      </div>
      <div className="admin-field">
        <label htmlFor={`${id}-to`}>Hasta</label>
        <input id={`${id}-to`} type="date" value={to} aria-invalid={error ? true : undefined}
          aria-describedby={error ? errorId : undefined}
          onChange={(event) => { setTo(event.target.value); }} />
      </div>
    </div>}
    {error ? <p className="admin-field-error" id={errorId}>{error}</p> : null}
    <div className="admin-field">
      <label htmlFor={`${id}-prompt`}>Prompt</label>
      <textarea id={`${id}-prompt`} className="admin-prompt" readOnly rows={14} value={prompt} />
    </div>
    <CopyPrompt key={prompt} prompt={prompt} disabled={error !== null} />
  </section>;
}

function GamePicker({ rank, onPick, onCancel }: {
  rank: number;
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

  return <div className="admin-confirm" role="group" aria-label={`Elegir juego para la entrada ${rank}`}>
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

function PreviewTable({ preview, choices, onChoose, annual }: {
  preview: EditorialAttentionPreview;
  choices: Record<number, Choice>;
  onChoose: (rank: number, choice: Choice) => void;
  annual: boolean;
}) {
  const [picking, setPicking] = useState<number | null>(null);

  function chosen(entry: EditorialAttentionPreviewEntry): string {
    const choice = choices[entry.rank] ?? { kind: "match" };
    if (choice.kind === "exclude") return "Excluida";
    if (choice.kind === "game") return `${choice.title} (elegido a mano)`;
    if (!entry.match) return "Se excluirá";
    return `${entry.match.title} (${entry.match.matchedBy === "igdb_slug" ? "por IGDB" : "por título"})`;
  }

  return <>
    <div className="admin-table-scroll" role="region" aria-label="Entradas del fichero" tabIndex={0}>
      <table className="admin-table">
        <caption>{preview.entries.length} entradas para {period(preview)}</caption>
        <thead>
          <tr>
            <th scope="col">Puesto</th>
            <th scope="col">Título del fichero</th>
            <th scope="col">Puntuación</th>
            <th scope="col">Juego del catálogo</th>
            <th scope="col">Fecha en el periodo</th>
            <th scope="col">Avisos y acciones</th>
          </tr>
        </thead>
        <tbody>
          {preview.entries.map((entry) => {
            const choice = choices[entry.rank] ?? { kind: "match" };
            return <tr key={entry.rank}>
              <td>{entry.rank}</td>
              <td>{entry.title}{entry.releaseDate ? <><br /><span className="admin-quiet">Fichero: {formatDay(entry.releaseDate)}</span></> : null}</td>
              <td>{entry.score}</td>
              <td>{chosen(entry)}</td>
              <td>{choice.kind === "match" && entry.match?.releaseInRange ? formatDay(entry.match.releaseInRange) : "—"}</td>
              <td>
                {choice.kind === "match" && entry.warnings.length > 0 ? <ul className="admin-warning">
                  {entry.warnings.map((warning) => <li key={warning}>{annual && warning === "no_release_in_range"
                    ? "Sin lanzamiento pendiente en el catálogo para este año: se excluirá"
                    : WARNINGS[warning]}</li>)}
                </ul> : null}
                <div className="admin-control-actions">
                  <button className="button" type="button" onClick={() => setPicking(entry.rank)}>Elegir juego</button>
                  {choice.kind === "exclude" || choice.kind === "game"
                    ? <button className="button" type="button" onClick={() => onChoose(entry.rank, { kind: "match" })}>Deshacer</button>
                    : <button className="button" type="button" onClick={() => onChoose(entry.rank, { kind: "exclude" })}>Excluir</button>}
                </div>
                {picking === entry.rank ? <GamePicker rank={entry.rank} onCancel={() => setPicking(null)}
                  onPick={(game) => { onChoose(entry.rank, { kind: "game", ...game }); setPicking(null); }} /> : null}
              </td>
            </tr>;
          })}
        </tbody>
      </table>
    </div>
  </>;
}

function assignments(choices: Record<number, Choice>): EditorialAttentionAssignment[] {
  return Object.entries(choices).flatMap(([rank, choice]): EditorialAttentionAssignment[] =>
    choice.kind === "game" ? [{ rank: Number(rank), gameId: choice.gameId }]
      : choice.kind === "exclude" ? [{ rank: Number(rank) }] : []);
}

function LoadSection({ csrfToken, annual }: { csrfToken: string; annual?: AnnualWindow }) {
  const queryClient = useQueryClient();
  const id = useId();
  const [content, setContent] = useState("");
  const [choices, setChoices] = useState<Record<number, Choice>>({});
  const feedback = useRef<HTMLDivElement>(null);
  const preview = useMutation<EditorialAttentionPreview, AdministrationError, string>({
    mutationFn: (text) => previewEditorialAttention(text, csrfToken),
    onSuccess: () => setChoices({}),
  });
  const load = useMutation({
    mutationFn: () => loadEditorialAttention(content, assignments(choices), csrfToken),
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: EDITORIAL_ATTENTION_KEY });
      void queryClient.invalidateQueries({ queryKey: nextYearHighlightsQueryOptions.queryKey });
      void queryClient.invalidateQueries({ queryKey: ["featured-releases"] });
      feedback.current?.focus();
    },
    onSuccess: () => { preview.reset(); setContent(""); setChoices({}); },
  });

  function readFile(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    if (!file) return;
    void file.text().then((text) => { setContent(text); preview.reset(); load.reset(); });
  }

  const current = preview.data;
  const wrongSection = current !== undefined && (annual
    ? current.from !== annual.from || current.to !== annual.to
    : rangeError(current.from, current.to) !== null);
  const Heading = annual ? "h3" : "h2";
  return <section className="admin-section" aria-labelledby={`${id}-title`}>
    <Heading id={`${id}-title`}>Cargar lista</Heading>
    <p className="admin-lead">
      Elige el fichero JSON que entrega el modelo, o pega su respuesta si no pudo crearlo. La previsualización empareja cada juego con el
      catálogo sin guardar nada; después puedes corregir las entradas y cargar la lista. Cargar el
      mismo periodo otra vez sustituye su lista entera.
    </p>
    <div className="admin-field">
      <label htmlFor={`${id}-file`}>Fichero</label>
      <input id={`${id}-file`} type="file" accept=".json,.txt,application/json,text/plain" onChange={readFile} />
    </div>
    <div className="admin-field">
      <label htmlFor={`${id}-content`}>Respuesta del modelo</label>
      <textarea id={`${id}-content`} className="admin-prompt" rows={8} value={content}
        onChange={(event) => { setContent(event.target.value); preview.reset(); load.reset(); }} />
    </div>
    <div className="admin-control-actions">
      <button className="button" type="button" disabled={content.trim().length === 0 || preview.isPending}
        onClick={() => { load.reset(); preview.mutate(content); }}>
        {preview.isPending ? "Previsualizando…" : "Previsualizar"}
      </button>
    </div>
    {preview.isError ? <Failure error={preview.error} /> : null}
    {wrongSection ? <p className="notice notice-warning" role="alert">
      {annual ? "Usa el JSON del año indicado en esta sección." : "Carga el JSON de un año completo en Más esperados."}
    </p> : current ? <>
      <p className="admin-lead">
        Periodo {period(current)} · prompt <span className="admin-code">{current.promptVersion}</span>
        {current.model ? <> · modelo {current.model}</> : null}
      </p>
      {current.conflict ? <p className="notice notice-warning" role="status">
        La lista del {period(current.conflict)} se solapa con este periodo. Elimínala antes de cargar esta.
      </p> : current.replaces ? <p className="notice" role="status">
        Sustituirá la lista cargada para este periodo ({current.replaces.entryCount} entradas).
      </p> : null}
      <PreviewTable preview={current} choices={choices} annual={annual !== undefined}
        onChoose={(rank, choice) => setChoices((previous) => ({ ...previous, [rank]: choice }))} />
      <div className="admin-control-actions">
        <button className="button button-primary" type="button"
          disabled={current.conflict !== undefined || load.isPending} onClick={() => load.mutate()}>
          {load.isPending ? "Cargando…" : "Cargar lista"}
        </button>
      </div>
    </> : null}
    <div className="admin-request-feedback" ref={feedback} tabIndex={-1}>
      {load.isError ? <Failure error={load.error} />
        : load.isSuccess ? <p className="notice" role="status">
          Lista del {period(load.data.list)} cargada con {load.data.list.entryCount} juegos. {annual ? "Ya aporta interés en Más esperados." : "Ya ordena Destacados y Explorar."}
        </p> : null}
    </div>
  </section>;
}

function ListDetail({ listId }: { listId: string }) {
  const detail = useQuery({
    queryKey: [...EDITORIAL_ATTENTION_KEY, "list", listId],
    queryFn: ({ signal }) => getEditorialAttentionList(listId, signal),
  });
  if (detail.isPending) return <p className="admin-quiet" role="status">Cargando entradas…</p>;
  if (detail.isError) return <Failure error={detail.error} />;
  return <ol className="admin-facts">
    {detail.data.entries.map((entry) => <li key={entry.gameId}>
      <strong>{entry.score}</strong> · {entry.title}
      {entry.fileTitle !== entry.title ? <span className="admin-quiet"> (fichero: {entry.fileTitle})</span> : null}
      {entry.rationale ? <><br /><span className="admin-quiet">{entry.rationale}</span></> : null}
    </li>)}
  </ol>;
}

function LoadedLists({ lists, csrfToken, annual = false }: { lists: EditorialAttentionListSummary[]; csrfToken: string; annual?: boolean }) {
  const id = useId();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState<string | null>(null);
  const [confirming, setConfirming] = useState<string | null>(null);
  const remove = useMutation({
    mutationFn: (listId: string) => deleteEditorialAttentionList(listId, csrfToken),
    onSettled: () => {
      setConfirming(null);
      void queryClient.invalidateQueries({ queryKey: EDITORIAL_ATTENTION_KEY });
      void queryClient.invalidateQueries({ queryKey: nextYearHighlightsQueryOptions.queryKey });
      void queryClient.invalidateQueries({ queryKey: ["featured-releases"] });
    },
  });

  const Heading = annual ? "h3" : "h2";
  const ListHeading = annual ? "h4" : "h3";
  return <section className="admin-section" aria-labelledby={`${id}-title`}>
    <Heading id={`${id}-title`}>Listas cargadas</Heading>
    <p className="admin-lead">
      {annual ? "La lista anual determina qué juegos pueden entrar en Más esperados. Las fechas y la disponibilidad vienen del catálogo." : <>En Destacados, los juegos con nota del periodo van primero. Las plazas restantes se cubren con el interés de IGDB.
      Explorar, el calendario y Próximos destacados combinan ambas señales según el peso editorial de Ajustes.</>}
    </p>
    {remove.isError ? <Failure error={remove.error} /> : null}
    {lists.length === 0 ? <p className="admin-quiet">Todavía no hay listas cargadas.</p>
      : <ul className="admin-runs">
        {lists.map((list) => <li key={list.listId} className="admin-run">
          <div className="admin-run-head">
            <ListHeading>{period(list)}</ListHeading>
            <p className="admin-run-time">Cargada {dateTime.format(new Date(list.loadedAt))}</p>
          </div>
          <p>{list.entryCount} juegos · prompt <span className="admin-code">{list.promptVersion}</span>{list.model ? <> · {list.model}</> : null}</p>
          <div className="admin-control-actions">
            <button className="button" type="button" aria-expanded={open === list.listId}
              onClick={() => setOpen(open === list.listId ? null : list.listId)}>
              {open === list.listId ? "Ocultar juegos" : "Ver juegos"}
            </button>
            <button className="button button-danger" type="button" onClick={() => setConfirming(list.listId)}>Eliminar</button>
          </div>
          {confirming === list.listId ? <div className="admin-confirm" role="group" aria-label={`Eliminar la lista del ${period(list)}`}>
            <p>¿Eliminar la lista del {period(list)}? {annual
              ? "Más esperados dejará de aplicar estos puntos de interés."
              : "Su periodo se ordenará solo con las señales de IGDB."}</p>
            <div className="admin-confirm-actions">
              <button className="button" type="button" autoFocus onClick={() => setConfirming(null)}>Conservar lista</button>
              <button className="button button-danger" type="button" disabled={remove.isPending}
                onClick={() => remove.mutate(list.listId)}>Sí, eliminar</button>
            </div>
          </div> : null}
          {open === list.listId ? <ListDetail listId={list.listId} /> : null}
        </li>)}
      </ul>}
  </section>;
}

/**
 * Interés editorial: the prompt an operator gives a language model, the preview and load of its
 * answer, and the loaded lists. The server validates, matches and stores.
 */
export function EditorialAttention({ csrfToken, now, section }: {
  csrfToken: string; now: Date; section: "interes" | "anual";
}) {
  const annualTitle = useId();
  const overview = useQuery({
    queryKey: EDITORIAL_ATTENTION_KEY,
    queryFn: ({ signal }) => getEditorialAttention(signal),
    staleTime: 0,
  });
  if (overview.isPending) return <p className="result-count" role="status">Cargando el interés editorial…</p>;
  if (overview.isError) return <div className="notice notice-danger" role="alert">
    <p>No se pudo leer el interés editorial.</p>
    <button className="button button-danger" type="button" onClick={() => { void overview.refetch(); }}>Reintentar</button>
  </div>;
  if (section === "interes") return <>
    <PromptSection version={overview.data.prompt.version} template={overview.data.prompt.template} now={now} />
    <LoadSection csrfToken={csrfToken} />
    <LoadedLists lists={overview.data.lists} csrfToken={csrfToken} />
  </>;
  const annual = overview.data.annual;
  if (!annual) return <p className="notice notice-info" role="status">La edición de Más esperados todavía no está disponible.</p>;
  return <section className="admin-section" aria-labelledby={annualTitle}>
    <h2 id={annualTitle}>Más esperados de {annual.window.from.slice(0, 4)}</h2>
    <p className="admin-lead">Eleva el interés editorial de hasta 25 juegos pendientes de lanzamiento.</p>
    <PromptSection {...annual.prompt} now={now} annual={annual.window} />
    <LoadSection csrfToken={csrfToken} annual={annual.window} />
    <LoadedLists lists={annual.lists} csrfToken={csrfToken} annual />
  </section>;
}
