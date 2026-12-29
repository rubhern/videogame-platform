import { QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import { createAppQueryClient } from "../../app/query-client";
import { ReviewModeration } from "./review-moderation";
import type { ModeratedReview } from "./review-moderation-api";

const REVIEW: ModeratedReview = {
  reviewId: "50000000-0000-4000-8000-000000000001",
  game: { gameId: "30000000-0000-4000-8000-000000000001", slug: "hades", title: "Hades" },
  author: { alias: "luna", profilePublic: false },
  status: "pending",
  publiclyVisible: true,
  hidden: false,
  publishedText: { text: "La versión anterior.", containsSpoilers: false },
  draft: { text: "La versión nueva.", containsSpoilers: true },
  holdReasons: ["new_author", "link"],
  openReports: [{ reason: "spam", details: "Anuncia una tienda.", reportedAt: "2026-12-20T10:00:00Z" }],
  createdAt: "2026-12-19T10:00:00Z",
  updatedAt: "2026-12-20T10:00:00Z",
  entityTag: '"v1"',
};

function serve(handle?: (request: Request) => Response | undefined) {
  let queue = [REVIEW];
  const mock = vi.fn(async (request: Request) => {
    const url = new URL(request.url);
    const handled = handle?.(request.clone());
    if (handled) return handled;
    if (url.pathname.endsWith("/review-held-terms")) {
      return Response.json(request.method === "PUT"
        ? { terms: (await request.clone().json() as { terms: string[] }).terms, revision: 4 }
        : { terms: ["timo"], revision: 3 });
    }
    if (request.method === "POST") {
      queue = [];
      return Response.json({ ...REVIEW, entityTag: '"v2"' });
    }
    return Response.json({ items: queue, page: { number: 1, size: 20, totalItems: queue.length, totalPages: queue.length } });
  });
  vi.stubGlobal("fetch", mock);
  render(
    <QueryClientProvider client={createAppQueryClient()}>
      <MemoryRouter><ReviewModeration csrfToken="proof" /></MemoryRouter>
    </QueryClientProvider>,
  );
  return mock;
}

function sent(mock: ReturnType<typeof serve>, method: string): Request {
  const request = mock.mock.calls.map(([call]) => call).find((call) => call.method === method);
  if (request === undefined) throw new Error(`No ${method} was sent`);
  return request;
}

afterEach(() => vi.unstubAllGlobals());

describe("review moderation", () => {
  it("shows both versions, why the text waits and its reports, and approves the text read", async () => {
    const user = userEvent.setup();
    const mock = serve();
    const [review] = await screen.findAllByRole("listitem");
    if (review === undefined) throw new Error("The queue is empty");
    expect(review).toHaveTextContent("menos de dos reseñas aprobadas y contiene un enlace");
    expect(review).toHaveTextContent("Versión que se ve ahora");
    expect(review).toHaveTextContent("Spam o publicidad: Anuncia una tienda.");
    expect(within(review).queryByRole("button", { name: /Volver a mostrar/u })).toBeNull();
    await user.click(within(review).getByRole("button", { name: /^Aprobar/u }));
    expect(await screen.findByText("Reseña de Hades: aprobada.")).toBeVisible();
    expect(await screen.findByText("No hay nada por revisar.")).toBeVisible();
    const decision = sent(mock, "POST");
    expect(decision.headers.get("If-Match")).toBe('"v1"');
    expect(await decision.json()).toEqual({ action: "approve" });
  });

  it("withdraws a text only with a reason, and reports a version it did not read", async () => {
    const user = userEvent.setup();
    const mock = serve((request) => request.method === "POST"
      ? Response.json({ code: "REVIEW_WRITE_CONFLICT" }, { status: 412 }) : undefined);
    await user.click(await screen.findByRole("button", { name: /^Rechazar/u }));
    const confirm = screen.getByRole("button", { name: "Rechazar la reseña" });
    expect(confirm).toBeDisabled();
    await user.selectOptions(screen.getByRole("combobox", { name: "Motivo" }), "insults");
    await user.type(screen.getByRole("textbox", { name: /Explicación/u }), "Insulta a otra persona.");
    await user.click(confirm);
    expect(await screen.findByRole("alert")).toHaveTextContent("ha cambiado desde que la leíste");
    expect(await sent(mock, "POST").json())
      .toEqual({ action: "reject", reason: "insults", note: "Insulta a otra persona." });
  });

  it("replaces the list of held words against the version it read", async () => {
    const user = userEvent.setup();
    const mock = serve();
    const terms = await screen.findByRole("textbox", { name: /Palabras o expresiones/u });
    await user.type(terms, "{Enter}mala idea{Enter}");
    await user.click(screen.getByRole("button", { name: "Guardar la lista" }));
    expect(await screen.findByText("2 palabras guardadas.")).toBeVisible();
    expect(await sent(mock, "PUT").json()).toEqual({ terms: ["timo", "mala idea"], revision: 3 });
  });
});
