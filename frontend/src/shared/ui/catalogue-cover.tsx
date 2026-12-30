import { useState } from "react";
import { Link } from "react-router-dom";

type CatalogueCoverProps = {
  cover: {
    url: string;
    alternativeText: string;
  } & (
    | { kind: "provider"; attribution: { label: string; sourceUrl: string } }
    | { kind: "local-preview"; attribution: { label: string; sourceUrl: string } }
    | { kind: "fallback" }
  );
  to?: string;
  /** History state the cover link carries, such as a game page's origin. */
  linkState?: unknown;
  /**
   * Catalogue cards omit the caption so the cover keeps the space; the game detail
   * page owns the visible attribution and source link required by ADR-0001.
   */
  caption?: boolean;
  backdropCredit?: { label: string; sourceUrl: string };
  /**
   * A cover in a page's opening view: fetched first and never deferred, because it is the page's
   * largest paint (#656). Every other cover loads lazily.
   */
  priority?: boolean;
};

export function CatalogueCover({ cover, to, linkState, caption = true, backdropCredit, priority = false }: CatalogueCoverProps) {
  const [failedUrl, setFailedUrl] = useState<string | null>(null);
  const hasImageAttribution = cover.kind !== "fallback";
  const failed = hasImageAttribution && failedUrl === cover.url;
  const attribution = hasImageAttribution && !failed ? cover.attribution : null;

  const sameCredit = backdropCredit && attribution?.sourceUrl === backdropCredit.sourceUrl &&
    attribution.label === backdropCredit.label;

  const image = (
    <img
      alt={failed ? "Portada oficial no disponible" : cover.alternativeText}
      className="catalogue-cover"
      fetchPriority={priority ? "high" : undefined}
      height={400}
      loading={priority ? "eager" : "lazy"}
      onError={() => {
        if (hasImageAttribution) {
          setFailedUrl(cover.url);
        }
      }}
      src={failed ? "/assets/covers/fallback.svg" : cover.url}
      width={300}
    />
  );

  return (
    <figure className="cover-figure">
      {to === undefined ? (
        <div className="cover-link cover-static">{image}</div>
      ) : (
        <Link className="cover-link" state={linkState} to={to} tabIndex={-1}>
          {image}
        </Link>
      )}
      {caption ? (
        <figcaption className="cover-caption">
          {attribution === null ? (
            "Portada oficial no disponible"
          ) : (
            <>
              {sameCredit ? "Portada y fondo: " : "Portada: "}
              <a className="text-link" href={attribution.sourceUrl} rel="noreferrer">
                {attribution.label}
              </a>
            </>
          )}
          {backdropCredit && !sameCredit ? (
            <>
              {" · Fondo: "}
              <a className="text-link" href={backdropCredit.sourceUrl} rel="noreferrer">
                {backdropCredit.label}
              </a>
            </>
          ) : null}
        </figcaption>
      ) : null}
    </figure>
  );
}
