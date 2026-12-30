import { QueryClient } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import { AccountControl } from "./account-control";
import { AppProviders } from "./app-providers";
import { createInterestsSwitch } from "../features/platform-preferences/interests-switch";
import { MemoryRouter, Route, Routes } from "react-router-dom";

afterEach(() => vi.unstubAllGlobals());

function renderControl(path = "/") {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <AppProviders interests={createInterestsSwitch()} queryClient={queryClient}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="*" element={<AccountControl />} />
          <Route path="/mis-puntuaciones" element={<h1>Mis puntuaciones</h1>} />
        </Routes>
      </MemoryRouter>
    </AppProviders>,
  );
}

describe("header account control", () => {
  it("offers catalogue administration only to a session holding that capability", async () => {
    const user = userEvent.setup();
    vi.stubGlobal("fetch", vi.fn(async () => Response.json({ authenticated: true, csrfToken: "csrf" })));
    const player = renderControl();
    await user.click(await screen.findByRole("button", { name: "Mi cuenta" }));
    expect(screen.getByRole("link", { name: "Puntuaciones" })).toBeVisible();
    expect(screen.getByRole("link", { name: "Estadísticas" })).toHaveAttribute("href", "/mis-puntuaciones/estadisticas");
    // Managing preferred platforms is a persistent account action, apart from the discovery toggle.
    expect(screen.getByRole("link", { name: "Plataformas" })).toHaveAttribute("href", "/mis-plataformas");
    expect(screen.queryByRole("link", { name: "Panel de administrador" })).not.toBeInTheDocument();
    player.unmount();

    vi.stubGlobal("fetch", vi.fn(async () => Response.json({
      authenticated: true, csrfToken: "csrf", capabilities: ["catalogue_administration"],
    })));
    renderControl();
    await user.click(await screen.findByRole("button", { name: "Mi cuenta" }));
    expect(screen.getByRole("link", { name: "Panel de administrador" }))
      .toHaveAttribute("href", "/administracion/catalogo");
  });

  it("wears the player's own avatar, shared or not, and the generic figure without one", async () => {
    const user = userEvent.setup();
    const respond = (settings: () => Response) => vi.fn(async (input: RequestInfo | URL) => {
      const url = input instanceof Request ? input.url : String(input);
      return url.endsWith("/me/public-profile")
        ? settings()
        : Response.json({ authenticated: true, csrfToken: "csrf" });
    });
    const settings = { published: false, shareRatings: false, shareWishlist: false, shareAvatar: false };
    const chosen = (within: Element) => within.querySelector(".player-avatar");
    const reads = (fetched: ReturnType<typeof respond>) => fetched.mock.calls
      .filter(([input]) => (input instanceof Request ? input.url : String(input)).endsWith("/me/public-profile"));

    const answered = respond(() => Response.json({ ...settings, avatar: { motif: "robot", ground: "mint" } }));
    vi.stubGlobal("fetch", answered);
    const player = renderControl();
    const trigger = await screen.findByRole("button", { name: "Mi cuenta" });
    await waitFor(() => expect(chosen(trigger)).toHaveAttribute("data-ground", "mint"));
    await user.click(trigger);
    const profile = screen.getByRole("link", { name: "Mi perfil" });
    expect(chosen(profile)).toHaveAttribute("data-ground", "mint");
    // Opening the panel reuses what the trigger already read.
    expect(reads(answered)).toHaveLength(1);
    player.unmount();

    for (const settled of [() => Response.json(settings), () => new Response(null, { status: 503 })]) {
      const fetched = respond(settled);
      vi.stubGlobal("fetch", fetched);
      const generic = renderControl();
      const plain = await screen.findByRole("button", { name: "Mi cuenta" });
      await waitFor(() => expect(reads(fetched)).toHaveLength(1));
      expect(chosen(plain)).toBeNull();
      expect(plain.querySelector(".account-avatar")).toBeInTheDocument();
      generic.unmount();
    }
  });

  it("marks the exact account page and restores focus when reopening that page", async () => {
    const user = userEvent.setup();
    vi.stubGlobal("fetch", vi.fn(async () => Response.json({ authenticated: true, csrfToken: "csrf" })));
    renderControl("/mis-puntuaciones/estadisticas");
    const trigger = await screen.findByRole("button", { name: "Mi cuenta" });
    await user.click(trigger);
    const statistics = screen.getByRole("link", { name: "Estadísticas" });
    expect(statistics).toHaveAttribute("aria-current", "page");
    expect(screen.getByRole("link", { name: "Puntuaciones" })).not.toHaveAttribute("aria-current");
    statistics.focus();
    await user.keyboard("{Enter}");
    expect(trigger).toHaveAttribute("aria-expanded", "false");
    expect(trigger).toHaveFocus();
  });

  it("starts BFF navigation with the intended game for both account actions", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => Response.json({ authenticated: false })));
    renderControl("/games/game-1/a-game?platformId=pc&regionId=europe");
    const register = await screen.findByRole("link", { name: "Crear cuenta" });
    const registration = new URL(register.getAttribute("href") ?? "", "https://app.example");
    expect(registration.pathname).toBe("/auth/start");
    expect(registration.searchParams.get("returnTo")).toBe("/games/game-1/a-game?platformId=pc&regionId=europe");
    expect(registration.searchParams.get("intent")).toBe("register");
  });
  it("offers sign in and registration for an anonymous session", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => Response.json({ authenticated: false })),
    );

    renderControl();

    expect(await screen.findByRole("link", { name: "Iniciar sesión" })).toHaveAttribute("href", "/auth/start?returnTo=%2F");
    expect(screen.getByRole("link", { name: "Crear cuenta" })).toHaveAttribute("href", "/auth/start?returnTo=%2F&intent=register");
    expect(screen.queryByRole("link", { name: "Cerrar sesión" })).not.toBeInTheDocument();
    expect(screen.queryByText("Mi cuenta")).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Cerrar sesión" }),
    ).not.toBeInTheDocument();
  });

  it("exposes Mi cuenta and a CSRF-protected logout for an authenticated session", async () => {
    let authenticated = true;
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const request = input instanceof Request ? input : new Request(input);
      if (request.method === "POST") {
        authenticated = false;
        return new Response(null, { status: 204 });
      }
      return Response.json(
        authenticated
          ? { authenticated: true, csrfToken: "opaque-token" }
          : { authenticated: false },
      );
    });
    vi.stubGlobal("fetch", fetchMock);
    const assign = vi.fn();
    vi.stubGlobal("location", { ...window.location, assign });

    renderControl();

    const user = userEvent.setup();
    const trigger = await screen.findByRole("button", { name: "Mi cuenta" });
    expect(trigger).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByRole("link", { name: "Puntuaciones" })).not.toBeInTheDocument();

    await user.click(trigger);
    expect(trigger).toHaveAttribute("aria-expanded", "true");
    expect(screen.getByRole("link", { name: "Puntuaciones" })).toBeVisible();
    await user.keyboard("{Escape}");
    expect(trigger).toHaveFocus();
    expect(trigger).toHaveAttribute("aria-expanded", "false");

    await user.click(trigger);
    await user.click(screen.getByRole("button", { name: "Cerrar sesión" }));

    const logoutRequest = fetchMock.mock.calls
      .map((call) => call[0])
      .find(
        (input): input is Request =>
          input instanceof Request && input.method === "POST",
      );
    expect(logoutRequest).toBeDefined();
    expect(logoutRequest?.headers.get("X-CSRF-Token")).toBe("opaque-token");

    await waitFor(() =>
      expect(screen.queryByText("Mi cuenta")).not.toBeInTheDocument(),
    );
    // The browser then leaves through the BFF to end its identity-provider session too.
    expect(assign).toHaveBeenCalledExactlyOnceWith("/auth/logout");
  });

  it("stays signed in and offers a retry when the logout command fails", async () => {
    vi.stubGlobal("fetch", vi.fn(async (input: RequestInfo | URL) => {
      const request = input instanceof Request ? input : new Request(input);
      return request.method === "POST"
        ? new Response(null, { status: 403 })
        : Response.json({ authenticated: true, csrfToken: "opaque-token" });
    }));
    const assign = vi.fn();
    vi.stubGlobal("location", { ...window.location, assign });
    renderControl();
    const user = userEvent.setup();

    await user.click(await screen.findByRole("button", { name: "Mi cuenta" }));
    await user.click(screen.getByRole("button", { name: "Cerrar sesión" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("No se pudo cerrar la sesión");
    expect(screen.getByRole("button", { name: "Mi cuenta" })).toBeInTheDocument();
    expect(assign).not.toHaveBeenCalled();
  });

  it("navigates to personal ratings from the dropdown", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => Response.json({ authenticated: true, csrfToken: "opaque-token" })));
    const user = userEvent.setup();
    renderControl();

    await user.click(await screen.findByRole("button", { name: "Mi cuenta" }));
    await user.click(screen.getByRole("link", { name: "Puntuaciones" }));

    expect(screen.getByRole("heading", { name: "Mis puntuaciones" })).toBeVisible();
  });
});
