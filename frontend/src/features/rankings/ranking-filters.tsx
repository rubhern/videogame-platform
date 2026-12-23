import { useQuery } from "@tanstack/react-query";
import { useId, useState, type ReactNode } from "react";
import { useNavigate } from "react-router-dom";

import { AppSelect } from "../../shared/ui/app-select";
import { platformListQueryOptions } from "../platform-preferences/use-platform-preferences";
import { annualRankingYear, rankingDestination, type RankingFilters, type RankingSource } from "./ranking-search";
import { RankingIcon } from "./ranking-icon";

export function RankingFilterBar({ source, platformKey, platformSelector, annual, filters, years }: {
  source: RankingSource;
  platformKey: string | undefined;
  platformSelector: ReactNode;
  years: readonly number[];
  annual: boolean;
  filters: RankingFilters;
}) {
  const directory = useQuery(platformListQueryOptions());
  const genres = directory.data?.genres ?? [];
  const selected = genres.find((item) => item.genreId === filters.genre);
  const [expanded, setExpanded] = useState(false);
  const id = useId();
  const navigate = useNavigate();
  const current = Number(annualRankingYear());
  const year = annual ? filters.year ?? current : "";
  const path = (next: RankingFilters, yearly = annual) => rankingDestination(source, platformKey, yearly, next);
  return <div className="ranking-filter-bar" role="group" aria-label="Filtros del TOPómetro">
    {platformSelector}
    <button type="button" className="ranking-filter-toggle" aria-controls={id} aria-expanded={expanded}
      onClick={() => setExpanded(!expanded)}>
      <RankingIcon kind="filters" />
      <span><span className="sr-only">Año y género, </span>{year || "Histórico"} · {selected?.name ?? (filters.genre === "indie" ? "Indie" : filters.genre || "Género")}</span>
    </button>
    <div className="ranking-filter-options" id={id} data-expanded={expanded}>
      <AppSelect className="ranking-year" inlineLabel label="Año" icon="clock" value={String(year)}
        renderIcon={(value) => <RankingIcon kind={value ? "year" : "history"} />}
        options={[{ value: "", label: "Histórico" }, ...years.map((value) => ({ value: String(value), label: String(value) }))]}
        onChange={(option) => {
          const value = Number(option);
          void navigate(path({ ...filters, year: value && value !== current ? value : undefined }, !!value));
        }} />
      <AppSelect className="ranking-genre" inlineLabel label="Género" icon="title" value={filters.genre ?? ""}
        renderIcon={(value) => <RankingIcon kind={value || "genre"} />}
        options={[
          { value: "", label: "Todos los géneros" },
          ...(filters.genre && !selected ? [{ value: filters.genre, label: filters.genre === "indie" ? "Indie" : filters.genre }] : []),
          ...genres.map((genre) => ({ value: genre.genreId, label: genre.name })),
        ]}
        onChange={(value) => { void navigate(path({ ...filters, genre: value || undefined })); }} />
    </div>
    {directory.isError && <button className="text-link" type="button" onClick={() => void directory.refetch()}>Reintentar filtros</button>}
  </div>;
}
