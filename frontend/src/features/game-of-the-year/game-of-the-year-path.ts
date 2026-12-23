/** The Game of the Year section on its newest edition; another edition adds its year. */
export const GOTY_PATH = "/goty";
export const GOTY_ROUTE = "goty/:year?";

const EDITION_PATH = /^\/goty(?:\/(20\d{2}))?$/;

/** The year a section path names, `undefined` on the newest edition, or null off the section. */
export function readGotyYear(pathname: string): number | undefined | null {
  const match = EDITION_PATH.exec(pathname);
  if (match === null) return null;
  return match[1] === undefined ? undefined : Number(match[1]);
}

/** An edition's one address: the newest is the section itself. */
export function gotyPath(year: number, newest: number | undefined): string {
  return year === newest ? GOTY_PATH : `${GOTY_PATH}/${year}`;
}
