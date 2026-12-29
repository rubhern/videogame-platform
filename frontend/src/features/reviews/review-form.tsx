import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useId, useRef, useState, type FormEvent } from "react";
import { useBlocker } from "react-router-dom";

import {
  ALIAS_PATTERN,
  getMyPublicProfileSettings,
  isPlayerAlias,
  PROFILE_SETTINGS_KEY,
  updateMyPublicProfileSettings,
} from "../profile/public-profile-api";
import { ProfileError } from "../profile/profile-api";
import { formatPersonalScore } from "../ratings/personal-score";
import { usePersonalRating } from "../ratings/use-personal-rating";
import { authenticationStartUrl } from "../session/auth-entry";
import { sessionQueryOptions } from "../session/use-session";
import { ReviewDialog } from "./review-dialog";
import {
  getMyReview,
  myReviewKey,
  putMyReview,
  REVIEW_MAX,
  REVIEW_MIN,
  ReviewError,
  type PersonalReview,
} from "./reviews-api";

/** The contract counts code points of the trimmed text, so an emoji is one character. */
function reviewLength(text: string): number {
  return [...text.replace(/\r\n?/gu, "\n").trim()].length;
}

function reference(error: ReviewError | ProfileError) {
  return error instanceof ReviewError && error.correlationId ? ` Referencia: ${error.correlationId}.` : "";
}

function failureText(error: Error): string {
  if (error instanceof ProfileError) {
    switch (error.code) {
      case "PUBLIC_ALIAS_UNAVAILABLE": return "Ese alias no está disponible. Elige otro.";
      case "PUBLIC_ALIAS_INVALID": return "El alias no es válido o está reservado.";
      default: return "No se pudo guardar el alias. Tu texto sigue aquí; inténtalo de nuevo.";
    }
  }
  if (error instanceof ReviewError) {
    if (error.status === 401) return "Tu sesión ha caducado. Tu texto sigue aquí.";
    if (error.status === 403) return "No se pudo verificar la solicitud. Vuelve a enviarla; tu texto sigue aquí.";
    if (error.status === 412) return "Tu reseña cambió en otra sesión. Tu texto sigue aquí: si lo envías, sustituirá a la versión guardada.";
    if (error.status === 429) return "Demasiadas solicitudes seguidas. Espera un momento y vuelve a intentarlo.";
    switch (error.code) {
      case "REVIEW_TEXT_INVALID": return `La reseña debe tener entre ${REVIEW_MIN} y ${REVIEW_MAX.toLocaleString("es-ES")} caracteres.`;
      case "REVIEW_DAILY_LIMIT_REACHED": return "Hoy ya has escrito cinco reseñas nuevas. Mañana podrás enviar esta.";
      case "REVIEW_ALIAS_REQUIRED": return "Necesitas un alias para firmar la reseña.";
      case "REVIEW_NOT_ELIGIBLE":
      case "RELEASE_DATA_REVIEW_REQUIRED": return "Este juego todavía no admite reseñas nuevas.";
    }
    if (error.status === null) return "No sabemos si la reseña se guardó. Tu texto sigue aquí; vuelve a enviarla para comprobarlo.";
    return `No se pudo guardar la reseña. Tu texto sigue aquí; inténtalo más tarde.${reference(error)}`;
  }
  return "No se pudo guardar la reseña. Tu texto sigue aquí; inténtalo de nuevo.";
}

/**
 * Writes or edits the player's review (UC-032). The draft lives only here: it survives a refused
 * request and an expired session, and leaving with changes asks first. Every request reads the
 * session again, so a sign-in completed in another tab is enough to send the same text.
 */
