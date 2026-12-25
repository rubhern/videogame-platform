import { useEffect, useRef, type ReactNode } from "react";
import { Link } from "react-router-dom";

import { TopometroLogo } from "../../shared/brand/brand-logo";
import { useGameLinkState } from "../../shared/navigation/use-game-link-state";
import { StageLight } from "../../shared/ui/stage-light";
import { type PlatformContext } from "../platforms/platform-context";
import type { RankedGame, RankingView } from "./game-ranking-view-model";
import { RankingEntryRule } from "./ranking-entry-rule";
import { RankingPodium } from "./ranking-podium";
import { RankingRow } from "./ranking-row";
import { rankingDestination, rankingPath, type RankingFilters, type RankingSource } from "./ranking-search";
import { RankingSourceSwitch } from "./ranking-source-switch";
import { SPANISH_CATALOGUE_PATH } from "../spanish-games/spanish-games-path";

export type TopometroState =
  | { status: "loading" }
  | { status: "catalogue-not-ready" }
  | { status: "error"; correlationId: string | null }
  | {
      status: "ready";
      view: RankingView;
      /** The places the next page holds, or null once the last page is loaded. */
      next: { from: number; to: number } | null;
      loadingMore: boolean;
      /** A further page failed; the loaded places stay and the request can be retried. */
      moreFailed: { correlationId: string | null } | null;
    };

type AnnualRankingHeader = {
  indieOnly: boolean;
  title: string;
  platformName?: string | undefined;
  pathForSource: (source: RankingSource) => string;
};

type TopometroShellProps = {
  filters?: RankingFilters;
  resetPath?: string;
  controls?: ReactNode;
  preferred?: boolean;
  pathForSource: (source: RankingSource) => string;
  source: RankingSource;
  /** Absent for the global TOPómetro. */
  platform?: PlatformContext | undefined;
  annual?: AnnualRankingHeader | undefined;
  state: TopometroState;
  onRetry: () => void;
  onLoadMore: () => void;
  /** The player's own mark on a ranked game, to rate it in place (#574). */
  renderStamp?: (game: RankedGame, variant: "podium" | "row") => ReactNode;
  /** Controls that act on the whole list, on its entry line (#574). */
  tools?: ReactNode;
  /** A short status about the player's own rating, under the entry line (#574). */
  notice?: ReactNode;
};

const count = new Intl.NumberFormat("es-ES", { useGrouping: "always" });

function EmptyRanking({ source, platform }: { source: RankingSource; platform: PlatformContext | undefined }) {
  if (platform !== undefined) return <EmptyPlatformRanking platform={platform} source={source} />;
  return source === "gameometro" ? (
    <div className="notice notice-empty ranking-notice">
      <p className="notice-kicker">TOPómetro de la comunidad</p>
      <h2>Aún no hay ningún juego puntuado</h2>
      <p>
        La comunidad todavía no ha puntuado ningún juego lanzado. Puntúa los que conoces desde su
        ficha y estrena este TOPómetro.
      </p>
      <Link className="text-link" preventScrollReset to={rankingPath("igdb")}>
        Ver el TOPómetro de Jugadores IGDB
      </Link>
    </div>
  ) : (
    <div className="notice notice-empty ranking-notice">
      <p className="notice-kicker">TOPómetro de Jugadores IGDB</p>
      <h2>Aún no hay juegos con valoraciones de IGDB</h2>
      <p>Ningún juego lanzado tiene todavía una valoración de jugadores en IGDB.</p>
      <Link className="text-link" preventScrollReset to={rankingPath("gameometro")}>
        Ver el TOPómetro de la comunidad
      </Link>
    </div>
  );
}

/**
 * No game out on the platform holds a score from the source yet. The other source of the same
 * platform and the global TOPómetro remain one step away; nothing else fills the podium.
 */
