import { QueryClient } from "@tanstack/react-query";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import { AccountSheet } from "./account-control";
import { AppProviders } from "./app-providers";
import { NavigationMenu } from "./navigation-menu";
import { createInterestsSwitch } from "../features/platform-preferences/interests-switch";
import { renderApp } from "../test/render-app";

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

function stubSession(session: object) {
  vi.stubGlobal("fetch", vi.fn<typeof fetch>(async (input) => {
    const url = input instanceof Request ? input.url : String(input);
    return Response.json(url.endsWith("/next-year-highlights")
      ? { window: { from: "2027-01-01" } }
      : session);
  }));
}

/** The compact header's two disclosures in their order: the account, then Menú. */
function renderCompactHeader(path: string) {
  const router = createMemoryRouter(
    [{
      path: "*",
      element: <><AccountSheet /><NavigationMenu above /><h1>Outside</h1><button>Next control</button></>,
    }],
    { initialEntries: [path] },
  );
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(
    <AppProviders interests={createInterestsSwitch()} queryClient={queryClient}>
      <RouterProvider router={router} />
    </AppProviders>,
  );
  return { router, trigger: screen.getByRole("button", { name: "Menú" }) };
}

describe("compact navigation menu", () => {
  it("opens the primary sections under their headings, without the account", async () => {
    vi.setSystemTime(new Date("2026-08-01T00:00:00+02:00"));
    stubSession({ authenticated: false });
    const user = userEvent.setup();
    const { trigger } = renderCompactHeader("/lanzamientos/calendario?month=2026-08");
    await screen.findByRole("button", { name: "Entrar" });
    expect(trigger).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByRole("navigation", { name: "Principal" })).not.toBeInTheDocument();

    await user.click(trigger);
    expect(trigger).toHaveAttribute("aria-expanded", "true");
    const panel = document.getElementById(trigger.getAttribute("aria-controls") ?? "");
    expect(panel).not.toBeNull();
    const nav = screen.getByRole("navigation", { name: "Principal" });
    await within(nav).findByText("2027");
    expect(panel).toContainElement(nav);
    expect(within(nav).getAllByRole("heading", { level: 2 }).map(heading => heading.textContent))
      .toEqual(["Lanzamientos", "Lo mejor", "Plataformas", "Videojuegos españoles"]);
    const links = within(nav).getAllByRole("link");
    expect(links.map(link => link.textContent)).toEqual([
      "Destacados", "Próximos destacados", "Más esperados 2027", "Explorar", "Calendario", "TOPómetro", expect.stringMatching(/^Mejores juegos de \d{4}$/), expect.stringMatching(/^Mejores indies de \d{4}$/), "GOTY", "Nintendo Switch 2", "PlayStation 5", "Xbox Series X|S", "Windows PC", "Ver todas las plataformas →",
      ...["Destacados", "Próximos", "Lanzamientos", "Catálogo", "TOPómetro"].map(view => `${view} de videojuegos españoles`),
    ]);
    expect(links.map(link => link.getAttribute("href"))).toEqual([
      "/lanzamientos/destacados", "/lanzamientos/proximos", "/lanzamientos/destacados/mas-esperados", "/lanzamientos", "/lanzamientos/calendario", "/topometro", "/topometro/mejores-del-ano", "/topometro/mejores-del-ano?indie=true", "/goty", "/plataformas/nintendo-switch-2/catalogo", "/plataformas/playstation-5/catalogo", "/plataformas/xbox-series-x-s/catalogo", "/plataformas/windows-pc/catalogo", "/plataformas",
      "/videojuegos-espanoles", "/videojuegos-espanoles/proximos", "/videojuegos-espanoles/lanzamientos", "/videojuegos-espanoles/catalogo", "/videojuegos-espanoles/topometro",
    ]);
    expect(within(nav).getByRole("list", { name: "Lanzamientos" })).toBeInTheDocument();
    expect(within(within(nav).getByRole("list", { name: "Lo mejor" })).getByRole("link", { name: "TOPómetro" })).toHaveTextContent("TOPómetro");
    expect(within(nav).getByRole("link", { name: "Calendario" })).toHaveAttribute("aria-current", "page");
    expect(links.filter(link => link.hasAttribute("aria-current"))).toHaveLength(1);

    // The account has a sheet of its own: Menú never carries it.
    expect(screen.queryByRole("group", { name: "Tu cuenta" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Iniciar sesión" })).not.toBeInTheDocument();
  });

  it("closes on Escape with focus return, when focus leaves it and on an outside press", async () => {
    stubSession({ authenticated: false });
    const user = userEvent.setup();
    const { trigger } = renderCompactHeader("/not-implemented");
    trigger.focus();
    await user.keyboard("{Enter}{Tab}");
    expect(screen.getByRole("link", { name: "Destacados" })).toHaveFocus();
    await user.keyboard("{Escape}");
    expect(trigger).toHaveFocus();
    expect(trigger).toHaveAttribute("aria-expanded", "false");

    await user.keyboard(" ");
    expect(trigger).toHaveAttribute("aria-expanded", "true");
    const destinations = within(screen.getByRole("navigation", { name: "Principal" })).getAllByRole("link");
    await user.keyboard("{Tab}".repeat(destinations.length + 1));
    expect(screen.getByRole("button", { name: "Next control" })).toHaveFocus();
    expect(trigger).toHaveAttribute("aria-expanded", "false");

    await user.click(trigger);
    await user.click(screen.getByRole("heading", { name: "Outside" }));
    expect(trigger).toHaveAttribute("aria-expanded", "false");

    await user.click(trigger);
    await user.click(trigger);
    expect(trigger).toHaveAttribute("aria-expanded", "false");
  });

  it("closes after following a link, returning focus for the page already shown, but not on a query change", async () => {
    stubSession({ authenticated: false });
    const user = userEvent.setup();
    const { router, trigger } = renderCompactHeader("/lanzamientos?sort=releaseDate&page=2");
    await user.click(trigger);
    const explore = screen.getByRole("link", { name: "Explorar" });
    expect(explore).toHaveAttribute("href", "/lanzamientos?sort=releaseDate");
    await user.click(explore);
    expect(trigger).toHaveAttribute("aria-expanded", "false");
    expect(trigger).toHaveFocus();

    await user.click(trigger);
    await act(() => router.navigate("/lanzamientos?sort=date", { replace: true }));
    expect(trigger).toHaveAttribute("aria-expanded", "true");

    await user.click(screen.getByRole("link", { name: "Ver todas las plataformas" }));
    expect(router.state.location.pathname).toBe("/plataformas");
    expect(trigger).toHaveAttribute("aria-expanded", "false");
    await user.click(trigger);
    expect(screen.getByRole("link", { name: "Ver todas las plataformas" })).toHaveAttribute("aria-current", "page");
    await act(() => router.navigate(-1));
    expect(trigger).toHaveAttribute("aria-expanded", "false");
  });
});

describe("compact account sheet", () => {
  it("offers the anonymous entry in its own sheet, first in the tab order after its button", async () => {
    stubSession({ authenticated: false });
    const user = userEvent.setup();
    renderCompactHeader("/lanzamientos/calendario?month=2026-08");
    const entry = await screen.findByRole("button", { name: "Entrar" });
    expect(entry).toHaveAttribute("aria-expanded", "false");

    entry.focus();
    await user.keyboard("{Enter}{Tab}");
    const account = screen.getByRole("group", { name: "Tu cuenta" });
    expect(document.getElementById(entry.getAttribute("aria-controls") ?? "")).toContainElement(account);
    const signIn = within(account).getByRole("link", { name: "Iniciar sesión" });
    expect(signIn).toHaveFocus();
    expect(signIn).toHaveAttribute("href", "/auth/start?returnTo=%2Flanzamientos%2Fcalendario%3Fmonth%3D2026-08");
    expect(within(account).getByRole("link", { name: "Crear cuenta" })).toHaveAttribute("href", expect.stringContaining("intent=register"));
    expect(screen.queryByRole("navigation", { name: "Principal" })).not.toBeInTheDocument();

    await user.keyboard("{Escape}");
    expect(entry).toHaveFocus();
    expect(entry).toHaveAttribute("aria-expanded", "false");
  });

  it("carries the authenticated account actions, administration only with its capability", async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const request = input instanceof Request ? input : new Request(input);
      return request.method === "POST"
        ? new Response(null, { status: 403 })
        : Response.json({ authenticated: true, csrfToken: "menu-csrf", capabilities: ["catalogue_administration"] });
    });
    vi.stubGlobal("fetch", fetchMock);
    const user = userEvent.setup();
    renderCompactHeader("/mis-puntuaciones");
    const trigger = await screen.findByRole("button", { name: "Mi cuenta" });
    await user.click(trigger);

    const account = screen.getByRole("group", { name: "Mi cuenta" });
    expect(within(account).getAllByRole("link").map(link => link.textContent)).toEqual([
      "Mi perfil", "Juegos", "Deseados",
      "Puntuaciones", "Estadísticas", "Plataformas", "Panel de administrador",
    ]);
    // Mi perfil stands alone on top; the rest sit in labelled groups that state the possessive.
    expect(within(account).getAllByRole("link")[0]).toHaveAttribute("href", "/mi-perfil");
    const activity = within(account).getByRole("group", { name: "Tu actividad" });
    expect(within(activity).getAllByRole("link").map(link => link.textContent))
      .toEqual(["Juegos", "Deseados", "Puntuaciones", "Estadísticas"]);
    const settings = within(account).getByRole("group", { name: "Ajustes" });
    expect(within(settings).getAllByRole("link").map(link => link.textContent))
      .toEqual(["Plataformas", "Panel de administrador"]);
    expect(within(account).queryByRole("link", { name: "Iniciar sesión" })).not.toBeInTheDocument();

    // The page already shown: the sheet closes and focus returns to its button.
    await user.click(within(account).getByRole("link", { name: "Puntuaciones" }));
    expect(trigger).toHaveFocus();
    expect(trigger).toHaveAttribute("aria-expanded", "false");

    await user.click(trigger);
    await user.click(within(screen.getByRole("group", { name: "Mi cuenta" })).getByRole("button", { name: "Cerrar sesión" }));
    const logout = fetchMock.mock.calls.map(call => call[0])
      .find((input): input is Request => input instanceof Request && input.method === "POST");
    expect(logout?.headers.get("X-CSRF-Token")).toBe("menu-csrf");
    expect(await screen.findByRole("alert")).toHaveTextContent("No se pudo cerrar la sesión");
  });

  it("shows one sheet at a time: either trigger closes the other sheet", async () => {
    stubSession({ authenticated: false });
    const user = userEvent.setup();
    const { trigger: menu } = renderCompactHeader("/lanzamientos");
    const entry = await screen.findByRole("button", { name: "Entrar" });

    await user.click(menu);
    await user.click(entry);
    expect(menu).toHaveAttribute("aria-expanded", "false");
    expect(entry).toHaveAttribute("aria-expanded", "true");

    await user.click(menu);
    expect(entry).toHaveAttribute("aria-expanded", "false");
    expect(menu).toHaveAttribute("aria-expanded", "true");
  });
});

describe("compact header", () => {
  it("keeps search and Menú in the phone shortcuts and the account in its own sheet", async () => {
    stubSession({ authenticated: false });
    vi.stubGlobal("matchMedia", (query: string) => ({
      matches: query === "(max-width: 719px)",
      media: query,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    }));
    renderApp("/not-implemented");
    const banner = screen.getByRole("banner");
    await waitFor(() => expect(within(banner).getByRole("button", { name: "Menú" })).toBeInTheDocument());
    expect(await within(banner).findByRole("button", { name: "Entrar" })).toBeInTheDocument();
    expect(within(banner).queryByRole("navigation", { name: "Principal" })).not.toBeInTheDocument();
    expect(within(banner).queryByRole("button", { name: "Lanzamientos" })).not.toBeInTheDocument();
    expect(within(banner).queryByRole("link", { name: "Iniciar sesión" })).not.toBeInTheDocument();
    expect(within(banner).getByRole("link", { name: "Gameómetro · Inicio" })).toBeInTheDocument();
    expect(within(banner).getByRole("button", { name: "Buscar juegos" })).toHaveAttribute("aria-haspopup", "dialog");
  });
});