export function ReviewForm({ game, review, authenticated, onSaved, onCancel }: {
  game: { gameId: string; slug: string; canonicalTitle: string };
  review: PersonalReview | null;
  authenticated: boolean;
  onSaved: (review: PersonalReview) => void;
  onCancel: () => void;
}) {
  const id = useId();
  const client = useQueryClient();
  const textarea = useRef<HTMLTextAreaElement>(null);
  // The version being edited; only an explicit conflict moves it, never a background read.
  const [base, setBase] = useState(review);
  const [text, setText] = useState(review?.text ?? "");
  const [containsSpoilers, setContainsSpoilers] = useState(review?.containsSpoilers ?? false);
  const [showScore, setShowScore] = useState(review?.showScore ?? false);
  const [alias, setAlias] = useState("");
  const [discarding, setDiscarding] = useState(false);
  const [conflict, setConflict] = useState<PersonalReview | null>(null);
  const rating = usePersonalRating(game.gameId, authenticated);
  const settings = useQuery({
    queryKey: PROFILE_SETTINGS_KEY,
    queryFn: ({ signal }) => getMyPublicProfileSettings(signal),
    enabled: authenticated,
    retry: false,
  });
  const savedAlias = settings.data?.alias;
  const asksAlias = settings.isSuccess && savedAlias === undefined;

  const save = useMutation({
    mutationFn: async () => {
      const session = await client.fetchQuery(sessionQueryOptions()).catch(() => {
        throw new ReviewError(500, null, null);
      });
      if (!session.authenticated) throw new ReviewError(401, "AUTHENTICATION_REQUIRED", null);
      if (settings.data !== undefined && asksAlias) {
        const saved = await updateMyPublicProfileSettings(
          {
            alias,
            published: false,
            shareRatings: false,
            shareWishlist: false,
            shareAvatar: false,
            ...(settings.data.revision === undefined ? {} : { revision: settings.data.revision }),
          },
          session.csrfToken,
        );
        client.setQueryData(PROFILE_SETTINGS_KEY, saved);
      }
      return putMyReview(game.gameId, { text, containsSpoilers, showScore }, base, session.csrfToken);
    },
    onSuccess: onSaved,
    onError: async (error) => {
      if (error instanceof ReviewError && error.code === "REVIEW_ALIAS_REQUIRED") void settings.refetch();
      if (!(error instanceof ReviewError) || error.status !== 412) return;
      const current = await getMyReview(game.gameId).catch(() => undefined);
      if (current === undefined) return;
      client.setQueryData(myReviewKey(game.gameId), current);
      setBase(current);
      setConflict(current);
    },
  });

  const length = reviewLength(text);
  const valid = length >= REVIEW_MIN && length <= REVIEW_MAX && (!asksAlias || isPlayerAlias(alias));
  const dirty =
    text !== (review?.text ?? "") ||
    containsSpoilers !== (review?.containsSpoilers ?? false) ||
    showScore !== (review?.showScore ?? false);
  const guarded = dirty && !save.isSuccess;
  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) => guarded && currentLocation.pathname !== nextLocation.pathname,
  );

  useEffect(() => textarea.current?.focus(), []);
  useEffect(() => {
    if (!guarded) return;
    const warn = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [guarded]);

  function submit(event: FormEvent) {
    event.preventDefault();
    if (!valid || save.isPending) return;
    setConflict(null);
    save.mutate();
  }

  function cancel() {
    if (dirty) setDiscarding(true);
    else onCancel();
  }

  function stay() {
    setDiscarding(false);
    if (blocker.state === "blocked") blocker.reset();
  }

  function discard() {
    if (blocker.state === "blocked") blocker.proceed();
    else onCancel();
  }

  const score = rating.data?.contribution;
  const expired = save.error instanceof ReviewError && save.error.status === 401;

  return (
    <form aria-labelledby={`${id}-title`} className="review-form" onSubmit={submit}>
      <div className="review-form-head">
        <h3 id={`${id}-title`}>{review === null ? "Tu reseña" : "Editar tu reseña"}</h3>
        {savedAlias === undefined ? null : <p>Se publicará como <strong>@{savedAlias}</strong></p>}
      </div>

      {asksAlias ? (
        <div className="review-alias">
          <label htmlFor={`${id}-alias`}>Alias con el que firmas</label>
          <input
            aria-describedby={`${id}-alias-help`}
            autoComplete="off"
            disabled={save.isPending}
            id={`${id}-alias`}
            maxLength={24}
            minLength={3}
            onChange={(event) => setAlias(event.target.value)}
            pattern={ALIAS_PATTERN}
            required
            spellCheck={false}
            value={alias}
          />
          <p id={`${id}-alias-help`}>
            De 3 a 24 letras sin tilde, números o guiones entre palabras. Tu perfil seguirá siendo privado.
          </p>
        </div>
      ) : null}

      <label className="sr-only" htmlFor={`${id}-text`}>Texto de la reseña de {game.canonicalTitle}</label>
      <textarea
        aria-describedby={`${id}-count`}
        disabled={save.isPending}
        id={`${id}-text`}
        maxLength={4000}
        onChange={(event) => setText(event.target.value)}
        placeholder="¿Qué te ha parecido? Cuenta lo que ayudaría a otra persona a decidirse."
        ref={textarea}
        rows={7}
        value={text}
      />
      <p className="review-count" data-over={length > REVIEW_MAX || undefined} id={`${id}-count`}>
        {length < REVIEW_MIN
          ? `${length} caracteres. Mínimo ${REVIEW_MIN}`
          : `${length.toLocaleString("es-ES", { useGrouping: "always" })} de ${REVIEW_MAX.toLocaleString("es-ES", { useGrouping: "always" })} caracteres`}
      </p>

      <label className="review-check">
        <input
          checked={containsSpoilers}
          disabled={save.isPending}
          onChange={(event) => setContainsSpoilers(event.target.checked)}
          type="checkbox"
        />
        <span>Contiene spoilers<small>El texto quedará oculto hasta que alguien decida leerlo.</small></span>
      </label>
      <label className="review-check">
        <input
          checked={showScore}
          disabled={save.isPending}
          onChange={(event) => setShowScore(event.target.checked)}
          type="checkbox"
        />
        <span>
          {score === undefined ? "Mostrar mi puntuación" : `Mostrar mi puntuación (${formatPersonalScore(score)}/10)`}
          <small>
            {score === undefined
              ? "Aún no has puntuado este juego. Aparecerá cuando lo hagas."
              : "Se verá siempre la actual. Tu puntuación no cambia al escribir la reseña."}
          </small>
        </span>
      </label>

      <p className="review-hint">
        Revisamos las dos primeras reseñas de cada persona antes de publicarlas, y también las que llevan enlaces o datos de contacto.
      </p>

      {settings.isError ? (
        <p className="review-error" role="alert">
          No se pudo leer tu alias.{" "}
          <button className="text-link" onClick={() => void settings.refetch()} type="button">Reintentar</button>
        </p>
      ) : null}
      {save.error ? (
        <div className="review-error" role="alert">
          <p>{failureText(save.error)}</p>
          {expired ? (
            <a
              className="text-link"
              href={authenticationStartUrl(`/games/${game.gameId}/${game.slug}`)}
              rel="noopener"
              target="_blank"
            >
              Iniciar sesión en otra pestaña y volver a enviarla
            </a>
          ) : null}
          {conflict === null ? null : (
            <button
              className="text-link"
              onClick={() => {
                setText(conflict.text);
                setContainsSpoilers(conflict.containsSpoilers);
                setShowScore(conflict.showScore);
                setConflict(null);
                save.reset();
              }}
              type="button"
            >
              Cargar la versión guardada
            </button>
          )}
        </div>
      ) : null}

      <div className="review-actions">
        <button className="button button-primary" disabled={!valid || save.isPending || settings.isPending} type="submit">
          {save.isPending ? "Enviando…" : review === null ? "Enviar reseña" : "Guardar cambios"}
        </button>
        <button className="button" disabled={save.isPending} onClick={cancel} type="button">Cancelar</button>
      </div>

      {discarding || blocker.state === "blocked" ? (
        <ReviewDialog
          actions={
            <>
              <button className="button" onClick={stay} type="button">Seguir escribiendo</button>
              <button className="button button-danger" onClick={discard} type="button">Descartar</button>
            </>
          }
          onClose={stay}
          title="¿Descartar lo que has escrito?"
        >
          <p>El texto todavía no se ha enviado y no se podrá recuperar.</p>
        </ReviewDialog>
      ) : null}
    </form>
  );
}
