import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";
import { Link } from "react-router-dom";

import { FeaturedArtFrame, FeaturedHeroArt } from "../features/releases/featured-art";
import { getNextYearHighlights, nextYearHighlightsQueryOptions } from "../features/releases/featured-releases-api";
import { featuredCardArt, featuredLeadArt } from "../features/releases/featured-releases-view-model";
import { msUntilNextMadridDay } from "../features/releases/period-timeline";
import { ReleaseOverflow } from "../features/releases/release-overflow";
import { ReleasesApiError } from "../features/releases/releases-api";
import { defaultReleasesSearch, releasesSearchPath } from "../features/releases/releases-search";
import { toReleaseListItem, type ReleaseListItem } from "../features/releases/releases-view-model";
import { WishlistActions, WishlistButton } from "../features/wishlist/wishlist-controls";
import { NeedleIcon } from "../shared/brand/needle-icon";
import { toWordmark } from "../shared/catalogue/title-wordmark";
import { useGameLinkState } from "../shared/navigation/use-game-link-state";
import { CatalogueCover } from "../shared/ui/catalogue-cover";
import { HeroTitle } from "../shared/ui/hero-title";

type Highlight = Awaited<ReturnType<typeof getNextYearHighlights>>["items"][number];

function ReleaseFacts({ game }: { game: ReleaseListItem }) {
  const [main, ...other] = game.releaseGroups;
  if (main === undefined) return null;
  return (
    <div className="next-year-facts">
      <p className="next-year-release">
        <span className="next-year-date" aria-hidden="true">{main.shortDate}</span>
        <span className="sr-only">{main.date}.{" "}</span>
        <span>{main.platforms.join(" · ")}</span>
      </p>
      {game.hiddenReleaseCount > 0 && (
        <ReleaseOverflow groups={other} hiddenReleaseCount={game.hiddenReleaseCount} title={game.title} />
      )}
    </div>
  );
}

function Lead({ item }: { item: Highlight }) {
  const game = toReleaseListItem(item);
  const wordmark = toWordmark(game.title);
  const { art, light: lightUrl } = featuredLeadArt(item);
  const linkState = useGameLinkState();
  return (
    <article aria-labelledby="next-year-lead-title" className="featured-hero next-year-hero">
      <FeaturedHeroArt art={art} lightUrl={lightUrl} />
      <div className="next-year-hero-copy">
        <p className="next-year-lead-label"><NeedleIcon className="next-year-needle" />El más esperado</p>
        <h2 className="next-year-wordmark" id="next-year-lead-title">
          <Link className="next-year-game-link" state={linkState} to={`/games/${game.gameId}/${game.slug}`}>
            {wordmark.main}
            {wordmark.sub !== null && <><span className="sr-only">{wordmark.delimiter} </span><span className="next-year-subtitle">{wordmark.sub}</span></>}
          </Link>
        </h2>
        <div className="next-year-hero-facts">
          <ReleaseFacts game={game} />
          <WishlistButton gameId={game.gameId} hero title={game.title} />
        </div>
      </div>
    </article>
  );
}

function HighlightItem({ item, layout }: { item: Highlight; layout: "card" | "row" }) {
  const game = toReleaseListItem(item);
  const to = `/games/${game.gameId}/${game.slug}`;
  const linkState = useGameLinkState();
  const row = layout === "row";
  return (
    <li className={row ? "next-year-row" : "next-year-card"}>
      {row ? (
        <CatalogueCover caption={false} cover={game.cover} linkState={linkState} to={to} />
      ) : (
        <div className="next-year-card-art" aria-hidden="true">
          <FeaturedArtFrame art={featuredCardArt(item)} scale="card" />
        </div>
      )}
      <div className="next-year-item-body">
        <div className="wishlist-title">
          <h3 className="next-year-item-title"><Link className="next-year-game-link" state={linkState} to={to}>{game.title}</Link></h3>
          <WishlistButton compact gameId={game.gameId} title={game.title} />
        </div>
        <ReleaseFacts game={game} />
      </div>
    </li>
  );
}

