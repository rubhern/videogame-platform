import { useEffect, useRef } from "react";
import { useLocation } from "react-router-dom";
import { FeaturedCard } from "./featured-card";
import { FeaturedHero } from "./featured-hero";
import { INDIE_FRAGMENT, type FeaturedGranularity } from "./featured-search";
import type { useIndieHighlightsQuery } from "./use-featured-releases-query";

export function FeaturedIndieHighlights({
  query,
  generalLeadId,
  restricted,
  granularity,
  periodLabel,
  periodPhrase,
}: {
  query: ReturnType<typeof useIndieHighlightsQuery>;
  generalLeadId: string | undefined;
  restricted: boolean;
  granularity: FeaturedGranularity;
  periodLabel: string;
  periodPhrase: string;
}) {
  const heading = useRef<HTMLHeadingElement>(null);
  const { hash, key } = useLocation();
  useEffect(() => {
    if (hash !== INDIE_FRAGMENT) return;
    // The destination may mount after the route has restored its scroll and focused main.
    const frame = requestAnimationFrame(() => {
      heading.current?.focus({ preventScroll: true });
      heading.current?.scrollIntoView?.({ block: "start" });
    });
    return () => cancelAnimationFrame(frame);
  }, [hash, key]);
  const model = query.data;
  const week = granularity === "week";
  const year = granularity === "year";
  const catalogueNotReady = query.error?.code === "CATALOGUE_NOT_READY";
  const loadingMessage = query.isPending
    ? "Cargando Destacados indie"
    : query.isFetching
      ? "Actualizando Destacados indie"
      : "";

  return (
    <section aria-labelledby="indies" className="featured-others indie-highlights">
      <h2 className="featured-others-title" id="indies" ref={heading} tabIndex={-1}>Destacados indie</h2>
      <p className="indie-period">{periodLabel}</p>
      <p className="sr-only" role="status">{loadingMessage}</p>
      {query.isPending ? (
        <div aria-hidden="true" className="featured-row">
          <div className="loading-card">
            <div className="skeleton featured-skeleton-art" />
            <div className="skeleton featured-skeleton-strip" />
            <div className="skeleton skeleton-title" />
          </div>
        </div>
      ) : null}
      {query.isError ? (
        <div className={catalogueNotReady ? "notice notice-info" : "notice notice-danger"}>
          {catalogueNotReady ? (
            <p role="status">El catálogo aún se está preparando.</p>
          ) : (
            <p role="alert">No se han podido cargar los Destacados indie.</p>
          )}
          <div className="notice-actions">
            <button
              className={catalogueNotReady ? "button" : "button button-danger"}
              onClick={() => void query.refetch()}
              type="button"
            >
              Reintentar Destacados indie
            </button>
          </div>
        </div>
      ) : null}
      {query.isSuccess && model?.lead === null ? (
        <div className="notice notice-empty">
          <p role="status">
            {restricted
              ? "No hay lanzamientos indie destacados en las plataformas seleccionadas para "
              : "No hay lanzamientos indie destacados en "}{week ? "esta semana." : year ? "este año." : "este mes."}
          </p>
        </div>
      ) : null}
      {model?.lead && (model.lead.gameId === generalLeadId ? (
        <p className="indie-shared-lead">
          <strong>{model.lead.title}</strong> también es el indie {week ? "de la semana" : year ? `de ${periodLabel}` : "del mes"}.
        </p>
      ) : (
        <FeaturedHero
          key={model.lead.gameId}
          granularity={granularity}
          indie
          lead={model.lead}
          periodPhrase={periodPhrase}
          timeline={model.timeline}
        />
      ))}
      {model && model.others.length > 0 ? (
        <ul className="featured-row indie-secondary" role="list">
          {model.others.map((item) => (
            <li className="min-w-0" key={item.gameId}>
              <FeaturedCard item={item} timeline={model.timeline} />
            </li>
          ))}
        </ul>
      ) : null}
    </section>
  );
}
