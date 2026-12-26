import type { ReactNode } from "react";
import { useQuery } from "@tanstack/react-query";
import { featuredSearchPath, NEXT_YEAR_HIGHLIGHTS_PATH } from "./featured-search";
import { nextYearHighlightsQueryOptions } from "./featured-releases-api";
import type { PlatformContext } from "../platforms/platform-context";
import { Link } from "react-router-dom";

import type { InterestMode } from "../platform-preferences/interests";
import { useInterestsSwitch } from "../platform-preferences/interests-switch";

import { HeroTitle } from "../../shared/ui/hero-title";
import { FeaturedCard } from "./featured-card";
import { FeaturedHero } from "./featured-hero";
import { FeaturedPeriodSelector } from "./featured-period-selector";
import {
  featuredTitle,
  formatRequestedPeriodPhrase,
  type FeaturedReleasesViewModel,
} from "./featured-releases-view-model";
import type { FeaturedSearch } from "./featured-search";
import { DialSilhouette } from "./month-dial";
import { DIAL_HEIGHT, DIAL_WIDTH } from "./month-dial-geometry";
import { SPANISH_UPCOMING_PATH } from "../spanish-games/spanish-games-path";
import { defaultReleasesSearch, defaultSpanishReleasesSearch, releasesSearchPath } from "./releases-search";

export type FeaturedShellState =
  | { status: "loading" }
  | {
      status: "ready";
      model: FeaturedReleasesViewModel;
      isRefreshing: boolean;
      isPlaceholderData: boolean;
    }
  | { status: "catalogue-not-ready" }
  | { status: "error"; message: string; correlationId: string | null; unsupportedFilter?: boolean };

type FeaturedReleasesShellProps = {
  search: FeaturedSearch;
  state: FeaturedShellState;
  onRetry: () => void;
  /** Whether the visitor's preferred platforms apply to this view (#295). */
  interestsMode?: InterestMode;
  platform?: PlatformContext | undefined;
  /** The section's own filters, in place of the platform a link carried. */
  filters?: ReactNode;
  children?: ReactNode;
};

/** The explorer on exactly the represented period (#285), in the same section and scope. */
function periodReleasesPath(
  search: FeaturedSearch,
  model: FeaturedReleasesViewModel,
  platform: PlatformContext | undefined,
): string {
  return releasesSearchPath(search.spanish ? defaultSpanishReleasesSearch() : defaultReleasesSearch, {
    from: model.window.from,
    to: model.window.to,
    platformIds: [...(platform?.platformIds ?? [])],
    ...(search.genreId === undefined ? {} : { genreId: search.genreId }),
  });
}

/** The period's featured release and up to five more; the row never fills artificial slots. */
const OTHER_PLACEHOLDERS = 5;

function liveStatus(state: FeaturedShellState, search: FeaturedSearch): string {
  if (state.status === "loading" || (state.status === "ready" && state.isPlaceholderData)) {
    const phrase =
      search.period === null
        ? null
        : formatRequestedPeriodPhrase(search.granularity, search.period);
    return phrase === null
      ? "Cargando Destacados…"
      : `Cargando Destacados de ${phrase}…`;
  }
  if (state.status === "ready") {
    if (state.isRefreshing) {
      return "Actualizando Destacados…";
    }
    switch (state.model.selection.status) {
      case "ranked":
        return `Destacados de ${state.model.periodPhrase}`;
      case "popularity-unavailable":
        return `Aún no hay Destacados de ${state.model.periodPhrase}`;
      case "no-qualifying-releases":
        return `No hay lanzamientos en ${state.model.periodPhrase}`;
    }
  }
  return state.status === "catalogue-not-ready" ? "Los juegos todavía no están disponibles" : "";
}