export function NextYearHighlightsPage() {
  const query = useQuery({ ...nextYearHighlightsQueryOptions, refetchOnWindowFocus: true });
  const queryClient = useQueryClient();
  useEffect(() => {
    // The browser only schedules the read. The new year always comes from the API.
    let timer: ReturnType<typeof setTimeout>;
    const schedule = () => {
      timer = setTimeout(() => {
        void queryClient.invalidateQueries({ queryKey: nextYearHighlightsQueryOptions.queryKey });
        schedule();
      }, msUntilNextMadridDay(new Date()) + 5_000);
    };
    schedule();
    return () => clearTimeout(timer);
  }, [queryClient]);
  const year = query.data?.window.from.slice(0, 4);
  const title = year === undefined ? "Los juegos más esperados" : `Más esperados de ${year}`;
  useEffect(() => {
    const previousTitle = document.title;
    document.title = `${title} · Gameómetro`;
    return () => { document.title = previousTitle; };
  }, [title]);

  const [lead, ...rest] = query.data?.items ?? [];
  const cards = rest.slice(0, 6);
  const rows = rest.slice(6);
  const explore = query.data === undefined ? null : releasesSearchPath(defaultReleasesSearch, {
    from: query.data.window.from,
    to: query.data.window.to,
    includeApproximateDates: true,
    sort: "hype",
  });
  const exploreLabel = `Ver todos los lanzamientos de ${year}`;
  const error = query.error;

  return (
    <section aria-labelledby="next-year-title" className="hero-page featured-page">
      <div className="page-container next-year-page">
        <div className="featured-heading"><HeroTitle id="next-year-title" title={title} /></div>
        {query.isPending && <p className="next-year-state" role="status">Cargando los juegos más esperados…</p>}
        {error && lead === undefined && (
          <div className="notice notice-danger next-year-state" role="alert">
            <h2>No se han podido cargar los juegos más esperados</h2>
            <button className="button" type="button" onClick={() => { void query.refetch(); }}>Reintentar</button>
            {error instanceof ReleasesApiError && error.correlationId && (
              <p className="notice-reference">Referencia para soporte: {error.correlationId}</p>
            )}
          </div>
        )}
        {query.isSuccess && lead === undefined && (
          <div className="notice notice-empty next-year-state">
            <h2>Aún no hay destacados para {year}</h2>
            <p>{query.data.selection.status === "popularity_unavailable"
              ? "Todavía no tenemos datos de interés para los lanzamientos de ese año."
              : "Todavía no tenemos lanzamientos que podamos destacar para ese año."}</p>
            {explore && <Link className="view-action" to={explore}>{exploreLabel} <span aria-hidden="true">→</span></Link>}
          </div>
        )}
        {lead && (
          <WishlistActions batches={[(query.data?.items ?? []).map(item => item.gameId)]}>
            <Lead key={lead.gameId} item={lead} />
            {(cards.length > 0 || explore !== null) && (
              <section aria-labelledby="next-year-more-title">
                <div className="next-year-more-heading">
                  <h2 id="next-year-more-title">{cards.length > 0 ? "Más juegos esperados" : "Explorar lanzamientos"}</h2>
                  {explore && <Link className="view-action" to={explore}>{exploreLabel} <span aria-hidden="true">→</span></Link>}
                </div>
                {cards.length > 0 && (
                  <ul aria-label="Tarjetas de juegos esperados" className="next-year-grid" role="list">
                    {cards.map(item => <HighlightItem key={item.gameId} item={item} layout="card" />)}
                  </ul>
                )}
                {rows.length > 0 && (
                  <ul aria-label="Resto de juegos esperados" className="next-year-rows" role="list">
                    {rows.map(item => <HighlightItem key={item.gameId} item={item} layout="row" />)}
                  </ul>
                )}
              </section>
            )}
          </WishlistActions>
        )}
      </div>
    </section>
  );
}
