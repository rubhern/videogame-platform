import { useQuery } from "@tanstack/react-query";
import { useEffect, useRef } from "react";
import { Link, Navigate, useLocation, useSearchParams } from "react-router-dom";

import { NeedleIcon } from "../../shared/brand/needle-icon";
import { PlatformMarks, type PlatformMark } from "../../shared/catalogue/platform-marks";
import { platformIcon } from "../../shared/catalogue/taxonomy-icons";
import { useGameLinkState } from "../../shared/navigation/use-game-link-state";
import { CatalogueCover } from "../../shared/ui/catalogue-cover";
import { GameStateButton } from "../library/game-state-button";
import { useGameStates, type GameStates } from "../library/use-game-states";
import { PlatformSwitcher } from "../platform-catalogue/platform-switcher";
import { resolvePlatformFilter } from "../platform-preferences/interests";
import { useInterestsSwitch } from "../platform-preferences/interests-switch";
import { useInterests, usePlatformList } from "../platform-preferences/use-platform-preferences";
import { otherPlatforms, resolvePlatformContext } from "../platforms/platform-context";
import { FeaturedArtFrame } from "../releases/featured-art";
import { toReleaseHighlights } from "../releases/featured-releases-view-model";
import { DEFAULT_FEATURED_GRANULARITY, featuredSearchPath } from "../releases/featured-search";
import { useMadridDay } from "../releases/madrid-day";
import { calendarSearchPath, defaultCalendarSearch } from "../releases/release-calendar-search";
import type { ReleasePage, ReleasesApiError } from "../releases/releases-api";
import type { ReleaseContextGroup, ReleaseListItem } from "../releases/releases-view-model";
import { authenticationStartUrl } from "../session/auth-entry";
import { WishlistActions, WishlistButton } from "../wishlist/wishlist-controls";
import { homeSearchPath, readHomeSearch } from "./home-path";
import { byReleaseDay, homeReleasesQueryOptions, recentArrivals } from "./home-releases";
import { HomeNotice, HomeSectionHead, PreviewBoundary } from "./home-section";

type Selection = ReturnType<typeof toReleaseHighlights>;
type Highlight = Selection["items"][number];

function platformMarks(group: ReleaseContextGroup): PlatformMark[] {
  return group.platforms.map((name, index) => {
    const id = group.platformIds[index] ?? "";
    return { key: id === "" ? `${name}-${index}` : id, name, icon: platformIcon(id, name) };
  });
}

function ArrivalAction({ game, library }: { game: ReleaseListItem; library: GameStates }) {
  const location = useLocation();
  if (library.csrfToken === null) {
    return (
      <a className="library-cover-action" aria-label={`Añadir ${game.title} a Mis juegos (iniciar sesión)`}
        href={authenticationStartUrl(location.pathname + location.search)} title="Añadir a Mis juegos">
        <span aria-hidden="true">+</span>
      </a>
    );
  }
  if (library.failed) return null;
  return (
    <GameStateButton cover gameId={game.gameId} title={game.title} released
      state={library.states === null ? undefined : library.states.get(game.gameId) ?? null}
      csrfToken={library.csrfToken} />
  );
}

function HomeHighlightCard({ item, library }: {
  item: ReleaseListItem & { stage?: string | null };
  library?: GameStates;
}) {
  const linkState = useGameLinkState();
  const gamePath = `/games/${item.gameId}/${item.slug}`;
  const [group] = item.releaseGroups;
  return (
    <article className="home-more-card">
      <div className="home-more-media">
        <CatalogueCover caption={false} cover={item.cover} to={gamePath} linkState={linkState} />
        {library
          ? <ArrivalAction game={item} library={library} />
          : <WishlistButton compact gameId={item.gameId} title={item.title} />}
      </div>
      <h3 className="home-more-title">
        <Link state={linkState} title={item.title} to={gamePath}>{item.title}</Link>
      </h3>
      {library && group ? (
        <p className="home-arrival-meta">
          <span title={group.date}>{group.day ? group.shortDate.replace(/ [0-9]{4}$/, "") : group.shortDate}</span>
          {item.genres[0] && ` · ${item.genres[0].name}`}
        </p>
      ) : group && (
        <>
          <p className="home-more-date">
            {group.shortDate}
            {item.stage && <span className="featured-release-stage">{item.stage}</span>}
          </p>
          <PlatformMarks label={`Plataformas de ${item.title}`} marks={platformMarks(group)} visible={3} />
        </>
      )}
    </article>
  );
}