function FeaturedLoading() {
  return (
    <div aria-hidden="true" className="featured-loading">
      <div className="featured-hero featured-hero-placeholder">
        <div className="featured-hero-visual">
          <span className="skeleton featured-skeleton-art" />
        </div>
        <div className="featured-dial">
          <DialSilhouette
            className="featured-dial-g"
            height={DIAL_HEIGHT}
            width={DIAL_WIDTH}
          />
          <div className="featured-hero-body">
            <span className="skeleton featured-skeleton-badge" />
            <span className="skeleton featured-skeleton-title" />
            <span className="skeleton featured-skeleton-title featured-skeleton-title-short" />
            <span className="skeleton skeleton-meta" />
          </div>
        </div>
      </div>
      <div className="featured-others">
        <span className="skeleton featured-skeleton-heading" />
        <div className="featured-row">
          {Array.from({ length: OTHER_PLACEHOLDERS }, (_, index) => (
            <div className="loading-card" key={index}>
              <div className="skeleton featured-skeleton-art" />
              <div className="skeleton featured-skeleton-strip" />
              <div className="skeleton skeleton-title" />
              <div className="skeleton skeleton-meta" />
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}

function UnrankedNotice({
  search,
  model,
  interestsOn,
  platform,
}: {
  search: FeaturedSearch;
  model: FeaturedReleasesViewModel;
  interestsOn: boolean;
  platform?: PlatformContext | undefined;
}) {
  const interestsSwitch = useInterestsSwitch();
  const unranked = model.selection.status === "popularity-unavailable";
  const week = model.granularity === "week";
  const period = week ? "esta semana" : model.granularity === "year" ? "este año" : "este mes";
  const releases = search.spanish ? "lanzamientos de videojuegos españoles" : "lanzamientos";
  return (
    <div className={`notice ${unranked ? "notice-info" : "notice-empty"}`}>
      <p className="notice-kicker">{unranked ? "Sin datos de interés" : "Sin lanzamientos"}</p>
      <h2>
        {unranked
          ? `Aún no hay Destacados de ${model.periodPhrase}`
          : interestsOn
            ? `Tus plataformas no tienen ${releases} en ${model.periodPhrase}`
            : `No hay ${releases} en ${model.periodPhrase}`}
      </h2>
      <p>
        {unranked
          ? `De momento, Gameómetro no tiene datos de interés para ${releases} de ${period}${interestsOn ? " en tus plataformas" : ""}`
          : interestsOn
            ? `Gameómetro no tiene ${releases} para tus plataformas en ${period}. Prueba con todas las plataformas.`
            : week
              ? "Gameómetro no tiene lanzamientos con día confirmado dentro de esta semana."
              : `Gameómetro no tiene ${releases} con fecha confirmada${
                  search.genreId === undefined && platform === undefined ? "" : " y estos filtros"
                } dentro de ${period}.`}
      </p>
      <div className="notice-actions">
        {interestsOn ? (
          <button
            className="button button-primary"
            onClick={() => interestsSwitch.set(false)}
            type="button"
          >
            Ver todas las plataformas
          </button>
        ) : null}
        <Link
          className={`button${interestsOn ? "" : " button-primary"}`}
          to={periodReleasesPath(search, model, platform)}
        >
          Explorar lanzamientos
        </Link>
      </div>
    </div>
  );
}

export function FeaturedReleasesShell({
  search,
  state,
  onRetry,
  interestsMode = "inactive",
  platform,
  filters,
  children,
}: FeaturedReleasesShellProps) {
  const spanish = search.spanish === true;
  const model = state.status === "ready" ? state.model : null;
  const showsModel = state.status === "ready" && !state.isPlaceholderData;
  const year = useQuery({
    ...nextYearHighlightsQueryOptions,
    enabled: !spanish,
    staleTime: 60_000,
    select: (data) => data?.window?.from.slice(0, 4),
  }).data;

  return (
    <section aria-labelledby="featured-title" className="hero-page featured-page">
      <div className="page-container featured-section">
        <div className="featured-heading">
          <HeroTitle id="featured-title" title={featuredTitle(search.granularity, showsModel ? model : null, spanish)} />
          <FeaturedPeriodSelector includeYear model={showsModel ? model : null} search={search} />
          {filters ?? (platform === undefined ? null : <Link className="view-action" to={featuredSearchPath({ granularity: search.granularity, period: search.period })}>{platform.name} · Quitar filtro</Link>)}
        </div>
        <p className="sr-only" role="status">
          {liveStatus(state, search)}
        </p>

        {state.status === "loading" ||
        (state.status === "ready" && state.isPlaceholderData) ? (
          <FeaturedLoading />
        ) : null}

        {state.status === "catalogue-not-ready" ? (
          <div className="notice notice-info">
            <p className="notice-kicker">Datos en preparación</p>
            <h2>Los juegos todavía no están disponibles</h2>
            <p>
              Aún no tenemos datos válidos de juegos, pero tranquilo que llegarán
            </p>
            <button className="button" onClick={onRetry} type="button">
              Reintentar
            </button>
            <p className="notice-footnote">Puedes usar la búsqueda de juegos</p>
          </div>
        ) : null}

        {state.status === "error" && spanish && state.unsupportedFilter ? (
          <div className="notice notice-warning" role="alert">
            <p className="notice-kicker">Revisa la selección</p>
            <h2>Filtro no admitido</h2>
            <p>Filtros inválidos, o al menos Gameómetro no los entiende</p>
            <Link className="button button-primary"
              to={featuredSearchPath({ granularity: search.granularity, period: search.period, spanish: true })}>
              Quitar filtros
            </Link>
          </div>
        ) : state.status === "error" ? (
          <div className="notice notice-danger" role="alert">
            <p className="notice-kicker">Error de carga</p>
            <h2>Ups, parece que Destacados se han tomado unas vacaciones. Prueba de nuevo más tarde</h2>
            <p>{state.message}</p>
            <button className="button button-danger" onClick={onRetry} type="button">
              Reintentar
            </button>
            {state.correlationId === null ? null : (
              <p className="notice-reference">Referencia para soporte: {state.correlationId}</p>
            )}
          </div>
        ) : null}

        {showsModel && model !== null && model.lead === null ? (
          <UnrankedNotice search={search} interestsOn={interestsMode === "on"} model={model} platform={platform} />
        ) : null}

        {showsModel && model !== null && model.lead !== null ? (
          <>
            <FeaturedHero
              key={model.lead.gameId}
              granularity={model.granularity}
              lead={model.lead}
              periodPhrase={model.periodPhrase}
              timeline={model.timeline}
            />
            {model.others.length === 0 ? null : (
              <section aria-labelledby="featured-others-title" className="featured-others">
                <div className="featured-others-heading">
                  <h2 className="featured-others-title" id="featured-others-title">
                    {spanish ? "Más videojuegos españoles destacados" : "Más lanzamientos destacados"}
                  </h2>
                  {/* The explorer opens on exactly the represented period (#285). */}
                  <Link
                    className="featured-all-link view-action"
                    to={periodReleasesPath(search, model, platform)}
                  >
                    Ver todos los lanzamientos <span aria-hidden="true">→</span>
                  </Link>
                </div>
                <ul className="featured-row" data-analytics-list="featured">
                  {model.others.map((item, index) => (
                    // The lead is position 1; the others follow it in ranking order.
                    <li className="min-w-0" data-analytics-position={index + 2} key={item.gameId}>
                      <FeaturedCard item={item} timeline={model.timeline} />
                    </li>
                  ))}
                </ul>
              </section>
            )}
          </>
        ) : null}
        {children}
        <Link className="view-action next-year-entry" to={spanish ? SPANISH_UPCOMING_PATH : NEXT_YEAR_HIGHLIGHTS_PATH}>
          {spanish ? "Próximos videojuegos españoles"
            : year === undefined ? "Los más esperados" : `Los más esperados de ${year}`} <span aria-hidden="true">→</span>
        </Link>
      </div>
    </section>
  );
}
