import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { renderApp } from "../../test/render-app";
import type { PlayerAvatar, PublicProfileSettings } from "./public-profile-api";

const shared: PublicProfileSettings = {
  alias: "luna", revision: "6f1f0a52-1a52-4b52-9b52-0a526f1f0a52", published: true,
  shareRatings: true, shareWishlist: false, shareAvatar: true, avatar: { motif: "gem", ground: "coral" },
};

function withoutAvatar(settings: PublicProfileSettings): PublicProfileSettings {
  const rest = { ...settings, shareAvatar: false };
  delete rest.avatar;
  return rest;
}

/** Keeps the settings as the server would; `avatarStatus` makes every avatar write fail. */
function server(settings: PublicProfileSettings, avatarStatus = 200) {
  const writes: { method: string; path: string; body: unknown }[] = [];
  vi.stubGlobal("fetch", vi.fn<typeof fetch>().mockImplementation(async (input) => {
    const request = input as Request;
    const path = new URL(request.url).pathname.replace("/api/v1", "");
    if (path === "/session") return Response.json({ authenticated: true, csrfToken: "proof" });
    if (path === "/me/profile") return Response.json({ deletionAvailable: true });
    if (path.startsWith("/me/public-profile")) {
      if (request.method !== "GET") {
        const text = await request.text();
        const body: unknown = text ? JSON.parse(text) : null;
        writes.push({ method: request.method, path, body });
        if (path.endsWith("/avatar")) {
          if (avatarStatus !== 200) return Response.json({ code: "INTERNAL_ERROR" }, { status: avatarStatus });
          settings = request.method === "DELETE" ? withoutAvatar(settings)
            : { ...settings, avatar: body as PlayerAvatar };
        } else {
          settings = { ...settings, ...(body as object) };
        }
      }
      return Response.json(settings);
    }
    return Response.json({ code: "CATALOGUE_NOT_READY" }, { status: 503 });
  }));
  return writes;
}

const panel = async () => within(await screen.findByRole("region", { name: "Perfil público" }));

afterEach(() => vi.unstubAllGlobals());

describe("avatar settings", () => {
  it("saves a choice without sharing it or losing unsaved switches", async () => {
    const writes = server(withoutAvatar(shared));
    renderApp("/mi-perfil");
    const user = userEvent.setup();
    const sharing = await panel();
    await user.click(await sharing.findByRole("checkbox", { name: "Mostrar mis deseados" }));
    expect(sharing.getByRole("checkbox", { name: "Mostrar mi avatar" })).toBeDisabled();

    await user.click(sharing.getByRole("button", { name: "Elegir avatar" }));
    const picker = within(screen.getByRole("dialog", { name: "Tu avatar", hidden: true }));
    await user.click(picker.getByRole("radio", { name: "Robot", hidden: true }));
    await user.click(picker.getByRole("radio", { name: "Menta", hidden: true }));
    await user.click(picker.getByRole("button", { name: "Guardar avatar", hidden: true }));

    expect(await sharing.findByRole("img", { name: "Avatar: robot" })).toBeInTheDocument();
    expect(sharing.getByText(/^Solo lo ves tú/)).toBeInTheDocument();
    expect(sharing.getByRole("checkbox", { name: "Mostrar mis deseados" })).toBeChecked();
    await user.click(sharing.getByRole("checkbox", { name: "Mostrar mi avatar" }));
    await user.click(sharing.getByRole("button", { name: "Guardar" }));
    await waitFor(() => expect(writes).toHaveLength(2));
    expect(writes).toEqual([
      { method: "PUT", path: "/me/public-profile/avatar", body: { motif: "robot", ground: "mint" } },
      { method: "PUT", path: "/me/public-profile", body: {
        alias: "luna", revision: shared.revision, published: true, shareRatings: true, shareWishlist: true,
        shareAvatar: true,
      } },
    ]);
  });

  it("withdraws the sharing choice with the avatar, also from unsaved changes", async () => {
    const writes = server(shared);
    renderApp("/mi-perfil");
    const user = userEvent.setup();
    const sharing = await panel();
    await user.click(await sharing.findByRole("checkbox", { name: "Mostrar mis deseados" }));
    await user.click(sharing.getByRole("button", { name: "Quitar avatar" }));
    expect(await sharing.findByRole("button", { name: "Elegir avatar" })).toHaveFocus();
    expect(sharing.getByRole("checkbox", { name: "Mostrar mi avatar" })).not.toBeChecked();
    await user.click(sharing.getByRole("button", { name: "Guardar" }));
    await waitFor(() => expect(writes).toHaveLength(2));
    expect(writes[1]?.body).toMatchObject({ shareWishlist: true, shareAvatar: false });
  });

  it("clears the avatar switch when the profile becomes private", async () => {
    const writes = server(shared);
    renderApp("/mi-perfil");
    const sharing = await panel();
    await userEvent.click(await sharing.findByRole("button", { name: "Hacer privado" }));
    await waitFor(() => expect(writes).toHaveLength(1));
    expect(writes[0]?.body).toMatchObject({ published: false, shareAvatar: false });
    expect(writes[0]?.body).not.toHaveProperty("avatar");
  });

  it("keeps the choice open and the saved avatar in place when saving fails", async () => {
    server(shared, 503);
    renderApp("/mi-perfil");
    const user = userEvent.setup();
    const sharing = await panel();
    await user.click(await sharing.findByRole("button", { name: "Cambiar avatar" }));
    const picker = within(screen.getByRole("dialog", { name: "Tu avatar", hidden: true }));
    await user.click(picker.getByRole("radio", { name: "Llave", hidden: true }));
    await user.click(picker.getByRole("button", { name: "Guardar avatar", hidden: true }));
    expect(await picker.findByText("No se pudo guardar el avatar. Inténtalo de nuevo.")).toBeInTheDocument();
    expect(picker.getByRole("radio", { name: "Llave", hidden: true })).toBeChecked();
    expect(sharing.getByRole("img", { name: "Avatar: gema" })).toBeInTheDocument();
  });
});
