import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useId, useRef, useState, type FormEvent } from "react";
import { Link } from "react-router-dom";

import { reviewReasons, type ReviewReason } from "../reviews/reviews-api";
import { AdministrationError } from "./administration-api";
import {
  decideReview, getReviewHeldTerms, listModeratedReviews, replaceReviewHeldTerms, REVIEW_MODERATION_KEY, REVIEW_TERMS_KEY,
  type ModeratedReview, type ReviewDecision, type ReviewHeldTerms, type ReviewModerationView,
} from "./review-moderation-api";

const number = new Intl.NumberFormat("es-ES", { useGrouping: "always" });
const moment = new Intl.DateTimeFormat("es-ES", { dateStyle: "medium", timeStyle: "short", timeZone: "Europe/Madrid" });

const VIEWS: { value: ReviewModerationView; label: string }[] = [
  { value: "attention", label: "Por revisar" },
  { value: "published", label: "Publicadas" },
  { value: "withdrawn", label: "Rechazadas y ocultas" },
];

const EMPTY: Record<ReviewModerationView, string> = {
  attention: "No hay nada por revisar.",
  published: "Todavía no hay reseñas publicadas.",
  withdrawn: "No hay reseñas rechazadas ni ocultas.",
};

const HOLDS: Record<ModeratedReview["holdReasons"][number], string> = {
  new_author: "es de una persona con menos de dos reseñas aprobadas",
  link: "contiene un enlace",
  email: "contiene un correo",
  phone: "contiene un teléfono",
  held_term: "contiene una palabra de tu lista",
  hidden: "corrige una reseña oculta",
};

const STATUS: Record<ModeratedReview["status"], string> = {
  published: "Publicada", pending: "Por revisar", rejected: "Rechazada", hidden: "Oculta",
};

type Action = ReviewDecision["action"];
const ACTIONS: Record<Action, { label: string; done: string }> = {
  approve: { label: "Aprobar", done: "aprobada" },
  reject: { label: "Rechazar", done: "rechazada" },
  hide: { label: "Ocultar", done: "oculta" },
  restore: { label: "Volver a mostrar", done: "visible de nuevo" },
  dismiss_reports: { label: "Descartar denuncias", done: "sin denuncias pendientes" },
};

/** Exactly the decisions the review's state admits; the server refuses any other. */
function availableActions(review: ModeratedReview): Action[] {
  return [
    ...(review.status === "pending" ? ["approve", "reject"] as const : []),
    ...(review.hidden ? ["restore"] as const : review.publishedText ? ["hide"] as const : []),
    ...(review.openReports.length > 0 ? ["dismiss_reports"] as const : []),
  ];
}

function failureText(error: Error): string {
  if (error instanceof AdministrationError) {
    switch (error.code) {
      case "REVIEW_WRITE_CONFLICT": return "La reseña ha cambiado desde que la leíste. Léela de nuevo antes de decidir.";
      case "REVIEW_NOT_FOUND": return "Su autor ya la ha eliminado.";
      case "REVIEW_DECISION_INVALID": return "Esta decisión ya no se puede aplicar. No ha cambiado nada.";
      case "REVIEW_HELD_TERMS_INVALID": return "Revisa la lista: cada palabra o expresión necesita entre 2 y 60 letras o números, y caben 300.";
      case "REVIEW_HELD_TERMS_CONFLICT": return "La lista ha cambiado en otra sesión. Carga la guardada antes de seguir.";
      case "CSRF_VALIDATION_FAILED": return "La comprobación de seguridad caducó. Recarga la página e inténtalo de nuevo; no ha cambiado nada.";
      case "ACCESS_DENIED": return "Tu cuenta ya no tiene el rol de operador del catálogo.";
      case "AUTHENTICATION_REQUIRED": return "Tu sesión ha caducado. Vuelve a iniciar sesión.";
    }
    if (error.correlationId) return `No se pudo guardar. Referencia para soporte: ${error.correlationId}.`;
  }
  return "No se pudo confirmar el cambio. Actualiza la lista antes de repetirlo.";
}

function Text({ title, version }: { title: string; version: { text: string; containsSpoilers: boolean } }) {
  return <div className="admin-block">
    <h4>{title}{version.containsSpoilers ? " · marcado con spoilers" : ""}</h4>
    <p className="admin-review-text">{version.text}</p>
  </div>;
}

