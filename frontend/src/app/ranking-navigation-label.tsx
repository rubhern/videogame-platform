import { TopometroLogo } from "../shared/brand/brand-logo";

export function RankingNavigationLabel({ year, indieOnly }: { year: string | null; indieOnly: boolean }) {
  if (year !== null) {
    return (
      <>
        <span>Mejores {indieOnly ? "indies" : "juegos"} de</span>{" "}
        <span className="navigation-row-readout">{year}</span>
      </>
    );
  }
  return (
    <>
      <span className="sr-only">TOPómetro</span>
      <TopometroLogo className="navigation-topometro-logo" />
    </>
  );
}
