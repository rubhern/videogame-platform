import { useMutation, useQuery, useQueryClient, type QueryClient } from "@tanstack/react-query";
import { useId, useRef, useState, type ChangeEvent } from "react";

import {
  ADMINISTRATION_KEY,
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
  type EditorialAttentionSection,
  type EditorialAttentionWarning,
} from "./administration-api";
import { CopyPrompt } from "./copy-prompt";
import { GamePicker } from "./game-picker";
import { GamePanel } from "./spanish-origin";

/** The longest range one list may cover, as the server enforces it. */
const MAX_RANGE_DAYS = 92;
/** One year's list and the section of the site it belongs to; without it, a list covers a period. */
type AnnualList = { from: string; to: string; section: EditorialAttentionSection };

const ANNUAL_COPY: Record<EditorialAttentionSection, {
  title: string; lead: string; use: string; loaded: string; removal: string;
}> = {
  general: {
    title: "Lo mejor del año",
    lead: "Elige hasta 25 juegos por año. La lista del año actual se usa en Destacados y la del próximo en Más esperados.",
    use: "Solo los juegos de la lista con un lanzamiento válido pueden aparecer en la selección anual. Sin lista, se usa el interés de IGDB.",
    loaded: "Se ha actualizado la selección anual.",
    removal: "La selección de ese año volverá a usar solo el interés de IGDB.",
  },
  spanish: {
    title: "Españoles del año",
    lead: "Elige hasta 25 videojuegos españoles por año, puntuados entre ellos. La lista solo ordena la sección Videojuegos españoles: sus juegos van primero y los demás siguen por el interés de IGDB. Ninguno queda fuera por no estar en ella.",
    use: "Si un año no tiene lista propia, la sección usa las notas de Lo mejor del año. Un juego que no conste como español no cuenta hasta que se clasifique.",
    loaded: "Ya ordena la sección Videojuegos españoles.",
    removal: "La sección Videojuegos españoles volverá a ordenar ese año con las notas de Lo mejor del año, si existen, y el interés de IGDB.",
  },
};

