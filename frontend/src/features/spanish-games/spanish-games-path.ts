/**
 * **Videojuegos españoles** (#614): five views of the games developed in Spain, each one an existing
 * discovery view read through the same scope. The section's own address is its Destacados.
 */
export const SPANISH_GAMES_PATH = "/videojuegos-espanoles";
export const SPANISH_UPCOMING_PATH = `${SPANISH_GAMES_PATH}/proximos`;
export const SPANISH_RELEASES_PATH = `${SPANISH_GAMES_PATH}/lanzamientos`;
export const SPANISH_CATALOGUE_PATH = `${SPANISH_GAMES_PATH}/catalogo`;
export const SPANISH_TOPOMETRO_PATH = `${SPANISH_GAMES_PATH}/topometro`;

export type SpanishGamesView = "featured" | "upcoming" | "releases" | "catalogue" | "topometro";

export type SpanishGamesDestination = { view: SpanishGamesView; label: string; path: string };

/** The section's views in reading order, shared by its own navigation and the header's. */
export const spanishGamesDestinations: readonly SpanishGamesDestination[] = [
  { view: "featured", label: "Destacados", path: SPANISH_GAMES_PATH },
  { view: "upcoming", label: "Próximos", path: SPANISH_UPCOMING_PATH },
  { view: "releases", label: "Lanzamientos", path: SPANISH_RELEASES_PATH },
  { view: "catalogue", label: "Catálogo", path: SPANISH_CATALOGUE_PATH },
  { view: "topometro", label: "TOPómetro", path: SPANISH_TOPOMETRO_PATH },
];

/** Whether a path is one of the section's views, for the header and a game page's way back. */
export function isSpanishGamesPath(pathname: string): boolean {
  return spanishGamesDestinations.some((destination) => destination.path === pathname);
}
