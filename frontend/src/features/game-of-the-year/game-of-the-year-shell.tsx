import type { ReactNode } from "react";
import { useNavigate } from "react-router-dom";

import { AppSelect } from "../../shared/ui/app-select";
import { AwardEmblem } from "./award-marks";
import { gotyPath } from "./game-of-the-year-path";

/** The award and the edition's year, which the visitor changes in place. */
export function GameOfTheYearShell({ year, years, children }: {
  /** The edition on screen, or undefined while it is unknown. */
  year: number | undefined;
  years: readonly number[];
  children: ReactNode;
}) {
  const navigate = useNavigate();
  return (
    <div className="goty-page">
      <header className="page-container goty-head">
        <h1 className="goty-award">
          <AwardEmblem />
          <span className="sr-only">GOTY{year === undefined ? "" : ` ${year}`}, el Juego del Año de </span>
          The Game Awards
        </h1>
        {year === undefined || years.length === 0 ? null : (
          <AppSelect
            className="goty-years"
            icon="worldwide"
            label="Edición"
            onChange={(value) => { void navigate(gotyPath(Number(value), years[0])); }}
            options={years.map((option) => ({ value: String(option), label: String(option) }))}
            renderIcon={() => null}
            value={String(year)}
          />
        )}
      </header>
      {children}
    </div>
  );
}

/** The section's loading surface, at the height of the edition it announces. */
export function GameOfTheYearLoading() {
  return (
    <GameOfTheYearShell year={undefined} years={[]}>
      <p className="sr-only" role="status">Cargando el GOTY…</p>
      <div aria-hidden="true" className="page-container goty-lead">
        <span className="skeleton goty-loading-kicker" />
        <span className="skeleton goty-loading-title" />
        <span className="skeleton goty-loading-facts" />
      </div>
    </GameOfTheYearShell>
  );
}