function EmptyPlatformRanking({ source, platform }: { source: RankingSource; platform: PlatformContext }) {
  const other: RankingSource = source === "gameometro" ? "igdb" : "gameometro";
  return (
    <div className="notice notice-empty ranking-notice">
      <p className="notice-kicker">
        {source === "gameometro" ? "TOPómetro de la comunidad" : "TOPómetro de Jugadores IGDB"}
      </p>
      <h2>
        {source === "gameometro"
          ? `Aún no hay juegos de ${platform.name} puntuados`
          : `Aún no hay juegos de ${platform.name} con valoraciones de IGDB`}
      </h2>
      <p>
        {source === "gameometro"
          ? `La comunidad todavía no ha puntuado ningún juego lanzado en ${platform.name}.`
          : `Ningún juego lanzado en ${platform.name} tiene todavía suficientes valoraciones de jugadores en IGDB.`}
      </p>
      <div className="ranking-notice-links">
        <Link className="text-link" preventScrollReset to={rankingPath(other, platform.key)}>
          {other === "gameometro" ? "Ver la Comunidad Gameómetro" : "Ver Jugadores IGDB"} en {platform.name}
        </Link>
        <Link className="text-link" to={rankingPath(source)}>
          Ver el TOPómetro de todas las plataformas
        </Link>
      </div>
    </div>
  );
}


function EmptyAnnualRanking({ source, annual }: { source: RankingSource; annual: AnnualRankingHeader }) {
  const other = source === "gameometro" ? "igdb" : "gameometro";
  return (
    <div className="notice notice-empty ranking-notice" role="status">
      <h2>Todavía no hay juegos clasificados</h2>
      <p>Ningún juego{annual.indieOnly ? " indie" : ""} con estreno acreditado en el año elegido{annual.platformName ? ` en ${annual.platformName}` : ""} alcanza el mínimo de la fuente seleccionada.</p>
      <Link className="text-link" preventScrollReset to={annual.pathForSource(other)}>
        {other === "igdb" ? "Ver Jugadores IGDB" : "Ver Comunidad Gameómetro"}
      </Link>
    </div>
  );
}

/** The Spanish ranking is short by nature: say so, and leave the other source and the games open. */
function EmptySpanishRanking({ source, filtered, resetPath, pathForSource }: {
  source: RankingSource;
  filtered: boolean;
  resetPath: string;
  pathForSource: (source: RankingSource) => string;
}) {
  const other: RankingSource = source === "gameometro" ? "igdb" : "gameometro";
  return (
    <div className="notice notice-empty ranking-notice" role="status">
      <p className="notice-kicker">{source === "gameometro" ? "TOPómetro de la comunidad" : "TOPómetro de Jugadores IGDB"}</p>
      <h2>{filtered ? "Ningún videojuego español cumple estos filtros" : "Todavía no hay videojuegos españoles clasificados"}</h2>
      <p>
        {source === "gameometro"
          ? "Aún no tienen suficientes puntuaciones de la comunidad. Puntúa los que hayas jugado y ayúdales a entrar."
          : "Aún no tienen suficientes valoraciones de jugadores en IGDB."}
      </p>
      <div className="ranking-notice-links">
        <Link className="text-link" preventScrollReset to={pathForSource(other)}>
          {other === "igdb" ? "Ver Jugadores IGDB" : "Ver Comunidad Gameómetro"}
        </Link>
        {filtered ? <Link className="text-link" to={resetPath}>Ver el histórico sin filtros</Link> : null}
        <Link className="text-link" to={SPANISH_CATALOGUE_PATH}>Ver todos los videojuegos españoles</Link>
      </div>
    </div>
  );
}

function RankingLoading() {
  return (
    <div className="ranking-loading">
      <p className="sr-only" role="status">
        Cargando el TOPómetro…
      </p>
      <div aria-hidden="true" className="ranking-podium ranking-podium-loading" data-places={3}>
        {[1, 2, 3].map((place) => (
          <div className="podium-place" data-place={place} key={place}>
            <div className="podium-card">
              <div className="podium-stage">
                <div className="skeleton skeleton-cover" />
                <div className="podium-step" />
              </div>
              <div className="podium-record">
                <div className="skeleton skeleton-title" />
                <div className="skeleton skeleton-meta skeleton-meta-short" />
              </div>
            </div>
          </div>
        ))}
      </div>
      <RowPlaceholders count={4} />
    </div>
  );
}

