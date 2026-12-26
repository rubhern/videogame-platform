import { Link, useNavigate } from "react-router-dom";

import { AppSelect } from "../../shared/ui/app-select";
import { allPlatforms } from "../platforms/platform-context";
import { readPlatformCatalogueSearch } from "../platform-catalogue/platform-catalogue-search";
import { usePlatformGamesQuery } from "../platform-catalogue/use-platform-games-query";
import { ChevronIcon } from "../releases/featured-icons";
import { formatMonth, shiftMonth } from "../releases/release-calendar-model";
import { releasesSearchPath, type ReleasesSearch } from "../releases/releases-search";
import { currentReleaseMonth, monthRange, yearOfRange, yearRange } from "./release-period";
import { useCurrentInSight } from "./use-current-in-sight";

/** The whole Catálogo, whose known years bound the ones offered here; it is that view's own read. */
const catalogue = readPlatformCatalogueSearch(new URLSearchParams(), true);

const monthName = new Intl.DateTimeFormat("es-ES", { month: "short", timeZone: "UTC" });
const MONTHS = Array.from({ length: 12 }, (_, index) => ({
  number: String(index + 1).padStart(2, "0"),
  label: monthName.format(new Date(Date.UTC(2026, index, 1))).replace(".", ""),
}));

type Direction = "previous" | "next";

/**
 * The months of the section's Lanzamientos: a year, its twelve months and the year as a whole,
 * with steps to the months around the one shown. Unlike the release calendar it reaches back as
 * far as the catalogue's first Spanish game. Every choice is a link and keeps the filters.
 */
export function SpanishReleasePeriods({ search }: { search: ReleasesSearch }) {
  const navigate = useNavigate();
  const known = usePlatformGamesQuery(catalogue, allPlatforms).data?.years ?? null;
  const from = search.from ?? monthRange(currentReleaseMonth()).from;
  const to = search.to ?? monthRange(currentReleaseMonth()).to;
  const month = from.slice(0, 7);
  const year = from.slice(0, 4);
  const wholeYear = yearOfRange(from, to) !== null;
  const months = useCurrentInSight<HTMLUListElement>(`${from}|${to}`);
  const thisMonth = currentReleaseMonth();
  const current = Number(thisMonth.slice(0, 4));
  const first = Math.min(known?.earliest ?? current - 1, Number(year));
  const last = Math.max(known?.latest ?? current + 1, current, Number(year));
  const years = Array.from({ length: last - first + 1 }, (_, index) => String(last - index));

  const pathFor = (range: { from: string; to: string }) => releasesSearchPath(search, { ...range, page: 1 });

  function step(direction: Direction) {
    const offset = direction === "previous" ? -1 : 1;
    const target = wholeYear ? String(Number(year) + offset) : shiftMonth(month, offset);
    const word = `${wholeYear ? "Año" : "Mes"} ${direction === "previous" ? "anterior" : "siguiente"}`;
    if (target === null || !years.includes(target.slice(0, 4))) {
      return (
        <span aria-disabled="true" aria-label={word} role="link"
          className="featured-period-step featured-period-step-disabled">
          <ChevronIcon direction={direction} />
        </span>
      );
    }
    return (
      <Link aria-label={`${word}: ${wholeYear ? target : formatMonth(target)}`} className="featured-period-step"
        preventScrollReset to={pathFor(wholeYear ? yearRange(target) : monthRange(target))}>
        <ChevronIcon direction={direction} />
      </Link>
    );
  }

  return (
    <nav aria-label="Mes y año de los lanzamientos" className="spanish-release-periods">
      <div className="spanish-release-period">
        {step("previous")}
        <p className="spanish-release-period-name">{wholeYear ? year : formatMonth(month)}</p>
        {step("next")}
        <AppSelect
          className="spanish-release-year"
          icon="clock"
          inlineLabel
          label="Año"
          onChange={(value) => {
            const range = wholeYear ? yearRange(value) : monthRange(`${value}-${month.slice(5)}`);
            void navigate(pathFor(range), { preventScrollReset: true });
          }}
          options={years.map((value) => ({ value, label: value }))}
          value={year}
        />
        {month === thisMonth && !wholeYear ? null : (
          <Link className="featured-period-current" preventScrollReset to={pathFor(monthRange(thisMonth))}>
            Mes actual
          </Link>
        )}
      </div>
      <ul className="spanish-release-months" ref={months}>
        <li>
          <Link aria-current={wholeYear ? "true" : undefined} className="calendar-month-chip"
            preventScrollReset to={pathFor(yearRange(year))}>
            Todo {year}
          </Link>
        </li>
        {MONTHS.map(({ number, label }) => (
          <li key={number}>
            <Link aria-current={!wholeYear && month === `${year}-${number}` ? "true" : undefined}
              aria-label={formatMonth(`${year}-${number}`)} className="calendar-month-chip"
              preventScrollReset to={pathFor(monthRange(`${year}-${number}`))}>
              {label}
            </Link>
          </li>
        ))}
      </ul>
    </nav>
  );
}
