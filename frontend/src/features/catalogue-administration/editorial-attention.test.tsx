import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { renderApp } from "../../test/render-app";
import type { EditorialAttentionListDetail, EditorialAttentionOverview, EditorialAttentionPreview } from "./administration-api";

const overview: EditorialAttentionOverview = {
  prompt: { version: "editorial-anticipation@1", template: "Games between {{FROM}} and {{TO}}." },
  lists: [{
    listId: "6f1d2c3b-4a5e-4f6a-8b7c-9d0e1f2a3b4c", from: "2026-10-01", to: "2026-10-31",
    promptVersion: "editorial-anticipation@1", model: "test-model", loadedAt: "2026-11-12T09:00:00Z", entryCount: 28,
  }],
};
const preview: EditorialAttentionPreview = {
  from: "2026-11-01", to: "2026-11-30", promptVersion: "editorial-anticipation@1", model: "test-model",
  entries: [
    {
      rank: 1, title: "Gears of War: E-Day", score: 100, releaseDate: "2026-11-06", warnings: ["release_date_differs", "outranks_annual_game"],
      match: { gameId: "30000000-0000-4000-8000-000000000002", title: "Gears of War: E-Day", slug: "gears", matchedBy: "igdb_slug", releaseInRange: "2026-11-01" },
    },
    { rank: 2, title: "KINGDOM HEARTS Collection", score: 59, warnings: ["unmatched"] },
  ],
};
const loaded: EditorialAttentionListDetail = {
  list: {
    promptVersion: "editorial-anticipation@1", model: "test-model", loadedAt: "2026-11-12T09:00:00Z", listId: "7f1d2c3b-4a5e-4f6a-8b7c-9d0e1f2a3b4c", from: "2026-11-01", to: "2026-11-30", entryCount: 2,
  },
  entries: [],
};

type AnnualOverview = NonNullable<EditorialAttentionOverview["annual"]>;

function stub(annual?: AnnualOverview, spanish?: AnnualOverview) {
  const posts: { path: string; body: unknown; csrf: string | null }[] = [];
  vi.stubGlobal("fetch", vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const request = input instanceof Request ? input : new Request(input);
    const url = new URL(request.url);
    if (url.pathname === "/api/v1/session") return Response.json({ authenticated: true, csrfToken: "csrf-proof", capabilities: ["catalogue_administration"] });
    if (url.pathname === "/api/v1/admin/catalogue/synchronization") return Response.json({ recentRuns: [] });
    if (url.pathname === "/api/v1/admin/catalogue/editorial-attention") {
      const year = url.searchParams.get("year");
      return Response.json({ ...overview, spanish, annual: year && annual
        ? { ...annual, window: { from: year + "-01-01", to: year + "-12-31" } } : annual });
    }
    if (url.pathname === "/api/v1/games") {
      return Response.json({
        items: [{ gameId: "30000000-0000-4000-8000-000000000003", canonicalTitle: "Kingdom Hearts III" }],
        page: { page: 1, pageSize: 5, totalItems: 1, totalPages: 1 },
      });
    }
    if (request.method === "POST") {
      posts.push({ path: url.pathname, body: await request.clone().json(), csrf: request.headers.get("X-CSRF-Token") });
      if (url.pathname.endsWith("/previews")) return Response.json({ ...preview, ...annual?.window });
      if (url.pathname.endsWith("/lists")) return Response.json({
        ...loaded, list: { ...loaded.list, ...annual?.window },
      }, { status: 201 });
    }
    return Response.json({}, { status: 404 });
  }));
  return posts;
}

afterEach(() => vi.unstubAllGlobals());

