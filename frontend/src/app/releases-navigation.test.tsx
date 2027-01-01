import { act, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { render } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { NavigationMenu } from "./navigation-menu";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { nextYearHighlightsQueryOptions } from "../features/releases/featured-releases-api";

function Navigation() {
  return <><NavigationMenu /><h1>Outside</h1><button>Next control</button></>;
}
function renderNavigation(path: string) {
  const router = createMemoryRouter([{ path: "*", element: <Navigation /> }], { initialEntries: [path] });
  const queryClient = new QueryClient();
  queryClient.setQueryData(nextYearHighlightsQueryOptions.queryKey, { window: { from: "2027-01-01" } });
  render(<QueryClientProvider client={queryClient}><RouterProvider router={router} /></QueryClientProvider>);
  return { router };
}

afterEach(() => { vi.useRealTimers(); });

it.each([
  ["2026-12-31T23:00:00Z", 2026, "?year=2026", "?year=2026&genreId=indie"],
  ["2027-05-31T21:59:59Z", 2026, "?year=2026", "?year=2026&genreId=indie"],
  ["2027-05-31T22:00:00Z", 2027, "", "?indie=true"],
] as const)("links both rankings to the Madrid edition at %s", async (instant, year, general, indie) => {
  vi.setSystemTime(new Date(instant));
  const user = userEvent.setup();
  const path = "/topometro/mejores-del-ano";
  renderNavigation(path + indie);
  await user.click(screen.getByRole("button", { name: "Menú" }));
  expect(screen.getByRole("link", { name: `Mejores juegos de ${year}` })).toHaveAttribute("href", path + general);
  const selected = screen.getByRole("link", { name: `Mejores indies de ${year}` });
  expect(selected).toHaveAttribute("href", path + indie);
  expect(selected).toHaveAttribute("aria-current", "page");
});

it.each([
  ["/topometro?source=gameometro", "Lo mejor", "TOPómetro"],
  ["/topometro/mejores-del-ano", "Lo mejor", /^Mejores juegos de \d{4}$/],
  ["/topometro/mejores-del-ano?source=gameometro&indie=true", "Lo mejor", /^Mejores indies de \d{4}$/],
  ["/goty", "Lo mejor", "GOTY"],
  ["/plataformas", "Plataformas", "Ver todas las plataformas"],
  ["/lanzamientos/destacados?month=2026-10#indies", "Lanzamientos", "Destacados"],
  ["/lanzamientos/destacados/mas-esperados", "Lanzamientos", /Más esperados.*2027/],
  ["/videojuegos-espanoles?month=2026-06", "Videojuegos españoles", "Destacados de videojuegos españoles"],
  ["/videojuegos-espanoles/catalogo?q=neva", "Videojuegos españoles", "Catálogo de videojuegos españoles"],
] as const)("marks %s current in its own section only", async (path, section, destination) => {
  const user = userEvent.setup();
  vi.setSystemTime(new Date("2026-06-01T00:00:00+02:00"));
  renderNavigation(path);
  await user.click(screen.getByRole("button", { name: "Menú" }));
  const nav = screen.getByRole("navigation", { name: "Principal" });
  const heading = within(nav).getByRole("heading", { name: section });
  expect(heading).toHaveAttribute("aria-current", "true");
  expect(within(nav).getAllByRole("heading").filter(item => item.hasAttribute("aria-current"))).toEqual([heading]);
  const selected = within(nav).getByRole("link", { name: destination });
  expect(selected).toHaveAttribute("aria-current", "page");
  expect(within(nav).getAllByRole("link").filter(link => link.hasAttribute("aria-current"))).toEqual([selected]);
});

it("closes after navigation, including history and a same-page selection, and preserves explorer filters", async () => {
  const user = userEvent.setup();
  const { router } = renderNavigation("/lanzamientos?sort=releaseDate&platformIds=pc&page=2");
  const getTrigger = () => screen.getByRole("button", { name: "Menú" });
  await user.click(getTrigger());
  const explore = screen.getByRole("link", { name: "Explorar" });
  expect(explore).toHaveAttribute("href", "/lanzamientos?sort=releaseDate&platformIds=pc");
  expect(explore).toHaveAttribute("aria-current", "page");
  await user.click(explore);
  expect(getTrigger()).toHaveAttribute("aria-expanded", "false");
  expect(getTrigger()).toHaveFocus();
  await user.click(getTrigger());
  await user.click(screen.getByRole("link", { name: "Explorar" }));
  expect(getTrigger()).toHaveAttribute("aria-expanded", "false");
  await user.click(getTrigger());
  await act(() => router.navigate("/not-implemented"));
  expect(getTrigger()).toHaveAttribute("aria-expanded", "false");
  expect(getTrigger()).not.toHaveAttribute("aria-current");
  await user.click(getTrigger());
  await act(() => router.navigate(-1));
  expect(getTrigger()).toHaveAttribute("aria-expanded", "false");
});

it("offers only the four direct platform catalogues and the index, with keyboard dismissal", async () => {
  const user = userEvent.setup();
  const { router } = renderNavigation("/plataformas/playstation-5/topometro");
  const trigger = screen.getByRole("button", { name: "Menú" });
  await user.click(trigger);
  expect(screen.getByRole("heading", { name: "Plataformas" })).toHaveAttribute("aria-current", "true");
  const first = screen.getByRole("link", { name: "Nintendo Switch 2" });
  first.focus();
  expect(first).toHaveAttribute("href", "/plataformas/nintendo-switch-2/catalogo");
  expect(screen.getByRole("link", { name: "PlayStation 5" })).toHaveAttribute("href", "/plataformas/playstation-5/catalogo");
  expect(screen.getByRole("link", { name: "Xbox Series X|S" })).toHaveAttribute("href", "/plataformas/xbox-series-x-s/catalogo");
  expect(screen.getByRole("link", { name: "Windows PC" })).toHaveAttribute("href", "/plataformas/windows-pc/catalogo");
  expect(screen.getByRole("link", { name: "Ver todas las plataformas" })).toHaveAttribute("href", "/plataformas");
  await user.keyboard("{Escape}");
  expect(trigger).toHaveFocus();
  expect(trigger).toHaveAttribute("aria-expanded", "false");
  await user.click(trigger);
  await user.click(screen.getByRole("heading", { name: "Outside" }));
  expect(trigger).toHaveAttribute("aria-expanded", "false");
  await user.click(trigger);
  await user.click(screen.getByRole("link", { name: "Windows PC" }));
  expect(router.state.location.pathname).toBe("/plataformas/windows-pc/catalogo");
  expect(trigger).toHaveAttribute("aria-expanded", "false");
  await user.click(trigger);
  expect(screen.getByRole("link", { name: "Windows PC" })).toHaveAttribute("aria-current", "page");
  expect(screen.getByRole("link", { name: "Ver todas las plataformas" })).not.toHaveAttribute("aria-current");
  await act(() => router.navigate(-1));
  expect(trigger).toHaveAttribute("aria-expanded", "false");
});