function RowPlaceholders({ count: rows }: { count: number }) {
  return (
    <div aria-hidden="true" className="ranking-placeholders">
      {Array.from({ length: rows }, (_, index) => (
        <div className="ranking-row ranking-row-loading" key={index}>
          <div className="skeleton ranking-position-skeleton" />
          <div className="skeleton skeleton-cover" />
          <div className="ranking-record">
            <div className="skeleton skeleton-title" />
            <div className="skeleton skeleton-meta" />
          </div>
        </div>
      ))}
    </div>
  );
}

/**
 * TOPómetro (#386): the best released games by one source of player ratings. The podium and the
 * ledger below are one ranked sequence read page by page; only **Cargar más juegos** reads the
 * next page, never scrolling, and focus moves to the first game of the batch it brought.
 *
 * Its source and further pages stay scoped to the platform.
 */
export function TopometroShell({ resetPath, filters = {}, controls, preferred, pathForSource, source, platform, annual, state, onRetry, onLoadMore, renderStamp, tools, notice }: TopometroShellProps) {
  const linkState = useGameLinkState();
  const rowLinks = useRef<(HTMLAnchorElement | null)[]>([]);
  // The index of the first line of a batch the visitor asked for, focused once it arrives.
  const focusFrom = useRef<number | null>(null);

  const ready = state.status === "ready" ? state : null;
  const rows = ready?.view.rows ?? [];

  useEffect(() => {
    const first = focusFrom.current;
    if (first === null || rows.length <= first) return;
    focusFrom.current = null;
    rowLinks.current[first]?.focus();
  }, [rows.length]);

  const minimumRatings = ready?.view.minimumRatings ?? null;
  const spanish = filters.spanish === true;
  const heading = annual?.title ?? (spanish ? "Mejores videojuegos españoles" : platform ? `TOPómetro de ${platform.name}` : "TOPómetro");

  // The stage is lit by the podium's own covers, never by a placeholder.
  const lights =
    ready === null
      ? []
      : ready.view.podium.flatMap((game) => (game.cover.kind === "fallback" ? [] : [game.cover.url]));

  return (
    <section
      aria-labelledby="topometro-title"
      className="hero-page topometro-page"
      data-scope={platform === undefined ? undefined : "platform"}
      data-source={source}
    >
      <StageLight images={lights} />
      <div className="page-container topometro-section">
        <header className="topometro-head">
          <h1 className="topometro-title" id="topometro-title">
            <span className="sr-only">{heading}</span>
            <TopometroLogo className="topometro-logo" />
            {spanish ? <span aria-hidden="true" className="topometro-scope">{heading}</span> : null}
          </h1>
          <RankingSourceSwitch source={source} pathForSource={pathForSource} />
          {controls}
          {minimumRatings !== null && <div className="ranking-entry">
            <RankingEntryRule spanish={spanish} currentYear={annual !== undefined && !filters.year}
              year={filters.year} minimumRatings={minimumRatings}
              platformName={preferred ? "tus plataformas" : platform?.name} source={source} />
            {tools}
          </div>}
          {notice}
        </header>

        {state.status === "loading" ? <RankingLoading /> : null}

        {state.status === "catalogue-not-ready" ? (
          <div className="notice notice-info ranking-notice" role="alert">
            <p className="notice-kicker">Datos en preparación</p>
            <h2>El TOPómetro todavía no está disponible</h2>
            <p>Aún no tenemos datos válidos de juegos, pero tranquilo que llegarán</p>
            <button className="button button-primary" onClick={onRetry} type="button">
              Reintentar
            </button>
          </div>
        ) : null}

        {state.status === "error" ? (
          <div className="notice notice-danger ranking-notice" role="alert">
            <p className="notice-kicker">Error de carga</p>
            <h2>No se pudo cargar el TOPómetro</h2>
            <p>A Gameómetro le está costando un poco. Prueba más tarde</p>
            <button className="button button-danger" onClick={onRetry} type="button">
              Reintentar
            </button>
            {state.correlationId === null ? null : (
              <p className="notice-reference">Referencia para soporte: {state.correlationId}</p>
            )}
          </div>
        ) : null}

        {ready !== null && ready.view.loaded === 0 ? (
          spanish ? <EmptySpanishRanking source={source} pathForSource={pathForSource}
            filtered={annual !== undefined || filters.genre !== undefined || platform !== undefined || preferred === true}
            resetPath={rankingDestination(source, undefined, false, { spanish: true })} />
          : filters.genre || preferred ? <div className="notice notice-empty ranking-notice" role="status">
            <h2>Todavía no hay juegos clasificados</h2>
            <p>Ningún juego cumple los filtros y el mínimo de puntuaciones de esta fuente.</p>
            <Link className="text-link" to={resetPath ?? rankingPath(source)}>
              {filters.genre ? "Ver todos los géneros" : "Ver todas las plataformas"}
            </Link>
          </div> : annual === undefined
            ? <EmptyRanking platform={platform} source={source} />
            : <EmptyAnnualRanking annual={annual} source={source} />
        ) : null}

        {ready !== null && ready.view.loaded > 0 ? (
          <>
            <h2 className="sr-only">Podio</h2>
            <RankingPodium
              games={ready.view.podium}
              {...(renderStamp ? { stamp: (game: RankedGame) => renderStamp(game, "podium") } : {})}
            />

            {rows.length === 0 ? null : (
              <div className="ranking-ledger">
                <h2 className="sr-only">Clasificación</h2>
                <ol aria-label="Clasificación desde el cuarto puesto" className="ranking-list">
                  {rows.map((game, index) => (
                    <li key={game.gameId} value={game.position}>
                      <RankingRow
                        game={game}
                        linkState={linkState}
                        stamp={renderStamp?.(game, "row")}
                        titleRef={(element) => {
                          rowLinks.current[index] = element;
                        }}
                      />
                    </li>
                  ))}
                </ol>
              </div>
            )}

            {ready.loadingMore ? <RowPlaceholders count={3} /> : null}

            <div className="ranking-more">
              <p className="sr-only" role="status">
                {ready.loadingMore
                  ? "Cargando más juegos…"
                  : `Mostrando ${count.format(ready.view.loaded)} de ${count.format(ready.view.total)} ${
                      ready.view.total === 1 ? "juego" : "juegos"
                    }`}
              </p>
              {ready.moreFailed === null ? null : (
                <div className="notice notice-danger ranking-notice" role="alert">
                  <p className="notice-kicker">Error de carga</p>
                  <h3>No se pudieron cargar más juegos</h3>
                  <p>Los puestos que ya ves siguen siendo válidos.</p>
                  <button className="button button-danger" onClick={onLoadMore} type="button">
                    Reintentar
                  </button>
                  {ready.moreFailed.correlationId === null ? null : (
                    <p className="notice-reference">Referencia para soporte: {ready.moreFailed.correlationId}</p>
                  )}
                </div>
              )}
              {ready.next !== null && ready.moreFailed === null ? (
                <button
                  className="ranking-load-more"
                  disabled={ready.loadingMore}
                  onClick={() => {
                    focusFrom.current = rows.length;
                    onLoadMore();
                  }}
                  type="button"
                >
                  <span className="ranking-load-more-label">Cargar más juegos</span>
                  <span aria-hidden="true" className="ranking-load-more-places">
                    {ready.next.from === ready.next.to
                      ? `Puesto ${count.format(ready.next.from)}`
                      : `Puestos ${count.format(ready.next.from)}–${count.format(ready.next.to)}`}
                    <span className="ranking-load-more-chevron" />
                  </span>
                </button>
              ) : null}
              {annual === undefined && ready.next === null ? <p className="ranking-end">Has llegado al final del TOPómetro</p> : null}
            </div>
          </>
        ) : null}
      </div>
    </section>
  );
}
