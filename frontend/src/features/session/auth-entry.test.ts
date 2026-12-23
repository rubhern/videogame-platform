import { describe, expect, it } from "vitest";
import { authenticationStartUrl, safeReturnTo } from "./auth-entry";

describe("account entry navigation", () => {
  it.each(["/goty", "/goty/2024", "/topometro/mejores-del-ano?source=gameometro&plataforma=windows-pc", "/lanzamientos/destacados", "/lanzamientos/destacados?week=2026-W42", "/lanzamientos/destacados?month=2026-10", "/lanzamientos/destacados?granularity=month", "/", "/?inicio=2026-11&fecha=2026-11-21&plataforma=ps5", "/?view=upcoming&weeks=4", "/search?q=Final+Fantasy&page=2", "/mis-puntuaciones", "/mis-puntuaciones/estadisticas", "/administracion/catalogo?tab=cobertura&year=1997&month=12", "/?week=2026-W42", "/lanzamientos?from=2026-10-01&to=2026-10-31&sort=hype", "/lanzamientos/calendario?month=2026-11&day=2026-11-13&platformIds=pc", "/mis-plataformas", "/games/game-1/a-game?platformId=pc&regionId=europe"])("preserves %s", (path) => {
    expect(safeReturnTo(path)).toBe(path);
    expect(new URL(authenticationStartUrl(path), "https://app.example").searchParams.get("returnTo")).toBe(path);
  });
  it.each(["/goty?year=2024", "/goty/latest", "/lanzamientos/destacados?redirect=evil", "/lanzamientos/destacados?month=%250d", "https://evil.example", "//evil.example", "/\\evil.example", "/%2f%2fevil.example", "/games/../auth/start", "/auth/start", "/api/v1/session", "/login", "/search?redirect=https://evil.example", "/search?q=%0d%0aLocation:evil", "/search?q=%250d", "/search#evil", "/search?q=%5cevil", "/search?q=" + "a".repeat(2048), "/bienvenida", "/mis-puntuaciones/estadisticas?userId=bob", "/mis-plataformas?platformIds=pc"])("falls back safely for %s", (path) => {
    expect(safeReturnTo(path)).toBe("/");
  });
  it("marks registration intent without creating a second identity flow", () => {
    const url = new URL(authenticationStartUrl("/search?q=zelda", true), "https://app.example");
    expect(url.pathname).toBe("/auth/start");
    const params = url.searchParams;
    expect(params.get("intent")).toBe("register");
    expect(params.get("returnTo")).toBe("/search?q=zelda");
  });
});
