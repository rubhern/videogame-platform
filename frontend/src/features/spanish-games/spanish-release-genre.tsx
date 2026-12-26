import { useQuery } from "@tanstack/react-query";
import { useNavigate } from "react-router-dom";

import { AppSelect } from "../../shared/ui/app-select";
import { platformListQueryOptions } from "../platform-preferences/use-platform-preferences";
import { RankingIcon } from "../rankings/ranking-icon";

/** One product genre for the section's Lanzamientos, beside the explorer's own facets. */
export function SpanishReleaseGenre({ genreId, pathFor, state }: {
  genreId: string | undefined;
  pathFor: (genreId: string) => string;
  /** History state every change keeps, such as the day bar's frame. */
  state?: unknown;
}) {
  const navigate = useNavigate();
  const genres = useQuery(platformListQueryOptions()).data?.genres ?? [];
  const unknown = genreId !== undefined && !genres.some((genre) => genre.genreId === genreId);
  return (
    <AppSelect
      className="release-filter-select"
      icon="title"
      inlineLabel
      label="Género"
      onChange={(value) => { void navigate(pathFor(value), { preventScrollReset: true, state }); }}
      options={[
        { value: "", label: "Todos" },
        ...(unknown ? [{ value: genreId, label: genreId }] : []),
        ...genres.map((genre) => ({ value: genre.genreId, label: genre.name })),
      ]}
      renderIcon={(value) => <RankingIcon kind={value || "genre"} />}
      value={genreId ?? ""}
    />
  );
}
