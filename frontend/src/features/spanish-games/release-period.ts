const MONTH = /^(?!0000)\d{4}-(0[1-9]|1[0-2])$/;
const YEAR = /^(?!0000)\d{4}$/;

export type ReleasePeriodRange = { from: string; to: string };

const madridMonth = new Intl.DateTimeFormat("en-CA", {
  year: "numeric", month: "2-digit", timeZone: "Europe/Madrid",
});

/** The month Lanzamientos opens on. The API still evaluates every date with its own trusted day. */
export function currentReleaseMonth(): string {
  const parts = new Map(madridMonth.formatToParts(new Date()).map(({ type, value }) => [type, value]));
  return `${parts.get("year") ?? ""}-${parts.get("month") ?? ""}`;
}

export function isReleaseMonth(value: string | null): value is string {
  return value !== null && MONTH.test(value);
}

export function isReleaseYear(value: string | null): value is string {
  return value !== null && YEAR.test(value);
}

/** The month's first and last calendar days, both inclusive. */
export function monthRange(month: string): ReleasePeriodRange {
  const [year = 0, number = 0] = month.split("-").map(Number);
  // Day 0 of the next month; setUTCFullYear keeps the first centuries as they are written.
  const last = new Date(0);
  last.setUTCFullYear(year, number, 0);
  return { from: `${month}-01`, to: `${month}-${String(last.getUTCDate()).padStart(2, "0")}` };
}

export function yearRange(year: string): ReleasePeriodRange {
  return { from: `${year}-01-01`, to: `${year}-12-31` };
}

/** The whole month a range is, or null for any other range. */
export function monthOfRange(from: string, to: string): string | null {
  const month = from.slice(0, 7);
  return isReleaseMonth(month) && monthRange(month).from === from && monthRange(month).to === to ? month : null;
}

/** The whole calendar year a range is, or null for any other range. */
export function yearOfRange(from: string, to: string): string | null {
  const year = from.slice(0, 4);
  return from === `${year}-01-01` && to === `${year}-12-31` ? year : null;
}
