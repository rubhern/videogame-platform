import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import { renderApp } from "../../test/render-app";
import type { GameOfTheYearOverview, GameOfTheYearPreview } from "./administration-api";

const GAME = "30000000-0000-4000-8000-000000000002";
const sourceUrl = "https://thegameawards.com/winners/game-of-the-year";
const overview: GameOfTheYearOverview = {
  prompt: { version: "game-of-the-year@1", template: "Editions: {{YEARS}}." },
  editions: [{ year: 2025, status: "awarded", sourceUrl, winnerTitle: "Clair Obscur", nomineeCount: 6, unmatchedCount: 1, loadedAt: "2026-12-20T09:00:00Z" }],
};
const preview: GameOfTheYearPreview = {
  editions: [{
    year: 2026, status: "awarded", sourceUrl, replaces: false,
    nominees: [
      { position: 1, title: "Grand Theft Auto VI", winner: true, match: { gameId: GAME, title: "Grand Theft Auto VI", slug: "gta", matchedBy: "igdb_slug" }, warnings: [] },
      { position: 2, title: "Ocarina of Time", winner: false, warnings: ["unmatched"] },
    ],
  }],
};

function stub(failure?: Response) {
  const sent: { method: string; path: string; body: unknown; csrf: string | null }[] = [];
  vi.stubGlobal("fetch", vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const request = input instanceof Request ? input : new Request(input);
    const { pathname } = new URL(request.url);
    const base = "/api/v1/admin/catalogue/game-of-the-year";
    if (request.method !== "GET") {
      const text = await request.clone().text();
      sent.push({ method: request.method, path: pathname, body: text === "" ? null : JSON.parse(text), csrf: request.headers.get("X-CSRF-Token") });
    }
    if (pathname === "/api/v1/session") return Response.json({ authenticated: true, csrfToken: "csrf-proof", capabilities: ["catalogue_administration"] });
    if (pathname === "/api/v1/admin/catalogue/synchronization") return Response.json({ recentRuns: [] });
    if (pathname === "/api/v1/games") return Response.json({
      items: [{ gameId: "30000000-0000-4000-8000-000000000003", canonicalTitle: "Zelda: Ocarina of Time" }],
      page: { page: 1, pageSize: 5, totalItems: 1, totalPages: 1 },
    });
    if (pathname === base) return Response.json(overview);
    if (pathname === `${base}/previews`) return failure ?? Response.json(preview);
    if (pathname === `${base}/editions`) return Response.json({ editions: [{ ...overview.editions[0], year: 2026 }] }, { status: 201 });
    if (pathname === `${base}/editions/2025` && request.method === "DELETE") return new Response(null, { status: 204 });
    return Response.json({}, { status: 404 });
  }));
  return sent;
}

async function previewFile(user: ReturnType<typeof userEvent.setup>) {
  renderApp("/administracion/catalogo?tab=goty");
  await user.click(await screen.findByLabelText("Contenido del fichero"));
  await user.paste("{\"schemaVersion\":1}");
  await user.click(screen.getByRole("button", { name: "Previsualizar" }));
}

afterEach(() => vi.unstubAllGlobals());

describe("Game of the Year administration", () => {
  it("is a subsection of Interés editorial with a prompt for the chosen years", async () => {
    const user = userEvent.setup();
    stub();
    renderApp("/administracion/catalogo?tab=goty");
    const sections = await screen.findByRole("navigation", { name: "Interés editorial" });
    expect(within(sections).getByRole("link", { name: "GOTY" })).toHaveAttribute("aria-current", "page");
    const from = await screen.findByLabelText("Primer año");
    await user.clear(from);
    await user.type(from, "2017");
    const to = screen.getByLabelText("Último año");
    await user.clear(to);
    await user.type(to, "2026");
    expect(screen.getByLabelText("Prompt")).toHaveValue("Editions: 2017 to 2026.");
    await user.clear(to);
    await user.type(to, "2016");
    expect(screen.getByText("El último año no puede ser anterior al primero.")).toBeVisible();
    expect(screen.getByRole("button", { name: "Copiar prompt" })).toBeDisabled();
  });

  it("previews a chosen file, links a missing game by hand and loads the edition", async () => {
    const user = userEvent.setup();
    const sent = stub();
    renderApp("/administracion/catalogo?tab=goty");
    const content = "{\"schemaVersion\":1,\"editions\":[]}";
    await user.upload(await screen.findByLabelText("Fichero"), new File([content], "goty.json", { type: "application/json" }));
    await vi.waitFor(() => expect(screen.getByLabelText("Contenido del fichero")).toHaveValue(content));
    await user.click(screen.getByRole("button", { name: "Previsualizar" }));

    const edition = within(await screen.findByRole("region", { name: "GOTY 2026" }));
    expect(edition.getByText("Sin coincidencia en el catálogo")).toBeVisible();
    await user.click(edition.getByRole("button", { name: "Elegir juego para Ocarina of Time" }));
    const picker = edition.getByRole("group", { name: "Elegir juego para Ocarina of Time" });
    await user.type(within(picker).getByRole("searchbox"), "ocarina{Enter}");
    await user.click(await within(picker).findByRole("button", { name: /Zelda: Ocarina of Time/ }));
    expect(edition.getByText("Zelda: Ocarina of Time (elegido a mano)")).toBeVisible();

    await user.click(screen.getByRole("button", { name: "Cargar edición" }));
    expect(await screen.findByText(/GOTY 2026 cargado/)).toBeVisible();
    expect(sent.at(-1)).toEqual({
      method: "POST", path: "/api/v1/admin/catalogue/game-of-the-year/editions", csrf: "csrf-proof",
      body: { content, assignments: [{ year: 2026, position: 2, gameId: "30000000-0000-4000-8000-000000000003" }] },
    });
  });

  it("lets the operator drop a wrong match, leaving only the title", async () => {
    const user = userEvent.setup();
    const sent = stub();
    await previewFile(user);
    await user.click(await screen.findByRole("button", { name: "Quitar enlace" }));
    await user.click(screen.getByRole("button", { name: "Cargar edición" }));
    await screen.findByText(/GOTY 2026 cargado/);
    expect(sent.at(-1)?.body).toMatchObject({ assignments: [{ year: 2026, position: 1 }] });
  });

  it("points at the part of the file that is wrong and stores nothing", async () => {
    const user = userEvent.setup();
    stub(Response.json({
      type: "about:blank", title: "x", status: 422, code: "GAME_OF_THE_YEAR_FILE_INVALID", correlationId: "ref-1",
      violations: [{ pointer: "/content/editions/0/games/2/title", code: "INVALID", message: "x" }],
    }, { status: 422 }));
    await previewFile(user);
    expect(await screen.findByRole("alert")).toHaveTextContent("/content/editions/0/games/2/title");
    expect(screen.queryByRole("button", { name: "Cargar edición" })).not.toBeInTheDocument();
  });

  it("shows the loaded editions and removes one after a confirmation", async () => {
    const user = userEvent.setup();
    const sent = stub();
    renderApp("/administracion/catalogo?tab=goty");
    expect(await screen.findByText(/1 juego se muestra solo con su título/)).toBeVisible();
    await user.click(screen.getByRole("button", { name: "Eliminar GOTY 2025" }));
    expect(sent).toHaveLength(0);
    await user.click(screen.getByRole("button", { name: "Sí, eliminar" }));
    await vi.waitFor(() => expect(sent).toEqual([{
      method: "DELETE", path: "/api/v1/admin/catalogue/game-of-the-year/editions/2025", body: null, csrf: "csrf-proof",
    }]));
  });
});
