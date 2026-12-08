import { useQuery } from "@tanstack/react-query";
import { nextYearHighlightsQueryOptions } from "../features/releases/featured-releases-api";

/** Read the year only while the menu is open. The annual page reuses the same response. */
export function NextYearNavigationLabel({ label }: { label: string }) {
  const year = useQuery({
    ...nextYearHighlightsQueryOptions,
    staleTime: 60_000,
    select: (data) => data?.window?.from.slice(0, 4),
  }).data;

  return (
    <>
      <span>{label}</span>
      {year && <>{" "}<span className="release-navigation-year">{year}</span></>}
    </>
  );
}