describe("editorial attention administration", () => {
  it("uses the edition from the API for its separate prompt and upload", async () => {
    const user = userEvent.setup();
    const posts = stub({
      window: { from: "2027-01-01", to: "2027-12-31" },
      prompt: { version: "editorial-annual-anticipation@2", template: "Up to 25 games from {{FROM}} to {{TO}}." },
      lists: [],
    });
    renderApp("/administracion/catalogo?tab=anual");
    const annual = within(await screen.findByRole("region", { name: "Lo mejor del año" }));
    expect(await annual.findByLabelText("Prompt")).toHaveValue("Up to 25 games from 2027-01-01 to 2027-12-31.");
    expect(annual.queryByLabelText("Desde")).not.toBeInTheDocument();
    await user.click(annual.getByLabelText("Respuesta del modelo"));
    await user.paste("{\"schemaVersion\":1}");
    await user.click(annual.getByRole("button", { name: "Previsualizar" }));
    await user.click(await annual.findByRole("button", { name: "Cargar lista" }));
    expect(await annual.findByText(/Se ha actualizado la selección anual/)).toBeVisible();
    expect(posts).toHaveLength(2);
  });

  it("loads the Spanish list of the year in its own section and reviews a game that is not Spanish yet", async () => {
    const user = userEvent.setup();
    const window = { from: "2026-01-01", to: "2026-12-31" };
    const prompt = { version: "editorial-spanish-anticipation@2", template: "Spanish games from {{FROM}} to {{TO}}." };
    const general = { window: { from: "2027-01-01", to: "2027-12-31" }, prompt: { version: "editorial-annual-anticipation@4", template: "General" }, lists: [] };
    const posts = stub(general, { window, prompt, lists: [] });
    const outsider = { gameId: "30000000-0000-4000-8000-000000000009", title: "Duskfade" };
    const answers = globalThis.fetch;
    vi.stubGlobal("fetch", vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const request = input instanceof Request ? input : new Request(input);
      const response = await answers(request);
      if (request.url.endsWith("/previews")) return Response.json({ ...window, promptVersion: prompt.version, entries: [
        { rank: 1, title: "Duskfade", score: 90, warnings: ["not_spanish"], match: { ...outsider, slug: "duskfade", matchedBy: "title" } },
        { rank: 2, title: "Unknown", score: 80, warnings: ["contradicts_annual_order"], match: { gameId: "30000000-0000-4000-8000-000000000008", title: "Unknown", slug: "unknown", matchedBy: "title" } },
      ], missingAnnualGames: [
        { gameId: "30000000-0000-4000-8000-000000000003", title: "Kingdom Hearts III", score: 70 },
        { gameId: "30000000-0000-4000-8000-000000000007", title: "Blasphemous 3", score: 60 },
      ] });
      if (request.method === "POST") return Response.json({
        list: { ...loaded.list, ...window },
        entries: [{ rank: 1, score: 90, ...outsider, slug: "duskfade", fileTitle: "Duskfade", sources: [], spanish: false }],
      }, { status: 201 });
      if (request.url.endsWith(`/games/${outsider.gameId}/spanish-origin`)) return Response.json({
        game: { gameId: outsider.gameId, slug: "duskfade", canonicalTitle: "Duskfade", classification: { status: "unknown", basis: "insufficient_evidence" } },
        developers: [],
      });
      return response;
    }));

    renderApp("/administracion/catalogo?tab=espanoles-anual");
    const list = within(await screen.findByRole("region", { name: "Españoles del año" }));
    expect(await list.findByLabelText("Prompt")).toHaveValue("Spanish games from 2026-01-01 to 2026-12-31.");
    expect(list.getByLabelText("Año de la lista")).toHaveValue(2026);
    await user.click(list.getByLabelText("Respuesta del modelo"));
    await user.paste("{\"schemaVersion\":1}");
    await user.click(list.getByRole("button", { name: "Previsualizar" }));
    expect(await list.findByText("No consta como español: no contará hasta que se clasifique")).toBeVisible();
    expect(list.getByText(/^Supera a un juego español que va por delante/)).toBeVisible();
    expect(list.getByText("Kingdom Hearts III (70 en Lo mejor del año)")).toBeVisible();
    expect(list.getByText("Blasphemous 3 (60 en Lo mejor del año)")).toBeVisible();
    // A game chosen by hand is no longer missing.
    const [, second] = list.getAllByRole("button", { name: "Elegir juego" });
    if (!second) throw new Error("The second entry has no game choice.");
    await user.click(second);
    await user.type(list.getByLabelText("Buscar en el catálogo"), "kingdom");
    await user.click(list.getByRole("button", { name: "Buscar" }));
    await user.click(await list.findByRole("button", { name: "Kingdom Hearts III" }));
    expect(list.queryByText("Kingdom Hearts III (70 en Lo mejor del año)")).not.toBeInTheDocument();
    expect(list.getByText("Blasphemous 3 (60 en Lo mejor del año)")).toBeVisible();
    await user.click(list.getByRole("button", { name: "Revisar origen de Duskfade" }));
    expect(await list.findByRole("region", { name: "Origen de Duskfade" })).toHaveFocus();
    await user.click(list.getByRole("button", { name: "Cargar lista" }));
    expect(await list.findByText(/Un juego no consta como español y todavía no cuenta\./)).toBeVisible();
    expect(posts.map(({ body }) => (body as { section: string }).section)).toEqual(["spanish", "spanish"]);
  });

  it("changes the annual prompt, clears the previous preview and rejects a different year", async () => {
    const user = userEvent.setup();
    const posts = stub({
      window: { from: "2027-01-01", to: "2027-12-31" },
      prompt: { version: "editorial-annual-anticipation@4", template: "{{FROM}} to {{TO}}" },
      lists: [],
    });
    renderApp("/administracion/catalogo?tab=anual");
    const year = await screen.findByLabelText("Año de la lista");
    expect(year).toHaveValue(2027);
    await user.type(screen.getByLabelText("Respuesta del modelo"), "2027");
    await user.click(screen.getByRole("button", { name: "Previsualizar" }));
    expect(await screen.findByRole("button", { name: "Cargar lista" })).toBeVisible();
    await user.clear(year);
    await user.type(year, "2026");
    await user.click(screen.getByRole("button", { name: "Ver año" }));
    expect(await screen.findByLabelText("Prompt")).toHaveValue("2026-01-01 to 2026-12-31");
    expect(screen.getByLabelText("Respuesta del modelo")).toHaveValue("");
    expect(screen.queryByRole("button", { name: "Cargar lista" })).not.toBeInTheDocument();
    await user.type(screen.getByLabelText("Respuesta del modelo"), "2027");
    await user.click(screen.getByRole("button", { name: "Previsualizar" }));
    expect(await screen.findByText("El fichero debe cubrir todo el año seleccionado.")).toBeVisible();
    expect(screen.queryByRole("button", { name: "Cargar lista" })).not.toBeInTheDocument();
    expect(posts).toHaveLength(2);
  });

  it("shows the prompt with the chosen range ready to copy", async () => {
    stub();
    renderApp("/administracion/catalogo?tab=indies");
    expect(await screen.findByRole("link", { name: "Destacados por periodo" })).toHaveAttribute("aria-current", "page");
    const from = await screen.findByLabelText("Desde");
    await userEvent.clear(from);
    await userEvent.type(from, "2026-10-01");
    const to = screen.getByLabelText("Hasta");
    await userEvent.clear(to);
    await userEvent.type(to, "2026-10-31");
    expect(screen.getByLabelText("Prompt")).toHaveValue("Games between 2026-10-01 and 2026-10-31.");
    expect(screen.getByText(/28 juegos/)).toBeVisible();
  });

  it("refuses a range longer than a quarter before copying", async () => {
    stub();
    renderApp("/administracion/catalogo?tab=interes");
    const to = await screen.findByLabelText("Hasta");
    await userEvent.clear(to);
    await userEvent.type(to, "2027-12-31");
    expect(screen.getByText("Un periodo abarca como máximo 92 días.")).toBeVisible();
    expect(screen.getByRole("button", { name: "Copiar prompt" })).toBeDisabled();
  });

  it("previews the answer, lets the operator assign a game and loads the list", async () => {
    const posts = stub();
    renderApp("/administracion/catalogo?tab=interes");
    const answer = await screen.findByLabelText("Respuesta del modelo");
    await userEvent.click(answer);
    await userEvent.paste("{\"schemaVersion\":1}");
    await userEvent.click(screen.getByRole("button", { name: "Previsualizar" }));

    const table = within(await screen.findByRole("region", { name: "Entradas del fichero" }));
    expect(table.getByText("La fecha del fichero no coincide con el catálogo")).toBeVisible();
    expect(table.getByText(/^Supera a un juego de la lista anual/)).toBeVisible();
    expect(table.getByText("Se excluirá")).toBeVisible();
    const [, secondEntry] = table.getAllByRole("button", { name: "Elegir juego" });
    if (!secondEntry) throw new Error("The second entry has no game choice.");
    await userEvent.click(secondEntry);
    await userEvent.type(table.getByLabelText("Buscar en el catálogo"), "kingdom");
    await userEvent.click(table.getByRole("button", { name: "Buscar" }));
    await userEvent.click(await table.findByRole("button", { name: "Kingdom Hearts III" }));
    expect(table.getByText("Kingdom Hearts III (elegido a mano)")).toBeVisible();

    await userEvent.click(screen.getByRole("button", { name: "Cargar lista" }));
    expect(await screen.findByText(/cargada con 2 juegos/)).toBeVisible();
    expect(posts.at(-1)).toEqual({
      path: "/api/v1/admin/catalogue/editorial-attention/lists",
      body: { section: "general", content: "{\"schemaVersion\":1}", assignments: [{ rank: 2, gameId: "30000000-0000-4000-8000-000000000003" }] },
      csrf: "csrf-proof",
    });
  });
});
