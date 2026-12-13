import { useState, type CSSProperties } from "react";

import type { FeaturedArt } from "./featured-releases-view-model";

type FeaturedArtFrameProps = {
  /** The image, then the steps a failed load falls back to, ending at the product fallback. */
  art: FeaturedArt[];
  scale: "hero" | "card";
  deferred?: boolean;
};

export function FeaturedHeroArt({ art, lightUrl, deferred = false }: { art: FeaturedArt[]; lightUrl: string; deferred?: boolean }) {
  const light = { "--art": `url(${JSON.stringify(lightUrl)})` } as CSSProperties;
  return (
    <>
      <div aria-hidden="true" className="featured-hero-light" style={light} />
      <div className="featured-hero-visual">
        <FeaturedArtFrame art={art} scale="hero" deferred={deferred} />
      </div>
    </>
  );
}

/**
 * From this width-to-height ratio a loaded image is a panoramic banner. Provider banners place
 * their subject anywhere across a 3:1 strip, so the hero shows most of their width instead of a
 * landscape crop that keeps only the middle.
 */
const PANORAMA_RATIO = 2.2;

/**
 * The provider delivers `url` within 1920x1080 and `compactUrl` within 1280x720 (#656). A hero
 * offers both, so a phone takes the compact one: it is the largest paint and the bytes decide it.
 * The server's `FirstPaintImages` preloads a home hero with the same sources and sizes.
 */
const HERO_SOURCES = (current: FeaturedArt) =>
  current.compactUrl === current.url ? undefined : `${current.compactUrl} 1280w, ${current.url} 1920w`;

/**
 * One landscape featured frame. A `fill` image is cropped to the frame; any other image is shown
 * whole over its own blurred light, so a portrait cover is presented on purpose and never stretched
 * or cropped. A loaded image's own ratio marks a panoramic banner for the hero's wider framing. When
 * a provider image fails to load, the frame steps down to the next source and finally to the
 * product-owned fallback, so the composition never breaks.
 */
export function FeaturedArtFrame({ art, scale, deferred = false }: FeaturedArtFrameProps) {
  const [step, setStep] = useState(0);
  const [panorama, setPanorama] = useState(false);
  // The source the browser chose for this frame's current image, keyed by that image.
  const [loaded, setLoaded] = useState<{ source: string; chosen: string } | null>(null);
  const current = art[Math.min(step, art.length - 1)];
  if (current === undefined) {
    return null;
  }
  const hero = scale === "hero";
  const source = hero ? current.url : current.compactUrl;
  // The contained light reuses the image the browser chose, so it never adds a second download.
  const lightSource = !hero ? source : loaded?.source === source ? loaded.chosen : null;
  const light =
    current.presentation === "contain" && lightSource !== null
      ? ({ "--art": `url(${JSON.stringify(lightSource)})` } as CSSProperties)
      : undefined;

  return (
    <div
      className={`featured-art featured-art-${current.presentation}`}
      data-art-kind={current.kind}
      data-art-shape={panorama ? "panorama" : undefined}
      style={light}
    >
      <img
        alt={current.alt}
        className="featured-art-image"
        decoding="async"
        fetchPriority={hero && !deferred ? "high" : undefined}
        loading={hero && !deferred ? "eager" : "lazy"}
        onError={() => {
          setPanorama(false);
          setStep((value) => Math.min(value + 1, art.length - 1));
        }}
        onLoad={(event) => {
          const { currentSrc, naturalWidth, naturalHeight } = event.currentTarget;
          setLoaded({ source, chosen: currentSrc || source });
          setPanorama(naturalHeight > 0 && naturalWidth / naturalHeight >= PANORAMA_RATIO);
        }}
        sizes={hero ? "100vw" : undefined}
        src={source}
        srcSet={hero ? HERO_SOURCES(current) : undefined}
      />
    </div>
  );
}
