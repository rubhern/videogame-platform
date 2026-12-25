import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { platformCataloguePath, readPlatformCatalogueSearch, toPlatformGamesQuery } from "../platform-catalogue/platform-catalogue-search";
import { rankingDestination, readSpanishRankingFilters, readsSpanishYear } from "../rankings/ranking-search";
import { featuredSearchPath, isCanonicalFeaturedSearch, readFeaturedSearch } from "../releases/featured-search";
import { readReleasesSearch, releasesSearchPath, toReleasesQuery } from "../releases/releases-search";
import { spanishUpcomingPath } from "../upcoming-highlights/upcoming-highlights-path";
import { currentReleaseMonth, monthOfRange, monthRange, yearOfRange } from "./release-period";

const params = (query: string) => new URLSearchParams(query);

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  // Still December in UTC, already January in Madrid.
  vi.setSystemTime(new Date("2026-12-31T23:30:00Z"));
});

afterEach(() => vi.useRealTimers());

describe("Videojuegos españoles addresses (#614)", () => {
  it("opens Destacados on the current year and offers no week", () => {
    const opening = readFeaturedSearch(params(""), true);
    expect(opening).toEqual({ granularity: "year", period: null, spanish: true });
    expect(featuredSearchPath(opening)).toBe("/videojuegos-espanoles");
    expect(readFeaturedSearch(params("week=2026-W42"), true)).toEqual(opening);
    expect(readFeaturedSearch(params("granularity=week"), true)).toEqual(opening);
  });

  it.each([
    "/videojuegos-espanoles",
    "/videojuegos-espanoles?granularity=month",
    "/videojuegos-espanoles?month=2026-06",
    "/videojuegos-espanoles?month=2026-06&plataforma=playstation-5&genreId=adventure",
  ])("keeps %s as one canonical Destacados address", (path) => {
    const query = params(path.split("?")[1] ?? "");
    expect(featuredSearchPath(readFeaturedSearch(query, true))).toBe(path);
    expect(isCanonicalFeaturedSearch(query, true)).toBe(true);
  });

  it("leaves the general Destacados unaware of the section and its genre", () => {
    expect(readFeaturedSearch(params("genreId=adventure"))).toEqual({ granularity: "month", period: null });
  });

  it("opens Lanzamientos on the current Madrid month", () => {
    const opening = readReleasesSearch(params(""), true);
    expect(currentReleaseMonth()).toBe("2027-01");
    expect(opening).toMatchObject({ from: "2027-01-01", to: "2027-01-31", sort: "releaseDate", spanish: true });
    expect(releasesSearchPath(opening, {})).toBe("/videojuegos-espanoles/lanzamientos");
    expect(toReleasesQuery(opening)).toMatchObject({ from: "2027-01-01", to: "2027-01-31", spanishOnly: true });
  });

  it.each([
    ["month=2024-02", { from: "2024-02-01", to: "2024-02-29" }],
    ["year=1996", { from: "1996-01-01", to: "1996-12-31" }],
    ["month=2024-02&genreId=adventure&page=2", { from: "2024-02-01", to: "2024-02-29", genreId: "adventure", page: 2 }],
  ])("reads and writes the releases of ?%s", (query, expected) => {
    const search = readReleasesSearch(params(query), true);
    expect(search).toMatchObject(expected);
    expect(releasesSearchPath(search, {})).toBe(`/videojuegos-espanoles/lanzamientos?${query}`);
  });

  it("falls back to the current month for a period that is not one", () => {
    for (const query of ["month=2024-13", "month=0000-01", "year=24", "month=2024-02&year=2024"]) {
      expect(readReleasesSearch(params(query), true)).toMatchObject({ spanish: true });
    }
    expect(readReleasesSearch(params("month=2024-13"), true)).toMatchObject({ from: "2027-01-01" });
  });

  it("names whole months and years, and nothing else", () => {
    expect(monthRange("2026-02")).toEqual({ from: "2026-02-01", to: "2026-02-28" });
    expect(monthOfRange("2026-02-01", "2026-02-28")).toBe("2026-02");
    expect(monthOfRange("2026-02-01", "2026-02-27")).toBeNull();
    expect(yearOfRange("2026-01-01", "2026-12-31")).toBe("2026");
    expect(yearOfRange("2025-01-01", "2026-12-31")).toBeNull();
  });

  it("keeps the platform as a filter of the one Catálogo address", () => {
    const search = readPlatformCatalogueSearch(params("q=neva&genreIds=adventure"), true);
    expect(platformCataloguePath("nintendo-switch-2", search))
      .toBe("/videojuegos-espanoles/catalogo?q=neva&genreIds=adventure&plataforma=nintendo-switch-2");
    expect(platformCataloguePath("", search)).toBe("/videojuegos-espanoles/catalogo?q=neva&genreIds=adventure");
    expect(toPlatformGamesQuery(search, { platformIds: [] })).toMatchObject({ spanishOnly: true, q: "neva" });
    expect(toPlatformGamesQuery(search, { platformIds: [] })).not.toHaveProperty("platformIds");
  });

  it("makes the TOPómetro annual by naming the year, the current one included", () => {
    expect(readsSpanishYear(params(""))).toBe(false);
    expect(readsSpanishYear(params("year=2024"))).toBe(true);
    expect(readSpanishRankingFilters(params("year=2024&genreId=adventure"))).toEqual({ genre: "adventure", year: 2024, spanish: true });
    expect(readSpanishRankingFilters(params("year=2027"))).toEqual({ genre: undefined, year: undefined, spanish: true });
    expect(rankingDestination("igdb", undefined, false, { spanish: true })).toBe("/videojuegos-espanoles/topometro");
    expect(rankingDestination("igdb", undefined, true, { spanish: true })).toBe("/videojuegos-espanoles/topometro?year=2027");
    expect(rankingDestination("gameometro", "playstation-5", true, { spanish: true, year: 2024, genre: "adventure" }))
      .toBe("/videojuegos-espanoles/topometro?source=gameometro&plataforma=playstation-5&year=2024&genreId=adventure");
  });

  it("keeps the platform and genre of Próximos in its address", () => {
    expect(spanishUpcomingPath("")).toBe("/videojuegos-espanoles/proximos");
    expect(spanishUpcomingPath("playstation-5", "adventure"))
      .toBe("/videojuegos-espanoles/proximos?plataforma=playstation-5&genreId=adventure");
  });
});