function Review({ review, csrfToken, onDecided }: {
  review: ModeratedReview; csrfToken: string; onDecided: (message: string) => void;
}) {
  const client = useQueryClient();
  const id = useId();
  // Withdrawing a text needs its reason first; every other decision is one press.
  const [withdrawing, setWithdrawing] = useState<"reject" | "hide" | null>(null);
  const [reason, setReason] = useState<ReviewReason | "">("");
  const [note, setNote] = useState("");
  const decide = useMutation({
    mutationFn: (decision: ReviewDecision) => decideReview(review, decision, csrfToken),
    onSuccess: (_, decision) => {
      onDecided(`Reseña de ${review.game.title}: ${ACTIONS[decision.action].done}.`);
      void client.invalidateQueries({ queryKey: REVIEW_MODERATION_KEY });
      void client.invalidateQueries({ queryKey: ["game-reviews", review.game.gameId] });
    },
    onError: (error) => {
      if (error instanceof AdministrationError && (error.code === "REVIEW_WRITE_CONFLICT" || error.code === "REVIEW_NOT_FOUND")) {
        void client.invalidateQueries({ queryKey: REVIEW_MODERATION_KEY });
      }
    },
  });

  function withdraw(event: FormEvent) {
    event.preventDefault();
    if (withdrawing === null || reason === "" || decide.isPending) return;
    decide.mutate({ action: withdrawing, reason, ...(note.trim() ? { note: note.trim() } : {}) });
  }

  const author = review.author.alias === undefined ? "autor sin alias" : `@${review.author.alias}`;
  return <li className="admin-run">
    <div className="admin-run-head">
      <h3><Link className="text-link" to={`/games/${review.game.gameId}/${review.game.slug}`}>{review.game.title}</Link> · {author}</h3>
      <p className="admin-quiet">{STATUS[review.status]} · {moment.format(new Date(review.updatedAt))}</p>
    </div>
    {review.holdReasons.length > 0 ? <p className="admin-warning">
      Espera porque {review.holdReasons.map((hold) => HOLDS[hold]).join(" y ")}.
    </p> : null}
    {review.openReports.length > 0 ? <div className="admin-block">
      <h4>{review.openReports.length === 1 ? "1 denuncia" : `${review.openReports.length} denuncias`}</h4>
      <ul className="admin-review-reports">
        {review.openReports.map((report, index) => <li key={`${report.reportedAt}-${index}`}>
          <strong>{reviewReasons[report.reason]}</strong>{report.details ? `: ${report.details}` : ""}{" "}
          <span className="admin-quiet">{moment.format(new Date(report.reportedAt))}</span>
        </li>)}
      </ul>
    </div> : null}
    {review.draft ? <Text title={review.publishedText ? "Versión nueva" : "Texto"} version={review.draft} /> : null}
    {review.publishedText
      ? <Text title={review.hidden ? "Última versión aprobada, oculta" : review.draft ? "Versión que se ve ahora" : "Texto"} version={review.publishedText} />
      : null}
    {review.moderation ? <p className="admin-quiet">
      Último motivo: {reviewReasons[review.moderation.reason]}{review.moderation.note ? `. ${review.moderation.note}` : ""}
    </p> : null}
    {withdrawing === null ? <div className="admin-control-actions">
      {availableActions(review).map((action) => <button key={action} type="button" disabled={decide.isPending}
        className={action === "approve" ? "button button-primary" : "button"}
        onClick={() => {
          decide.reset();
          if (action === "reject" || action === "hide") setWithdrawing(action);
          else decide.mutate({ action });
        }}>
        {ACTIONS[action].label} <span className="sr-only">la reseña de {author} en {review.game.title}</span>
      </button>)}
    </div> : <form className="admin-evidence-form" onSubmit={withdraw}>
      <div className="admin-field">
        <label htmlFor={`${id}-reason`}>Motivo</label>
        <select autoFocus id={`${id}-reason`} required value={reason} onChange={(event) => setReason(event.target.value as ReviewReason)}>
          <option disabled value="">Elige un motivo</option>
          {Object.entries(reviewReasons).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </div>
      <div className="admin-field">
        <label htmlFor={`${id}-note`}>Explicación para el autor (opcional)</label>
        <textarea id={`${id}-note`} maxLength={500} rows={2} value={note} onChange={(event) => setNote(event.target.value)} />
      </div>
      <p className="admin-quiet">Las próximas reseñas de esta persona volverán a esperar tu aprobación.</p>
      <div className="admin-control-actions">
        <button className="button button-danger" type="submit" disabled={reason === "" || decide.isPending}>
          {decide.isPending ? "Guardando…" : `${ACTIONS[withdrawing].label} la reseña`}
        </button>
        <button className="button" type="button" disabled={decide.isPending} onClick={() => setWithdrawing(null)}>Cancelar</button>
      </div>
    </form>}
    {decide.error ? <p className="notice notice-warning" role="alert">{failureText(decide.error)}</p> : null}
  </li>;
}

function Queue({ csrfToken }: { csrfToken: string }) {
  const id = useId();
  const [search, setSearch] = useState<{ view: ReviewModerationView; page: number }>({ view: "attention", page: 1 });
  const [notice, setNotice] = useState("");
  const status = useRef<HTMLParagraphElement>(null);
  const query = useQuery({
    queryKey: [...REVIEW_MODERATION_KEY, search],
    queryFn: ({ signal }) => listModeratedReviews(search.view, search.page, signal),
    placeholderData: keepPreviousData, staleTime: 0,
  });

  return <section className="admin-section" aria-labelledby={`${id}-title`}>
    <h2 id={`${id}-title`}>Reseñas</h2>
    <p className="admin-lead">
      Las dos primeras reseñas de cada persona esperan tu aprobación, y también las que llevan enlaces, datos de contacto
      o palabras de tu lista. Una denuncia nunca oculta una reseña por sí sola.
    </p>
    <div className="admin-field">
      <label htmlFor={`${id}-view`}>Mostrar</label>
      <select id={`${id}-view`} value={search.view}
        onChange={(event) => { setNotice(""); setSearch({ view: event.target.value as ReviewModerationView, page: 1 }); }}>
        {VIEWS.map((view) => <option key={view.value} value={view.value}>{view.label}</option>)}
      </select>
    </div>
    <p className="admin-quiet" ref={status} role="status" tabIndex={-1}>{notice}</p>
    {query.isPending ? <p role="status">Cargando las reseñas…</p>
      : query.data === undefined ? <p className="notice notice-danger" role="alert">
        No se pudieron leer. <button className="button" type="button" onClick={() => void query.refetch()}>Reintentar</button>
      </p>
        : query.data.items.length === 0 ? <p>{EMPTY[search.view]}</p>
          : <ul className="admin-runs" role="list" aria-busy={query.isPlaceholderData}>
            {query.data.items.map((review) => <Review csrfToken={csrfToken} key={`${review.reviewId}-${review.entityTag}`}
              onDecided={(message) => { setNotice(message); status.current?.focus(); }} review={review} />)}
          </ul>}
    {query.data && (query.data.page.totalPages > 1 || search.page > 1) ? <nav aria-label="Páginas de reseñas" className="admin-control-actions">
      <button className="button" type="button" disabled={search.page <= 1}
        onClick={() => setSearch({ ...search, page: search.page - 1 })}>Anterior</button>
      <span className="admin-quiet">Página {search.page} de {number.format(Math.max(1, query.data.page.totalPages))}</span>
      <button className="button" type="button" disabled={search.page >= query.data.page.totalPages}
        onClick={() => setSearch({ ...search, page: search.page + 1 })}>Siguiente</button>
    </nav> : null}
  </section>;
}

function TermsForm({ saved, csrfToken, onReload }: { saved: ReviewHeldTerms; csrfToken: string; onReload: () => void }) {
  const client = useQueryClient();
  const id = useId();
  const [draft, setDraft] = useState(saved.terms.join("\n"));
  const save = useMutation({
    mutationFn: () => replaceReviewHeldTerms({
      terms: draft.split("\n").map((term) => term.trim()).filter((term) => term !== ""), revision: saved.revision,
    }, csrfToken),
    onSuccess: (terms) => client.setQueryData(REVIEW_TERMS_KEY, terms),
  });
  const conflict = save.error instanceof AdministrationError && save.error.code === "REVIEW_HELD_TERMS_CONFLICT";
  return <form className="admin-evidence-form" onSubmit={(event) => { event.preventDefault(); if (!save.isPending) save.mutate(); }}>
    <div className="admin-field">
      <label htmlFor={`${id}-terms`}>Palabras o expresiones, una por línea</label>
      <textarea id={`${id}-terms`} rows={8} spellCheck={false} value={draft} onChange={(event) => setDraft(event.target.value)} />
    </div>
    <div className="admin-control-actions">
      <button className="button button-primary" type="submit" disabled={save.isPending}>{save.isPending ? "Guardando…" : "Guardar la lista"}</button>
      {conflict ? <button className="button" type="button" onClick={onReload}>Cargar la lista guardada</button> : null}
    </div>
    {save.error ? <p className="notice notice-warning" role="alert">{failureText(save.error)}</p> : null}
  </form>;
}

function HeldTerms({ csrfToken }: { csrfToken: string }) {
  const id = useId();
  const query = useQuery({ queryKey: REVIEW_TERMS_KEY, queryFn: ({ signal }) => getReviewHeldTerms(signal), staleTime: 0 });
  return <section className="admin-section" aria-labelledby={`${id}-title`}>
    <h2 id={`${id}-title`}>Palabras que esperan revisión</h2>
    <p className="admin-lead">
      Una reseña con alguna de estas palabras completas espera tu aprobación. No importan mayúsculas ni tildes, y no afecta
      a las ya publicadas.
    </p>
    {query.isPending ? <p role="status">Cargando la lista…</p>
      : query.data === undefined ? <p className="notice notice-danger" role="alert">
        No se pudo leer. <button className="button" type="button" onClick={() => void query.refetch()}>Reintentar</button>
      </p> : <>
        <TermsForm csrfToken={csrfToken} key={query.data.revision} onReload={() => void query.refetch()} saved={query.data} />
        <p className="admin-quiet" role="status">
          {query.data.terms.length === 1 ? "1 palabra guardada." : `${number.format(query.data.terms.length)} palabras guardadas.`}
        </p>
      </>}
  </section>;
}

/** UC-033: what waits for the operator, with the reason, and the list that makes a text wait. */
export function ReviewModeration({ csrfToken }: { csrfToken: string }) {
  return <>
    <Queue csrfToken={csrfToken} />
    <HeldTerms csrfToken={csrfToken} />
  </>;
}
