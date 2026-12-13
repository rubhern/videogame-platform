import { useRef, useState, type RefObject } from "react";
import { Link } from "react-router-dom";

import { HeaderSheet } from "../../app/header-sheet";
import { CatalogueCover } from "../../shared/ui/catalogue-cover";
import type { ReleaseNotification } from "./notifications-api";
import { useMarkNotificationRead, type useNotifications } from "./use-notifications";

type BellRef = RefObject<HTMLButtonElement | null>;

const releaseDate = new Intl.DateTimeFormat("es-ES", { dateStyle: "long", timeZone: "UTC" });

function BellIcon() {
  return (
    <svg aria-hidden="true" width="22" height="22" viewBox="0 0 24 24" fill="none"
      stroke="currentColor" strokeWidth="1.65" strokeLinecap="round" strokeLinejoin="round">
      <path d="M18 9a6 6 0 0 0-12 0c0 5-2 6-2 8h16c0-2-2-3-2-8ZM10 21h4" />
    </svg>
  );
}

function NotificationGame({ item }: { item: ReleaseNotification }) {
  return (
    <div className="notification-game">
      <div className="notification-cover" aria-hidden="true">
        <CatalogueCover cover={item.cover} caption={false} />
      </div>
      <div className="notification-game-copy">
        <Link className="notification-game-title" to={`/games/${item.gameId}/${item.slug}`}>
          {item.title}
        </Link>
        <time dateTime={item.releaseDay}>{releaseDate.format(new Date(item.releaseDay))}</time>
      </div>
    </div>
  );
}

export function NotificationArrival({ item, bellRef }: { item: ReleaseNotification | undefined; bellRef: BellRef }) {
  const [dismissed, setDismissed] = useState(false);
  const visible = item !== undefined && !dismissed;
  return (
    <>
      <p className="sr-only" role="status">
        {visible ? `Tienes un aviso de lanzamiento para ${item.title} en tus deseados.` : ""}
      </p>
      {visible && (
        <div className="notification-arrival page-container">
          <div className="notification-arrival-card">
            <div className="notification-arrival-copy">
              <p className="notification-kicker">Lanzamiento en tus deseados</p>
              <NotificationGame item={item} />
            </div>
            <button className="notification-dismiss" type="button" aria-label="Ocultar el aviso de entrada"
              onClick={() => {
                setDismissed(true);
                bellRef.current?.focus();
              }}>
              <svg aria-hidden="true" width="18" height="18" viewBox="0 0 24 24" fill="none"
                stroke="currentColor" strokeWidth="1.65" strokeLinecap="round">
                <path d="m6 6 12 12M18 6 6 18" />
              </svg>
            </button>
          </div>
        </div>
      )}
    </>
  );
}

type Inbox = ReturnType<typeof useNotifications>;

export function NotificationBell({ inbox, bellRef }: { inbox: Inbox; bellRef: BellRef }) {
  if (inbox.csrfToken === null) return null;
  const hasUnread = inbox.items.length > 0;
  return (
    <HeaderSheet className="notification-bell" label={hasUnread ? "Avisos, tienes novedades" : "Avisos"}
      triggerRef={bellRef}
      trigger={<><BellIcon />{hasUnread && <span className="notification-unread" aria-hidden="true" />}</>}>
      <NotificationInbox inbox={inbox} csrfToken={inbox.csrfToken} />
    </HeaderSheet>
  );
}

function NotificationInbox({ inbox, csrfToken }: { inbox: Inbox; csrfToken: string }) {
  const heading = useRef<HTMLHeadingElement>(null);
  const read = useMarkNotificationRead(inbox.scope, csrfToken);
  return (
    <div className="notification-inbox">
      <h2 ref={heading} tabIndex={-1}>Avisos</h2>
      {inbox.pending && <p role="status">Cargando avisos…</p>}
      {inbox.failed && (
        <>
          <p role="alert">No hemos podido cargar tus avisos.</p>
          <button className="notification-read" onClick={() => {
            heading.current?.focus();
            inbox.retry();
          }} type="button">Reintentar</button>
        </>
      )}
      {!inbox.pending && !inbox.failed && inbox.items.length === 0 && (
        <p role="status">Estás al día con tus avisos.</p>
      )}
      {read.isError && <p role="alert">No hemos podido marcar el aviso como leído. Vuelve a intentarlo.</p>}
      {inbox.items.length > 0 && (
        <ul className="notification-list">
          {inbox.items.map(item => (
            <li key={`${item.gameId}/${item.releaseDay}`}>
              <NotificationGame item={item} />
              <button type="button" className="notification-read" aria-disabled={read.isPending}
                aria-label={`Marcar como leído el aviso de ${item.title} del ${releaseDate.format(new Date(item.releaseDay))}`}
                onClick={() => {
                  if (read.isPending) return;
                  heading.current?.focus();
                  read.mutate(item);
                }}>
                Marcar como leído
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
