import { useState } from "react";

/** Copies a prompt for a language model, saying whether it worked. */
export function CopyPrompt({ prompt, disabled = false }: {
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
