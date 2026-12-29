import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import { gameDetailsFixture } from "../../test/game-details-fixture";
import { renderApp } from "../../test/render-app";
import type { GameReview, PersonalReview } from "./reviews-api";

const GAME = gameDetailsFixture();
const PATH = `/games/${GAME.gameId}/${GAME.slug}`;
const TEXT = "Una aventura que respeta tu tiempo: explorar siempre tiene premio.";

function review(change: Partial<GameReview> = {}): GameReview {
  return {
    reviewId: "50000000-0000-4000-8000-000000000001",
    author: { alias: "Kintaro87", profilePublic: true },
    text: TEXT,
    containsSpoilers: false,
    publishedAt: "2026-12-19T10:00:00Z",
    ...change,
  };
}

function mine(change: Partial<PersonalReview> = {}): PersonalReview {
  return {
    reviewId: "50000000-0000-4000-8000-000000000009",
    gameId: GAME.gameId,
    text: TEXT,
    containsSpoilers: false,
    showScore: false,
    status: "pending",
    publiclyVisible: false,
    createdAt: "2026-12-19T10:00:00Z",
    updatedAt: "2026-12-19T10:00:00Z",
    entityTag: '"v1"',
    ...change,
  };
}

const problem = (status: number, code: string) => Response.json({ code, status }, { status });

function serve({ items = [], pages = 1, own = null, signedIn = true, alias = "luna", eligible = true, handle }: {
  items?: GameReview[];
  pages?: number;
  own?: PersonalReview | null;
  signedIn?: boolean;
  alias?: string | null;
  eligible?: boolean;
  handle?: (request: Request, path: string) => Response | undefined | Promise<Response | undefined>;
} = {}) {
  const game = gameDetailsFixture();
  game.ratingEligibility = eligible
    ? { eligible: true, reason: "ELIGIBLE_RELEASE_FOUND", evaluatedOn: "2026-12-28" }
    : { eligible: false, reason: "RELEASE_NOT_OCCURRED", evaluatedOn: "2026-12-28" };
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const request = input instanceof Request ? input : new Request(new URL(String(input), "http://localhost"), init);
    const url = new URL(request.url);
    const handled = await handle?.(request, url.pathname);
    if (handled) return handled;
    if (url.pathname === "/api/v1/session") {
      return Response.json(signedIn ? { authenticated: true, csrfToken: "proof" } : { authenticated: false });
    }
    if (url.pathname === `/api/v1/games/${GAME.gameId}`) return Response.json(game);
    if (url.pathname === `/api/v1/games/${GAME.gameId}/reviews`) {
      return Response.json({
        items,
        page: { number: Number(url.searchParams.get("page")), size: 10, totalItems: items.length + (pages - 1) * 10, totalPages: items.length ? pages : 0 },
      });
    }
    if (url.pathname === `/api/v1/me/reviews/${GAME.gameId}`) return own ? Response.json(own) : problem(404, "REVIEW_NOT_FOUND");
    if (url.pathname === "/api/v1/me/public-profile") {
      return Response.json({ ...(alias === null ? {} : { alias }), published: false, shareRatings: false, shareWishlist: false, shareAvatar: false });
    }
    return problem(404, "RESOURCE_NOT_FOUND");
  });
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

const section = () => screen.findByRole("region", { name: "Reseñas" });
function only<T>(value: T | undefined): T {
  if (value === undefined) throw new Error("Expected a value");
  return value;
}
const calls = (mock: ReturnType<typeof serve>, method: string, path: string) =>
  mock.mock.calls.map(([input]) => input).filter((input): input is Request =>
    input instanceof Request && input.method === method && new URL(input.url).pathname === path);

afterEach(() => vi.unstubAllGlobals());