function RecentArrivals({ day, platformIds, upcoming, calendar, enabled }: {
  day: string;
  platformIds: readonly string[];
  upcoming: ReleaseListItem[];
  calendar: string;
  enabled: boolean;
}) {
  const query = useQuery<ReleasePage, ReleasesApiError>({
    ...homeReleasesQueryOptions(day, platformIds, "recent"),
    enabled,
  });
  const games = query.data ? recentArrivals(query.data, upcoming) : [];
  const library = useGameStates(games.map(game => game.gameId));

  return (
    <section className="home-arrivals" aria-labelledby="home-arrivals-title">
      <HomeSectionHead id="home-arrivals-title" title="Recién llegados"
        action={{ label: "Ver calendario", to: calendar }} />
      {query.isPending ? (
        <p role="status">Cargando juegos recién llegados…</p>
      ) : query.isError ? (
        <HomeNotice kicker="Lanzamientos" tone="danger" title="No se pudieron cargar los recién llegados"
          correlationId={query.error.correlationId}
          actions={<button className="button" type="button" onClick={() => void query.refetch()}>Reintentar</button>} />
      ) : games.length === 0 ? (
        <p className="home-arrival-meta">Sin estrenos recientes para esta selección.</p>
      ) : (
        <>
          {library.failed && (
            <button type="button" className="text-link" onClick={library.retry}>Reintentar estados de Mis juegos</button>
          )}
          <ul aria-labelledby="home-arrivals-title" className="home-more-list">
            {games.map(game => (
              <li className="min-w-0" key={game.gameId}><HomeHighlightCard item={game} library={library} /></li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}

function HomeLead({ game, move }: {
  game: Highlight;
  move: (step: number) => void;
}) {
  const linkState = useGameLinkState();
  const [release] = game.releaseGroups;
  const start = useRef<{ x: number; y: number } | null>(null);

  return (
    <article aria-labelledby="home-protagonist" className="home-feature"
      onTouchStart={(event) => {
        const touch = event.touches[0];
        start.current = touch && event.touches.length === 1 ? { x: touch.clientX, y: touch.clientY } : null;
      }}
      onTouchCancel={() => { start.current = null; }}
      onTouchEnd={(event) => {
        const touch = event.changedTouches[0];
        const origin = start.current;
        start.current = null;
        if (!touch || !origin) return;
        const distance = touch.clientX - origin.x;
        if (Math.abs(distance) >= 48 && Math.abs(distance) > 2 * Math.abs(touch.clientY - origin.y)) {
          move(distance < 0 ? 1 : -1);
        }
      }}
    >
      <div className="home-feature-art" aria-hidden="true">
        <FeaturedArtFrame art={game.art} scale="hero" />
      </div>
      <div className="home-feature-copy">
        {release && <p className="home-more-date">
          <NeedleIcon className="home-more-needle" />
          {release.date}
        </p>}
        <h2 id="home-protagonist">
          <Link className="home-feature-game-link" state={linkState} to={"/games/" + game.gameId + "/" + game.slug}>
            {game.title}
          </Link>
        </h2>
        <div className="home-feature-facts">
          {release && (
            <>
              <PlatformMarks label="Plataformas" marks={platformMarks(release)} visible={3} />
              <span>{release.region}</span>
              {game.stage && <span className="featured-release-stage">{game.stage}</span>}
              {release.review && <span>Fecha en revisión</span>}
            </>
          )}
          <WishlistButton gameId={game.gameId} hero title={game.title} />
        </div>
      </div>
    </article>
  );
}

export function HomeReleaseLoading() {
  return <div aria-hidden="true" className="skeleton home-feature home-feature-pending" />;
}

function ReleaseTimeline({ games, lead, select, move }: {
  games: Highlight[];
  lead: Highlight;
  select: (id: string) => void;
  move: (step: number) => void;
}) {
  const rail = useRef<HTMLUListElement>(null);
  useEffect(() => {
    const list = rail.current;
    const active = list?.querySelector("button[aria-pressed=true]");
    if (list && active && list.scrollWidth > list.clientWidth) {
      list.scrollLeft += active.getBoundingClientRect().left - list.getBoundingClientRect().left
        - (list.clientWidth - active.clientWidth) / 2;
    }
  }, [lead.gameId]);

  return (
    <div className="home-timeline">
      <ul ref={rail} aria-label="Fechas de lanzamiento" className="home-track">
        {games.map((game) => {
          const [release] = game.releaseGroups;
          const label = release?.day ? release.shortDate.replace(/ [0-9]{4}$/, "") : release?.shortDate;
          return (
            <li key={game.gameId}>
              <button type="button" className="home-timeline-slot" aria-pressed={game === lead}
                title={game.title} onClick={() => select(game.gameId)}>
                <span aria-hidden="true" className="home-pivot" />
                {label}
                <span className="sr-only"> · {game.title} · {release?.date}</span>
              </button>
            </li>
          );
        })}
      </ul>
      {games.length > 1 && <div className="home-arrows">
        <button type="button" aria-label="Juego anterior" onClick={() => move(-1)}><span className="home-chevron" /></button>
        <button type="button" aria-label="Juego siguiente" onClick={() => move(1)}><span className="home-chevron" /></button>
      </div>}
    </div>
  );
}

export function HomeReleaseDiscovery() {
  const [params, setSearchParams] = useSearchParams();
  const { platformKey, selected } = readHomeSearch(params);
  const directory = usePlatformList();
  const platform = platformKey === undefined ? null : resolvePlatformContext(platformKey, directory.data ?? []);
  const platformPending = platformKey !== undefined && platform === null && directory.isPending;
  const interests = useInterests();
  const interestsSwitch = useInterestsSwitch();
  const filter = resolvePlatformFilter(platform?.platformIds ?? [], interestsSwitch.enabled, interests);
  const day = useMadridDay();
  const enabled = interests.status !== "pending" && !platformPending;
  const query = useQuery<ReleasePage, ReleasesApiError, Selection>({
    ...homeReleasesQueryOptions(day, filter.platformIds),
    enabled,
    refetchOnMount: false,
    select: toReleaseHighlights,
  });
  const model = query.data;
  const items = model?.items ?? [];
  const lead = items.find(item => item.gameId === selected) ?? items[0];
  const markers = [...items].sort(byReleaseDay);
  const others = markers.filter(item => item !== lead);
  const calendar = calendarSearchPath(defaultCalendarSearch, { platformIds: [...(platform?.platformIds ?? [])] });
  const featured = featuredSearchPath({
    granularity: DEFAULT_FEATURED_GRANULARITY, period: null,
    ...(platform === null ? {} : { platform: platform.key }),
  });

  function select(gameId: string) {
    const path = homeSearchPath(gameId === items[0]?.gameId ? null : gameId, platform?.key);
    setSearchParams(path.split("?")[1] ?? "", { replace: true, preventScrollReset: true });
  }

  function move(step: number) {
    if (!lead || markers.length < 2) return;
    const next = markers[(markers.indexOf(lead) + step + markers.length) % markers.length];
    if (next) select(next.gameId);
  }

  if (platformKey !== undefined && platform === null && directory.isSuccess) {
    return <Navigate replace to={homeSearchPath(selected, undefined)} />;
  }

  return (
    <section aria-label="Lanzamientos" className="home-discovery">
      <p className="sr-only" role="status">{query.isPending ? "Cargando lanzamientos…" : lead?.title}</p>
      <WishlistActions batches={[items.map((game) => game.gameId)]}>
        {query.isPending ? <HomeReleaseLoading /> : query.isError ? (
          <HomeNotice
            heading="h2"
            actions={<button className="button" onClick={() => void query.refetch()} type="button">Reintentar</button>}
            correlationId={query.error.correlationId}
            kicker={query.error.code === "CATALOGUE_NOT_READY" ? "Datos en preparación" : "Error de carga"}
            title={query.error.code === "CATALOGUE_NOT_READY" ? "Los juegos todavía no están disponibles" : "Los lanzamientos se han tomado un respiro"}
            tone={query.error.code === "CATALOGUE_NOT_READY" ? "info" : "danger"}
          />
        ) : lead && model ? (
          <>
            <HomeLead game={lead} key={lead.gameId} move={move} />
            <ReleaseTimeline games={markers} lead={lead} select={select} move={move} />
          </>
        ) : (
          <HomeNotice heading="h2" kicker="Lanzamientos" title="Sin lanzamientos en estas fechas" tone="empty">
            <p>Elige otra plataforma o explora el calendario.</p>
          </HomeNotice>
        )}
        <div className="home-discovery-controls">
          <h2 id="home-upcoming-title" className="home-section-title">Próximos lanzamientos</h2>
          <PlatformSwitcher
            current={platform}
            others={directory.data === undefined ? null : otherPlatforms(directory.data)}
            pathFor={(option) => homeSearchPath(null, option.key)}
            filters={{
              current: platform === null ? (filter.mode === "on" ? "preferred" : "all") : null,
              preferredAvailable: interests.status === "ready",
              onChange: (value) => {
                interestsSwitch.set(value === "preferred");
                if (platform || selected) setSearchParams({}, { preventScrollReset: true });
              },
            }}
          />
          <Link className="home-section-action view-action" to={featured}>Ver destacados <span aria-hidden="true">→</span></Link>
        </div>
        {others.length > 0 && (
          <ul aria-labelledby="home-upcoming-title" className="home-more-list">
            {others.map((game) => <li className="min-w-0" key={game.gameId}><HomeHighlightCard item={game} /></li>)}
          </ul>
        )}
      </WishlistActions>
      <PreviewBoundary name="Recién llegados">
        <RecentArrivals day={model?.evaluatedOn ?? day} platformIds={filter.platformIds}
          upcoming={items} calendar={calendar} enabled={enabled && !query.isPending} />
      </PreviewBoundary>
    </section>
  );
}
