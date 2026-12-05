import { render, screen } from "@testing-library/react";
import { expect, it } from "vitest";

import { CatalogueCover } from "./catalogue-cover";

const cover = {
  kind: "provider" as const,
  url: "https://images.igdb.com/igdb/image/upload/t_cover_big_2x/co1.webp",
  alternativeText: "Portada de Juego",
  attribution: { label: "IGDB", sourceUrl: "https://www.igdb.com/games/juego" },
};

it("defers covers by default", () => {
  render(<CatalogueCover caption={false} cover={cover} />);
  const image = screen.getByRole("img", { name: "Portada de Juego" });
  expect(image).toHaveAttribute("loading", "lazy");
  expect(image).not.toHaveAttribute("fetchpriority");
});

it("fetches an opening-view cover first and never defers it", () => {
  render(<CatalogueCover caption={false} cover={cover} priority />);
  const image = screen.getByRole("img", { name: "Portada de Juego" });
  expect(image).toHaveAttribute("loading", "eager");
  expect(image).toHaveAttribute("fetchpriority", "high");
});
