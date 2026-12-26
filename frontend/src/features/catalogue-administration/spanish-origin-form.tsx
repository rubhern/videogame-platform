import { useId, useState, type FormEvent, type ReactNode } from "react";

import { AdministrationError } from "./administration-api";
import type { Evidence } from "./spanish-origin-api";

const MAX_JUSTIFICATION = 500;

function failureText(error: unknown): string {
  if (!(error instanceof AdministrationError)) return "No se pudo guardar. No ha cambiado nada.";
  switch (error.code) {
    case "SPANISH_ORIGIN_EVIDENCE_INVALID":
      return error.pointer?.endsWith("evidenceUrl")
        ? "La fuente tiene que ser una dirección https completa. No ha cambiado nada."
        : "Revisa la justificación. No ha cambiado nada.";
    case "STUDIO_NOT_FOUND":
    case "GAME_NOT_FOUND":
      return "Ya no está en el catálogo. Recarga la página.";
    case "CSRF_VALIDATION_FAILED":
      return "La comprobación de seguridad caducó. Recarga la página e inténtalo de nuevo; no ha cambiado nada.";
    case "ACCESS_DENIED":
      return "Tu cuenta ya no tiene el rol de operador del catálogo.";
    case "AUTHENTICATION_REQUIRED":
      return "Tu sesión ha caducado. Vuelve a iniciar sesión.";
    default:
      return `No se pudo guardar.${error.correlationId ? ` Referencia para soporte: ${error.correlationId}.` : ""}`;
  }
}

export function EvidenceFailure({ error }: { error: unknown }) {
  return <p className="notice notice-warning" role="alert">{failureText(error)}</p>;
}

/** The reason and the source every editorial change records, after the choice it explains. */
export function EvidenceForm({ initial, submitLabel, pending, error, onSubmit, children }: {
  initial: Evidence | undefined;
  submitLabel: string;
  pending: boolean;
  error: unknown;
  onSubmit: (evidence: Evidence) => void;
  children: ReactNode;
}) {
  const id = useId();
  const [justification, setJustification] = useState(initial?.justification ?? "");
  const [evidenceUrl, setEvidenceUrl] = useState(initial?.evidenceUrl ?? "");

  function submit(event: FormEvent) {
    event.preventDefault();
    const url = evidenceUrl.trim();
    if (!pending) onSubmit({ justification: justification.trim(), ...(url ? { evidenceUrl: url } : {}) });
  }

  return <form className="admin-evidence-form" onSubmit={submit}>
    {children}
    <div className="admin-field">
      <label htmlFor={`${id}-why`}>Justificación</label>
      <textarea id={`${id}-why`} rows={3} required maxLength={MAX_JUSTIFICATION} value={justification}
        onChange={(event) => setJustification(event.target.value)} />
    </div>
    <div className="admin-field">
      <label htmlFor={`${id}-source`}>Fuente pública (opcional)</label>
      <input id={`${id}-source`} type="url" inputMode="url" pattern="https://.*" placeholder="https://…"
        title="Una dirección que empiece por https://"
        value={evidenceUrl} onChange={(event) => setEvidenceUrl(event.target.value)} />
    </div>
    <div className="admin-control-actions">
      <button className="button button-primary" type="submit" disabled={pending || justification.trim() === ""}>
        {pending ? "Guardando…" : submitLabel}
      </button>
    </div>
    {error ? <EvidenceFailure error={error} /> : null}
  </form>;
}
