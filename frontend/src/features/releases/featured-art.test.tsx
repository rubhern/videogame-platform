import { fireEvent, render } from "@testing-library/react";
import { expect, it } from "vitest";

import { FeaturedArtFrame } from "./featured-art";
import type { FeaturedArt } from "./featured-releases-view-model";

const artwork: FeaturedArt = {
  kind: "artwork",
  presentation: "fill",
  url: "https://images.igdb.com/igdb/image/upload/t_1080p/art.webp",
  compactUrl: "https://images.igdb.com/igdb/image/upload/t_720p/art.webp",
  alt: "Arte de Juego",
};

function image(container: HTMLElement) {
  const element = container.querySelector("img");
  if (element === null) throw new Error("No featured image rendered.");
  return element;
}

it("lets a phone take the compact hero rendition and fetches the hero first", () => {
  const { container } = render(<FeaturedArtFrame art={[artwork]} scale="hero" />);
  const hero = image(container);
  expect(hero).toHaveAttribute("src", artwork.url);
  expect(hero).toHaveAttribute("srcset", `${artwork.compactUrl} 1280w, ${artwork.url} 1920w`);
  expect(hero).toHaveAttribute("sizes", "100vw");
  expect(hero).toHaveAttribute("fetchpriority", "high");
  expect(hero).toHaveAttribute("loading", "eager");
});

it("keeps cards lazy, compact and at normal priority", () => {
  const { container } = render(<FeaturedArtFrame art={[artwork]} scale="card" />);
  const card = image(container);
  expect(card).toHaveAttribute("src", artwork.compactUrl);
  expect(card).not.toHaveAttribute("srcset");
  expect(card).not.toHaveAttribute("fetchpriority");
  expect(card).toHaveAttribute("loading", "lazy");
});

it("lights a contained hero only with the image the browser already chose", () => {
  const cover: FeaturedArt = { ...artwork, kind: "cover", presentation: "contain", compactUrl: artwork.url };
  const { container } = render(<FeaturedArtFrame art={[cover]} scale="hero" />);
  const frame = container.firstElementChild as HTMLElement;
  expect(image(container)).not.toHaveAttribute("srcset");
  expect(frame.style.getPropertyValue("--art")).toBe("");
  fireEvent.load(image(container));
  expect(frame.style.getPropertyValue("--art")).toBe(`url(${JSON.stringify(cover.url)})`);
});
