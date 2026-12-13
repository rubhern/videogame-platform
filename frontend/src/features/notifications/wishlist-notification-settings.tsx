import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ReactNode, useEffect, useRef, useState } from "react";
import { Link, useLocation } from "react-router-dom";

import { MoreInfo } from "../profile/more-info";
import { useSession } from "../session/use-session";
import { wishlistSessionScope } from "../wishlist/wishlist-api";
import {
  NOTIFICATION_PREFERENCES_KEY, readNotificationPreferences, saveNotificationPreferences,
} from "./wishlist-notification-preferences-api";

function useNotificationPreferences() {
  const session = useSession({ refetchOnMount: false });
  const csrfToken = session.data?.authenticated && !session.isError ? session.data.csrfToken : null;
  const scope = wishlistSessionScope(session.data);
  const queryKey = [...NOTIFICATION_PREFERENCES_KEY, scope] as const;
  const preference = useQuery({
    queryKey,
    queryFn: ({ signal }) => readNotificationPreferences(signal),
    enabled: csrfToken !== null,
    retry: false,
  });
  return { preference, csrfToken, queryKey };
}

export function WishlistNotificationSettings({ zoneIndex }: { zoneIndex: ReactNode }) {
  const { preference, csrfToken, queryKey } = useNotificationPreferences();
  const client = useQueryClient();
  const heading = useRef<HTMLHeadingElement>(null);
  const { hash } = useLocation();
  const [draft, setDraft] = useState<boolean | null>(null);
  const save = useMutation({
    mutationFn: (command: { emailEnabled: boolean; proof: string }) =>
      saveNotificationPreferences(command.emailEnabled, command.proof),
    onSuccess: async result => {
      await client.cancelQueries({ queryKey, exact: true });
      client.setQueryData(queryKey, result);
      setDraft(null);
    },
    onError: () => { void client.invalidateQueries({ queryKey, exact: true }); },
  });
  useEffect(() => {
    if (hash !== "#notificaciones" && hash !== "#avisos-email") return;
    heading.current?.focus({ preventScroll: true });
    heading.current?.scrollIntoView?.();
  }, [hash]);

  const saved = preference.data;
  const emailEnabled = draft ?? saved?.emailEnabled ?? false;
  const emailUnavailable = saved !== undefined && !saved.canEnableEmail;
  const canSave = saved !== undefined && emailEnabled !== saved.emailEnabled && (!emailEnabled || !emailUnavailable);

  return (
    <section className="profile-panel wishlist-notification-settings" aria-labelledby="notificaciones">
      {zoneIndex}
      <h2 id="notificaciones" ref={heading} tabIndex={-1}>Notificaciones</h2>
      {preference.isPending ? <p role="status">Cargando tus notificaciones…</p>
        : preference.isError ? (
          <>
            <p role="alert">No se pudieron cargar tus preferencias de notificaciones.</p>
            <button type="button" className="button" onClick={() => void preference.refetch()}>Reintentar</button>
          </>
        ) : saved && csrfToken !== null ? (
          <form className="wishlist-notification-form" onSubmit={event => {
            event.preventDefault();
            if (canSave && !save.isPending) save.mutate({ emailEnabled, proof: csrfToken });
          }}>
            <fieldset className="wishlist-email-group" disabled={save.isPending}>
              <legend>Avisos email</legend>
              <label className="wishlist-notification-choice">
                <input type="checkbox" checked={emailEnabled} disabled={emailUnavailable && !saved.emailEnabled}
                  aria-describedby={emailUnavailable ? "wishlist-email-unavailable" : undefined}
                  onChange={event => setDraft(event.target.checked)} />
                Avisar de mis deseados
              </label>
              {emailUnavailable ? <p id="wishlist-email-unavailable">La activación de avisos por email no está disponible ahora.</p> : null}
              <div className="profile-action-row">
                <button type="submit" className="button button-primary" disabled={!canSave || save.isPending}>
                  {save.isPending ? "Guardando…" : "Guardar"}
                </button>
                <MoreInfo about="sobre los avisos por email">
                  <p>
                    Usaremos tu correo verificado y tus deseados para enviarte un solo mensaje el día que
                    salga algún juego de tu lista. Puedes darte de baja aquí o desde cualquier aviso.{" "}
                    <Link className="text-link" to="/privacidad">Política de privacidad</Link>
                  </p>
                </MoreInfo>
              </div>
            </fieldset>
            {save.isError ? <p className="profile-feedback profile-feedback-error" role="alert">No se pudieron confirmar los cambios. Comprueba las preferencias e inténtalo de nuevo.</p> : null}
          </form>
        ) : null}
    </section>
  );
}

export function WishlistEmailInvitation() {
  const { preference, csrfToken } = useNotificationPreferences();
  if (csrfToken === null || preference.isError || !preference.data?.canEnableEmail || preference.data.emailEnabled) return null;
  return (
    <Link className="button wishlist-email-invitation" to="/mi-perfil#notificaciones">
      Recibir avisos de lanzamiento por email
    </Link>
  );
}