const WARNINGS: Record<EditorialAttentionWarning, string> = {
  unmatched: "Sin coincidencia en el catálogo",
  ambiguous_title: "Varios juegos con ese título",
  no_release_in_range: "Sin lanzamiento en el periodo: no cuenta",
  release_date_differs: "La fecha del fichero no coincide con el catálogo",
  duplicate_game: "Juego repetido: se conserva la puntuación más alta",
  not_spanish: "No consta como español: no contará hasta que se clasifique",
  outranks_annual_game: "Supera a un juego de la lista anual, que irá siempre delante: corrige la nota o actualiza la lista anual",
  contradicts_annual_order: "Supera a un juego español que va por delante en Lo mejor del año: revisa la nota o actualiza esa lista",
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

/** A list can move games in every public view, so nothing public stays cached. */
function refresh(client: QueryClient) {
  void client.invalidateQueries({ queryKey: EDITORIAL_ATTENTION_KEY });
  void client.invalidateQueries({ predicate: ({ queryKey }) => queryKey[0] !== ADMINISTRATION_KEY[0], refetchType: "none" });
}

/** The operator's choice for one entry: the automatic match, another game, or leaving it out. */
type Choice = { kind: "match" } | { kind: "game"; gameId: string; title: string } | { kind: "exclude" };

function failureMessage(error: AdministrationError): { tone: "warning" | "danger"; text: string } {
  switch (error.code) {
    case "EDITORIAL_ATTENTION_FILE_INVALID":
      if (error.pointer === "/content/generator/prompt") {
        return { tone: "warning", text: "El fichero no se pidió con el prompt de esta pestaña. Cárgalo en la suya o pide uno con este prompt; no se ha guardado nada." };
      }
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

function PromptSection({ version, template, now, annual }: {
  version: string; template: string; now: Date; annual?: AnnualList;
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

function PreviewTable({ preview, choices, onChoose, onReview, annual }: {
  preview: EditorialAttentionPreview;
  choices: Record<number, Choice>;
  onChoose: (rank: number, choice: Choice) => void;
  onReview: (gameId: string) => void;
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
            const unclassified = choice.kind === "match" && entry.warnings.includes("not_spanish") ? entry.match : undefined;
            return <tr key={entry.rank}>
              <td>{entry.rank}</td>
              <td>{entry.title}{entry.releaseDate ? <><br /><span className="admin-quiet">Fichero: {formatDay(entry.releaseDate)}</span></> : null}</td>
              <td>{entry.score}</td>
              <td>{chosen(entry)}</td>
              <td>{choice.kind === "match" && entry.match?.releaseInRange ? formatDay(entry.match.releaseInRange) : "—"}</td>
              <td>
                {choice.kind === "match" && entry.warnings.length > 0 ? <ul className="admin-warning">
                  {entry.warnings.map((warning) => <li key={warning}>{annual && warning === "no_release_in_range"
                    ? "Sin primer lanzamiento en el catálogo para este año. Se excluirá."
                    : WARNINGS[warning]}</li>)}
                </ul> : null}
                <div className="admin-control-actions">
                  {unclassified ? <button className="button" type="button" onClick={() => onReview(unclassified.gameId)}>
                    Revisar origen <span className="sr-only">de {unclassified.title}</span>
                  </button> : null}
                  <button className="button" type="button" onClick={() => setPicking(entry.rank)}>Elegir juego</button>
                  {choice.kind === "exclude" || choice.kind === "game"
                    ? <button className="button" type="button" onClick={() => onChoose(entry.rank, { kind: "match" })}>Deshacer</button>
                    : <button className="button" type="button" onClick={() => onChoose(entry.rank, { kind: "exclude" })}>Excluir</button>}
                </div>
                {picking === entry.rank ? <GamePicker label={`Elegir juego para la entrada ${entry.rank}`} onCancel={() => setPicking(null)}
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

function LoadSection({ csrfToken, annual }: { csrfToken: string; annual?: AnnualList }) {
  const queryClient = useQueryClient();
  const id = useId();
  const [content, setContent] = useState("");
  const [choices, setChoices] = useState<Record<number, Choice>>({});
  const [reviewing, setReviewing] = useState<string | null>(null);
  const section = annual?.section ?? "general";
  const feedback = useRef<HTMLDivElement>(null);
  const preview = useMutation<EditorialAttentionPreview, AdministrationError, string>({
    mutationFn: (text) => previewEditorialAttention(section, text, csrfToken),
    onSuccess: () => { setChoices({}); setReviewing(null); },
  });
  const load = useMutation({
    mutationFn: () => loadEditorialAttention(section, content, assignments(choices), csrfToken),
    onSettled: () => {
      refresh(queryClient);
      feedback.current?.focus();
    },
    onSuccess: () => { preview.reset(); setContent(""); setChoices({}); setReviewing(null); },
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
  const handPicked = new Set(Object.values(choices).flatMap((choice) => choice.kind === "game" ? [choice.gameId] : []));
  const missing = (current?.missingAnnualGames ?? []).filter((game) => !handPicked.has(game.gameId));
  const outsiders = section === "spanish" ? load.data?.entries.filter((entry) => !entry.spanish).length ?? 0 : 0;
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
      {annual ? "El fichero debe cubrir todo el año seleccionado." : "Carga el JSON de un año completo en Lo mejor del año."}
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
      {missing.length > 0 ? <div className="notice notice-warning" role="status">
        <p>Faltan juegos españoles que están en Lo mejor del año. Si cargas la lista así, quedarán por detrás de todos los de esta:</p>
        <ul>{missing.map((game) => <li key={game.gameId}>{game.title} ({game.score} en Lo mejor del año)</li>)}</ul>
      </div> : null}
      <PreviewTable preview={current} choices={choices} annual={annual !== undefined} onReview={setReviewing}
        onChoose={(rank, choice) => setChoices((previous) => ({ ...previous, [rank]: choice }))} />
      {reviewing === null ? null
        : <GamePanel csrfToken={csrfToken} gameId={reviewing} key={reviewing} onClose={() => setReviewing(null)} />}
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
          Lista del {period(load.data.list)} cargada con {load.data.list.entryCount} juegos. {annual ? ANNUAL_COPY[section].loaded : "Ya ordena Destacados y Explorar."}
          {outsiders > 0 ? ` ${outsiders === 1 ? "Un juego no consta" : `${outsiders} juegos no constan`} como español${outsiders === 1 ? "" : "es"} y todavía no cuenta${outsiders === 1 ? "" : "n"}.` : ""}
        </p> : null}
    </div>
  </section>;
}

function ListDetail({ listId, csrfToken, spanish }: { listId: string; csrfToken: string; spanish: boolean }) {
  const [reviewing, setReviewing] = useState<string | null>(null);
  const detail = useQuery({
    queryKey: [...EDITORIAL_ATTENTION_KEY, "list", listId],
    queryFn: ({ signal }) => getEditorialAttentionList(listId, signal),
  });
  if (detail.isPending) return <p className="admin-quiet" role="status">Cargando entradas…</p>;
  if (detail.isError) return <Failure error={detail.error} />;
  return <>
    <ol className="admin-facts">
      {detail.data.entries.map((entry) => <li key={entry.gameId}>
        <strong>{entry.score}</strong> · {entry.title}
        {entry.fileTitle !== entry.title ? <span className="admin-quiet"> (fichero: {entry.fileTitle})</span> : null}
        {entry.rationale ? <><br /><span className="admin-quiet">{entry.rationale}</span></> : null}
        {spanish && !entry.spanish ? <div className="admin-control-actions">
          <span className="admin-warning">No consta como español: no cuenta</span>
          <button className="button" type="button" onClick={() => setReviewing(entry.gameId)}>
            Revisar origen <span className="sr-only">de {entry.title}</span>
          </button>
        </div> : null}
      </li>)}
    </ol>
    {reviewing === null ? null
      : <GamePanel csrfToken={csrfToken} gameId={reviewing} key={reviewing} onClose={() => setReviewing(null)} />}
  </>;
}

function LoadedLists({ lists, csrfToken, annual }: {
  lists: EditorialAttentionListSummary[]; csrfToken: string; annual?: EditorialAttentionSection;
}) {
  const id = useId();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState<string | null>(null);
  const [confirming, setConfirming] = useState<string | null>(null);
  const remove = useMutation({
    mutationFn: (listId: string) => deleteEditorialAttentionList(listId, csrfToken),
    onSettled: () => {
      setConfirming(null);
      refresh(queryClient);
    },
  });

  const Heading = annual ? "h3" : "h2";
  const ListHeading = annual ? "h4" : "h3";
  return <section className="admin-section" aria-labelledby={`${id}-title`}>
    <Heading id={`${id}-title`}>Listas cargadas</Heading>
    <p className="admin-lead">
      {annual ? ANNUAL_COPY[annual].use : <>En Destacados de la semana y del mes, los juegos con nota del periodo van primero. Las plazas restantes se cubren con el interés de IGDB.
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
              ? ANNUAL_COPY[annual].removal
              : "Su periodo se ordenará solo con las señales de IGDB."}</p>
            <div className="admin-confirm-actions">
              <button className="button" type="button" autoFocus onClick={() => setConfirming(null)}>Conservar lista</button>
              <button className="button button-danger" type="button" disabled={remove.isPending}
                onClick={() => remove.mutate(list.listId)}>Sí, eliminar</button>
            </div>
          </div> : null}
          {open === list.listId ? <ListDetail csrfToken={csrfToken} listId={list.listId} spanish={annual === "spanish"} /> : null}
        </li>)}
      </ul>}
  </section>;
}

/**
 * Interés editorial: the prompt an operator gives a language model, the preview and load of its
 * answer, and the loaded lists. The server validates, matches and stores.
 */
export function EditorialAttention({ csrfToken, now, section }: {
  csrfToken: string; now: Date; section: "interes" | "anual" | "espanoles-anual";
}) {
  const annualTitle = useId();
  const yearId = useId();
  const [year, setYear] = useState<number>();
  const overview = useQuery({
    queryKey: year === undefined ? EDITORIAL_ATTENTION_KEY : [...EDITORIAL_ATTENTION_KEY, "year", year],
    queryFn: ({ signal }) => getEditorialAttention(signal, year),
    staleTime: 0,
  });
  const notice = overview.isPending ? <p className="result-count" role="status">Cargando el interés editorial…</p>
    : overview.isError ? <div className="notice notice-danger" role="alert">
    <p>No se pudo leer el interés editorial.</p>
    <button className="button button-danger" type="button" onClick={() => { void overview.refetch(); }}>Reintentar</button>
  </div> : null;
  if (section === "interes") {
    if (!overview.isSuccess) return notice;
    return <>
      <PromptSection version={overview.data.prompt.version} template={overview.data.prompt.template} now={now} />
      <LoadSection csrfToken={csrfToken} />
      <LoadedLists lists={overview.data.lists} csrfToken={csrfToken} />
    </>;
  }
  const scope: EditorialAttentionSection = section === "anual" ? "general" : "spanish";
  const annual = scope === "general" ? overview.data?.annual : overview.data?.spanish;
  const list = annual && { ...annual.window, section: scope };
  const copy = ANNUAL_COPY[scope];
  const selected = year ?? (annual && Number(annual.window.from.slice(0, 4)));
  return <section className="admin-section" aria-labelledby={annualTitle}>
    <h2 id={annualTitle}>{copy.title}</h2>
    <p className="admin-lead">{copy.lead}</p>
    {selected !== undefined && <form className="admin-request-fields" onSubmit={(event) => {
      event.preventDefault();
      setYear(Number(new FormData(event.currentTarget).get("year")));
    }}>
      <div className="admin-field">
        <label htmlFor={yearId}>Año de la lista</label>
        <input id={yearId} name="year" type="number" min={1} max={9999} required defaultValue={selected} />
      </div>
      <button className="button" type="submit">Ver año</button>
    </form>}
    {notice ?? (annual && list ? <div className="admin-section" key={annual.window.from}>
      <p className="admin-lead" role="status">Lista de {selected}</p>
      <PromptSection {...annual.prompt} now={now} annual={list} />
      <LoadSection csrfToken={csrfToken} annual={list} />
      <LoadedLists lists={annual.lists} csrfToken={csrfToken} annual={scope} />
    </div> : <p className="notice notice-info" role="status">La lista anual todavía no está disponible.</p>)}
  </section>;
}
