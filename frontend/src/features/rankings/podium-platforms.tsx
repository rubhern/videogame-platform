import { useQuery } from "@tanstack/react-query";
import { useId, useState } from "react";

import { gameDetailsQueryOptions } from "../game-details/game-details-api";
import { platformOptions } from "../ratings/personal-score";
import type { RankedGame } from "./game-ranking-view-model";

/** The ranking already names up to three platforms. Read a single game only for a longer list. */
export function PodiumPlatforms({ game }: { game: RankedGame }) {
  const [open, setOpen] = useState(false);
  const id = useId();
  const total = game.platforms.length + game.hiddenPlatformCount;
  const label = total === 1 ? "1 plataforma" : `${total} plataformas`;
  const details = useQuery({
    ...gameDetailsQueryOptions(game.gameId),
    enabled: open && game.hiddenPlatformCount > 0,
    staleTime: 60_000,
    retry: false,
  });
  const names = game.hiddenPlatformCount > 0 && details.data
    ? platformOptions(details.data, null)
    : game.platforms;

  return (
    <>
      <button
        aria-controls={id}
        aria-expanded={open}
        aria-label={`${label} de ${game.title}`}
        className="podium-platform-toggle"
        onClick={() => setOpen(!open)}
        type="button"
      >
        {label}
      </button>
      <div className="podium-platform-list" hidden={!open} id={id}>
        {names.map(platform => platform.name).join(" · ")}
        {open && details.isLoading ? <span role="status"> Cargando más plataformas…</span> : null}
        {details.isError && game.hiddenPlatformCount > 0 ? (
          <span role="status"> No se pudieron cargar todas.{" "}
            <button className="text-link" onClick={() => void details.refetch()} type="button">Reintentar</button>
          </span>
        ) : null}
      </div>
    </>
  );
}
