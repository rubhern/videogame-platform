import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { reloadDocument } from "../shared/browser/navigate";
import { RouteError } from "./route-error";

vi.mock("../shared/browser/navigate", () => ({ reloadDocument: vi.fn(), assignLocation: vi.fn() }));

const robots = () => document.head.querySelector('meta[name="robots"]');

beforeEach(() => { vi.spyOn(console, "error").mockImplementation(() => undefined); });
afterEach(() => { vi.restoreAllMocks(); });

it("replaces a page whose module failed with a product notice crawlers do not index", async () => {
  const router = createMemoryRouter([{
    path: "/",
    lazy: () => Promise.reject(new TypeError("Failed to fetch dynamically imported module: /assets/build/page.js")),
    errorElement: <RouteError />,
    hydrateFallbackElement: <p>Cargando</p>,
  }]);
  const { unmount } = render(<RouterProvider router={router} />);

  expect(await screen.findByRole("heading", { level: 1, name: "No hemos podido abrir esta página" })).toBeVisible();
  expect(document.body).not.toHaveTextContent(/dynamically imported|Unexpected Application Error|assets/);
  expect(robots()).toHaveAttribute("content", "noindex");
  expect(screen.getByRole("link", { name: "Volver al inicio" })).toHaveAttribute("href", "/");

  await userEvent.click(screen.getByRole("button", { name: "Recargar la página" }));
  expect(reloadDocument).toHaveBeenCalledOnce();

  unmount();
  expect(robots()).toBeNull();
});
