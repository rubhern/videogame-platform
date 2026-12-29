import { useEffect, useId, useRef, type ReactNode } from "react";

/** The shared sheet (`platform-rating-*`) for a short review decision; closing returns the focus. */
export function ReviewDialog({ title, busy = false, onClose, actions, children }: {
  title: string;
  busy?: boolean;
  onClose: () => void;
  actions: ReactNode;
  children: ReactNode;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const titleId = useId();

  useEffect(() => {
    const element = dialog.current;
    const opener = document.activeElement;
    if (element && !element.open) element.showModal?.();
    return () => {
      if (opener instanceof HTMLElement && opener.isConnected) opener.focus();
    };
  }, []);

  return (
    <dialog
      aria-labelledby={titleId}
      className="platform-rating-dialog"
      onCancel={(event) => {
        event.preventDefault();
        if (!busy) onClose();
      }}
      ref={dialog}
    >
      <div aria-busy={busy} className="platform-rating-sheet">
        <header className="platform-rating-header">
          <h2 id={titleId}>{title}</h2>
          <button aria-label="Cerrar" className="platform-rating-close" disabled={busy} onClick={onClose} type="button" />
        </header>
        <div className="platform-rating-body review-dialog-body">{children}</div>
        <footer className="platform-rating-footer">
          <div className="platform-rating-actions">{actions}</div>
        </footer>
      </div>
    </dialog>
  );
}
