import { TopometroLogo } from "../shared/brand/brand-logo";

export function TopometroNavigationLabel({ scope }: { scope: string }) {
  return (
    <>
      <span className="sr-only">TOPómetro</span>
      <TopometroLogo className="navigation-topometro-logo" />{" "}
      <span className="navigation-row-readout">{scope}</span>
    </>
  );
}