describe("game reviews", () => {
  it("reads reviews with their author, date, optional score and the way down from the score", async () => {
    serve({
      signedIn: false,
      items: [
        review({ score: 7, editedAt: "2026-12-20T10:00:00Z" }),
        review({ reviewId: "50000000-0000-4000-8000-000000000002", author: { alias: "luna", profilePublic: false } }),
      ],
    });
    renderApp(PATH);
    const list = await within(await section()).findByRole("list");
    const [first, second] = within(list).getAllByRole("listitem");
    expect(within(only(first)).getByRole("link", { name: "@Kintaro87" })).toHaveAttribute("href", "/u/Kintaro87");
    expect(first).toHaveTextContent("19 dic 2026 · Editada");
    expect(first).toHaveTextContent("Su puntuación: 7/10");
    expect(within(only(second)).queryByRole("link")).toBeNull();
    expect(second).not.toHaveTextContent("puntuación");
    expect(screen.getByRole("link", { name: "Leer 2 reseñas" })).toHaveAttribute("href", "#resenas");
    expect(await screen.findByRole("link", { name: "Escribir reseña (iniciar sesión)" }))
      .toHaveAttribute("href", `/auth/start?${new URLSearchParams({ returnTo: PATH })}`);
  });

  it("invites the first review and says when an unreleased game will take them", async () => {
    serve({ signedIn: false });
    const { unmount } = renderApp(PATH);
    expect(await within(await section()).findByText(/¿Ya lo has jugado\?/u)).toBeVisible();
    expect(screen.queryByRole("link", { name: /^Leer/u })).toBeNull();
    unmount();
    serve({ signedIn: true, eligible: false });
    renderApp(PATH);
    expect(await screen.findByText("Podrás escribir la tuya cuando el juego esté a la venta.")).toBeVisible();
    expect(screen.queryByRole("button", { name: "Escribir reseña" })).toBeNull();
  });

  it("keeps spoilers covered until the reader asks", async () => {
    const user = userEvent.setup();
    serve({ signedIn: false, items: [review({ containsSpoilers: true })] });
    renderApp(PATH);
    const reveal = await screen.findByRole("button", { name: "Mostrar spoilers de la reseña de @Kintaro87" });
    expect(screen.queryByText(TEXT)).toBeNull();
    await user.click(reveal);
    expect(screen.getByText(TEXT)).toBeVisible();
  });

  it("keeps the page usable when the reviews cannot be read", async () => {
    let fail = true;
    const user = userEvent.setup();
    serve({ signedIn: false, items: [review()], handle: (_, path) =>
      fail && path.endsWith("/reviews") ? problem(503, "SERVICE_UNAVAILABLE") : undefined });
    renderApp(PATH);
    const alert = await screen.findByText(/No se pudieron cargar las reseñas/u);
    expect(screen.getByRole("heading", { level: 1, name: GAME.canonicalTitle })).toBeVisible();
    fail = false;
    await user.click(within(alert).getByRole("button", { name: "Reintentar" }));
    expect(await screen.findByText(TEXT)).toBeVisible();
  });

  it("creates a review with the alias chosen in the form and shows that it waits", async () => {
    const user = userEvent.setup();
    const fetchMock = serve({ alias: null, handle: async (request, path) => {
      if (request.method !== "PUT") return undefined;
      if (path === "/api/v1/me/public-profile") {
        return Response.json({ ...(await request.clone().json() as object), revision: "00000000-0000-4000-8000-000000000001" });
      }
      return Response.json(mine(), { status: 201 });
    } });
    renderApp(PATH);
    await user.click(await screen.findByRole("button", { name: "Escribir reseña" }));
    const text = screen.getByRole("textbox", { name: /Texto de la reseña/u });
    expect(text).toHaveFocus();
    const send = screen.getByRole("button", { name: "Enviar reseña" });
    await user.type(await screen.findByRole("textbox", { name: "Alias con el que firmas" }), "luna");
    await user.type(text, "Muy corta");
    expect(send).toBeDisabled();
    await user.clear(text);
    await user.type(text, TEXT);
    await user.click(screen.getByRole("checkbox", { name: /Contiene spoilers/u }));
    await user.click(send);

    const own = await screen.findByRole("article", { name: "Tu reseña" });
    expect(own).toHaveTextContent("Pendiente de revisión");
    expect(screen.getByText(/La revisaremos antes de publicarla/u)).toBeVisible();
    const [alias] = calls(fetchMock, "PUT", "/api/v1/me/public-profile");
    expect(await only(alias).json()).toEqual({ alias: "luna", published: false, shareRatings: false, shareWishlist: false, shareAvatar: false });
    const [put] = calls(fetchMock, "PUT", `/api/v1/me/reviews/${GAME.gameId}`);
    expect(only(put).headers.get("If-None-Match")).toBe("*");
    expect(only(put).headers.get("X-CSRF-Token")).toBe("proof");
    expect(await only(put).json()).toEqual({ text: TEXT, containsSpoilers: true, showScore: false });
  });

  it("never loses the text: a conflict keeps it and only a second send replaces the saved version", async () => {
    const user = userEvent.setup();
    let saved = mine({ status: "published", publiclyVisible: true });
    const fetchMock = serve({ handle: (request, path) => {
      if (path !== `/api/v1/me/reviews/${GAME.gameId}`) return undefined;
      if (request.method === "GET") return Response.json(saved);
      if (request.headers.get("If-Match") !== saved.entityTag) return problem(412, "REVIEW_WRITE_CONFLICT");
      return Response.json({ ...saved, entityTag: '"v3"' });
    } });
    renderApp(PATH);
    await user.click(await screen.findByRole("button", { name: "Editar" }));
    const text = screen.getByRole("textbox", { name: /Texto de la reseña/u });
    await user.type(text, " Más.");
    saved = { ...saved, text: `${TEXT} Desde el móvil.`, entityTag: '"v2"' };
    await user.click(screen.getByRole("button", { name: "Guardar cambios" }));
    expect(await screen.findByText(/cambió en otra sesión/u)).toBeVisible();
    expect(text).toHaveValue(`${TEXT} Más.`);
    expect(await screen.findByRole("button", { name: "Cargar la versión guardada" })).toBeVisible();
    await user.click(screen.getByRole("button", { name: "Guardar cambios" }));
    expect(await screen.findByText("Tu reseña se ha publicado.")).toBeVisible();
    expect(calls(fetchMock, "PUT", `/api/v1/me/reviews/${GAME.gameId}`).map((call) => call.headers.get("If-Match")))
      .toEqual(['"v1"', '"v2"']);
  });

  it("keeps the text when the session expires and sends it after a sign-in in another tab", async () => {
    const user = userEvent.setup();
    let active = true;
    let stored = false;
    serve({ handle: (request, path) => {
      if (path === "/api/v1/session" && !active) return Response.json({ authenticated: false });
      if (request.method === "PUT") stored = true;
      return stored && path.startsWith("/api/v1/me/reviews/") ? Response.json(mine()) : undefined;
    } });
    renderApp(PATH);
    await user.click(await screen.findByRole("button", { name: "Escribir reseña" }));
    const text = screen.getByRole("textbox", { name: /Texto de la reseña/u });
    await user.type(text, TEXT);
    active = false;
    await waitFor(() => expect(screen.getByRole("button", { name: "Enviar reseña" })).toBeEnabled());
    await user.click(screen.getByRole("button", { name: "Enviar reseña" }));
    expect(await screen.findByRole("link", { name: /Iniciar sesión en otra pestaña/u })).toHaveAttribute("target", "_blank");
    expect(text).toHaveValue(TEXT);
    active = true;
    await user.click(screen.getByRole("button", { name: "Enviar reseña" }));
    expect(await screen.findByRole("article", { name: "Tu reseña" })).toBeVisible();
  });

  it("asks before discarding a draft, on cancel and on leaving the page", async () => {
    const user = userEvent.setup();
    serve();
    const { router } = renderApp(PATH);
    await user.click(await screen.findByRole("button", { name: "Escribir reseña" }));
    await user.type(screen.getByRole("textbox", { name: /Texto de la reseña/u }), "Borrador");
    await user.click(screen.getByRole("button", { name: "Cancelar" }));
    await user.click(await screen.findByRole("button", { name: "Seguir escribiendo", hidden: true }));
    void router.navigate("/contacto");
    expect(await screen.findByRole("button", { name: "Descartar", hidden: true })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe(PATH);
    await user.click(screen.getByRole("button", { name: "Descartar", hidden: true }));
    await waitFor(() => expect(router.state.location.pathname).toBe("/contacto"));
  });

  it("explains a hidden review to its author and deletes it after confirming", async () => {
    const user = userEvent.setup();
    const fetchMock = serve({
      own: mine({ status: "hidden", moderation: { reason: "spoilers", note: "Cuenta el final.", decidedAt: "2026-12-20T10:00:00Z" } }),
      handle: (request) => request.method === "DELETE" ? new Response(null, { status: 204 }) : undefined,
    });
    renderApp(PATH);
    const own = await screen.findByRole("article", { name: "Tu reseña" });
    expect(own).toHaveTextContent("Motivo: spoilers sin aviso. Cuenta el final.");
    expect(within(own).getByRole("link", { name: "hola@gameometro.com" })).toHaveAttribute("href", "mailto:hola@gameometro.com");
    await user.click(within(own).getByRole("button", { name: "Eliminar" }));
    await user.click(await screen.findByRole("button", { name: "Eliminar reseña", hidden: true }));
    expect(await screen.findByText("Tu reseña se ha eliminado.")).toBeVisible();
    expect(screen.queryByRole("article", { name: "Tu reseña" })).toBeNull();
    expect(only(calls(fetchMock, "DELETE", `/api/v1/me/reviews/${GAME.gameId}`)[0]).headers.get("If-Match")).toBe('"v1"');
  });

  it("reports without an account and explains a rate limit", async () => {
    const user = userEvent.setup();
    let limited = true;
    const fetchMock = serve({ signedIn: false, items: [review()], handle: (request) => {
      if (request.method !== "POST") return undefined;
      return limited ? new Response(null, { status: 429 }) : new Response(null, { status: 204 });
    } });
    renderApp(PATH);
    await user.click(await screen.findByRole("button", { name: "Denunciar la reseña de @Kintaro87" }));
    const send = await screen.findByRole("button", { name: "Enviar denuncia", hidden: true });
    expect(send).toBeDisabled();
    await user.click(screen.getByRole("radio", { name: "Spoilers sin aviso", hidden: true }));
    await user.type(screen.getByRole("textbox", { name: "Detalles (opcional)", hidden: true }), " Cuenta el final. ");
    await user.click(send);
    expect(await screen.findByText(/varias denuncias seguidas/u)).toBeInTheDocument();
    limited = false;
    await user.click(send);
    expect(await screen.findByText("Gracias. Revisaremos la denuncia.")).toBeVisible();
    const sent = only(calls(fetchMock, "POST", `/api/v1/reviews/${review().reviewId}/reports`).at(-1));
    expect(await sent.json()).toEqual({ reason: "spoilers", details: "Cuenta el final." });
    expect(sent.credentials).toBe("omit");
    expect(screen.getByText(TEXT)).toBeVisible();
  });

  it("pages through older reviews", async () => {
    const user = userEvent.setup();
    const scrollIntoView = vi.fn();
    Element.prototype.scrollIntoView = scrollIntoView;
    serve({ signedIn: false, items: [review()], pages: 2 });
    renderApp(PATH);
    await user.click(await screen.findByRole("button", { name: "Siguiente" }));
    expect(await screen.findByText("Página 2 de 2")).toBeVisible();
    expect(screen.getByRole("heading", { name: "Reseñas" })).toHaveFocus();
    expect(scrollIntoView).toHaveBeenCalled();
    expect(screen.getByRole("button", { name: "Anterior" })).toBeVisible();
  });
});
