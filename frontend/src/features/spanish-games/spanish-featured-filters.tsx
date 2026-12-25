import { useQuery } from "@tanstack/react-query";
import { Link, useNavigate } from "react-router-dom";

import { AppSelect } from "../../shared/ui/app-select";
import { PlatformSwitcher } from "../platform-catalogue/platform-switcher";
import type { InterestMode } from "../platform-preferences/interests";
import { useInterestsSwitch } from "../platform-preferences/interests-switch";
import { platformListQueryOptions, useInterests } from "../platform-preferences/use-platform-preferences";
import { otherPlatforms, type PlatformContext } from "../platforms/platform-context";
import { RankingIcon } from "../rankings/ranking-icon";
import { featuredSearchPath, type FeaturedSearch } from "../releases/featured-search";

/** The period's search without a platform, a genre or both; absent keys keep the URL clean. */
function narrowed(search: FeaturedSearch, platform: string | undefined, genreId: string | undefined): FeaturedSearch {
  return {
    granularity: search.granularity,
    period: search.period,
    spanish: true,
    ...(platform ? { platform } : {}),
    ...(genreId ? { genreId } : {}),
  };
}

/**
 * Platform and genre for the section's Destacados. Preferred platforms apply here as they do in
 * Destacados, so the platform control shows them and is where they are set aside.
 */
export function SpanishFeaturedFilters({
  search,
  platform,
  interestsMode,
}: {
  search: FeaturedSearch;
  platform: PlatformContext | null;
  interestsMode: InterestMode;
}) {
  const navigate = useNavigate();
  const interests = useInterests();
  const interestsSwitch = useInterestsSwitch();
  const directory = useQuery(platformListQueryOptions());
  const genres = directory.data?.genres ?? [];
  const { genreId } = search;
  const unknownGenre = genreId !== undefined && !genres.some((genre) => genre.genreId === genreId);

  return (
    <div aria-label="Filtros de videojuegos españoles" className="ranking-filter-bar spanish-games-filters" role="group">
      <PlatformSwitcher
        current={platform}
        filters={{
          current: platform !== null ? null : interestsMode === "on" ? "preferred" : "all",
          preferredAvailable: interests.status === "ready",
          onChange: (choice) => {
            interestsSwitch.set(choice === "preferred");
            void navigate(featuredSearchPath(narrowed(search, undefined, genreId)), { preventScrollReset: true });
          },
        }}
        others={directory.data === undefined ? null : otherPlatforms(directory.data.items)}
        pathFor={(option) => featuredSearchPath(narrowed(search, option.key, genreId))}
        showMark
      />
      <AppSelect
        icon="title"
        inlineLabel
        label="Género"
        onChange={(value) => {
          void navigate(featuredSearchPath(narrowed(search, search.platform, value)), { preventScrollReset: true });
        }}
        options={[
          { value: "", label: "Todos los géneros" },
          ...(unknownGenre ? [{ value: genreId, label: genreId }] : []),
          ...genres.map((genre) => ({ value: genre.genreId, label: genre.name })),
        ]}
        renderIcon={(value) => <RankingIcon kind={value || "genre"} />}
        value={genreId ?? ""}
      />
      {platform === null && genreId === undefined ? null : (
        <Link className="text-link" preventScrollReset to={featuredSearchPath(narrowed(search, undefined, undefined))}>
          Limpiar filtros
        </Link>
      )}
    </div>
  );
}
