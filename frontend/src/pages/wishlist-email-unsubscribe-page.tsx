import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Link, useLocation, useNavigate } from "react-router-dom";

import { NOTIFICATION_PREFERENCES_KEY, unsubscribeWishlistEmail } from "../features/notifications/wishlist-notification-preferences-api";
import { useDocumentTitle } from "../shared/browser/use-document-title";

const capability = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/u;

export function WishlistEmailUnsubscribePage() {
  useDocumentTitle("Baja de avisos por email · Gameómetro");
  const location = useLocation();
  const navigate = useNavigate();
  const client = useQueryClient();
  const token = location.hash.slice(1);
  const withdrawal = useMutation({
    mutationFn: unsubscribeWishlistEmail,
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: NOTIFICATION_PREFERENCES_KEY });
      void navigate(location.pathname, { replace: true });
    },
  });
  return (
    <section className="hero-page wishlist-email-unsubscribe" aria-labelledby="unsubscribe-title">
      <div className="page-container">
        <h1 id="unsubscribe-title">Baja de avisos por email</h1>
        {withdrawal.isSuccess ? (
          <p role="status">Ya no recibirás los avisos de lanzamiento de esta suscripción.</p>
        ) : capability.test(token) ? (
          <>
            <p>Puedes volver a activar los avisos de Mis deseados desde Mi perfil.</p>
            <button type="button" className="button button-primary" disabled={withdrawal.isPending}
              onClick={() => withdrawal.mutate(token)}>
              {withdrawal.isPending ? "Tramitando baja…" : "Dejar de recibir estos avisos"}
            </button>
            {withdrawal.isError ? <p role="alert">No se pudo confirmar la baja. Inténtalo de nuevo.</p> : null}
          </>
        ) : (
          <p>El enlace no está completo. También puedes cambiar tus avisos desde Mi perfil.</p>
        )}
        <p><Link className="text-link" to="/mi-perfil">Ir a Mi perfil</Link></p>
      </div>
    </section>
  );
}
