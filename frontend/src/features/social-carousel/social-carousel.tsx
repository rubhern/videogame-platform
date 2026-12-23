import { useQuery } from "@tanstack/react-query";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useSearchParams } from "react-router-dom";

import type { FeaturedReleasesResponse } from "../releases/featured-releases-api";
import {
  toFeaturedReleasesViewModel,
  type FeaturedReleasesViewModel,
} from "../releases/featured-releases-view-model";
import { readFeaturedSearch, type FeaturedGranularity } from "../releases/featured-search";
import type { ReleasesApiError } from "../releases/releases-api";
import { featuredReleasesQueryOptions } from "../releases/use-featured-releases-query";
import { canShareImages, saveBlob } from "../../shared/share-image/canvas-kit";
import { loadSlideAssets, paintSlide, slideToBlob, type SlideAssets } from "./slide-painter";
import {
  describeSlide,
  SLIDE_HEIGHT,
  SLIDE_WIDTH,
  toCarousel,
  type CarouselSlide,
  composeCaption,
  type Network,
  type ReadyCarousel,
} from "./carousel-model";

function fileName(stem: string, index: number): string {
  return `${stem}-${String(index + 1).padStart(2, "0")}.png`;
}

function SlideCanvas({ slide, index, total, assets, register, onPainted }: {
  slide: CarouselSlide;
  index: number;
  total: number;
  assets: SlideAssets | null;
  register: (canvas: HTMLCanvasElement | null) => void;
  onPainted: (index: number) => void;
}) {
  const canvas = useRef<HTMLCanvasElement | null>(null);
  // Painting synchronizes React's slide with the canvas, an external drawing surface; its images
  // load first, and a paint superseded by a newer slide never reaches the canvas.
  useEffect(() => {
    let current = true;
    if (canvas.current !== null && assets !== null) {
      void paintSlide(canvas.current, slide, assets, { index, total }, () => current)
        .then((painted) => { if (painted && current) onPainted(index); });
    }
    return () => { current = false; };
  }, [slide, index, total, assets, onPainted]);
  return <canvas className="social-slide-canvas" width={SLIDE_WIDTH} height={SLIDE_HEIGHT}
    role="img" aria-label={describeSlide(slide)}
    ref={(element) => { canvas.current = element; register(element); }} />;
}

function CarouselPreview({ carousel, network, opening, onEdit }: {
  carousel: ReadyCarousel;
  network: Network;
  opening: string;
  onEdit: (value: string) => void;
}) {
  const caption = composeCaption(carousel, network, opening);
  const slides = network === "X" ? carousel.slides.slice(0, 4) : carousel.slides;
  const stem = network === "X" ? `${carousel.fileStem}-x` : carousel.fileStem;
  const [assets, setAssets] = useState<SlideAssets | null>(null);
  const [shareable] = useState(canShareImages);
  const [outcome, setOutcome] = useState("");
  const [painted, setPainted] = useState<ReadonlySet<number>>(() => new Set());
  const canvases = useRef<(HTMLCanvasElement | null)[]>([]);
  const markPainted = useCallback((index: number) => {
    setPainted((current) => current.has(index) ? current : new Set(current).add(index));
  }, []);

  useEffect(() => {
    let active = true;
    void loadSlideAssets().then((loaded) => { if (active) setAssets(loaded); });
    return () => { active = false; };
  }, []);

  async function slideFiles(): Promise<File[] | null> {
    const blobs = await Promise.all(slides.map((_, index) => {
      const canvas = canvases.current[index];
      return canvas ? slideToBlob(canvas) : Promise.resolve(null);
    }));
    if (blobs.some((blob) => blob === null)) return null;
    return blobs.map((blob, index) => new File([blob as Blob], fileName(stem, index), { type: "image/png" }));
  }

  async function downloadOne(index: number) {
    const canvas = canvases.current[index];
    const blob = canvas ? await slideToBlob(canvas) : null;
    if (blob === null) {
      setOutcome("No se pudo generar la imagen. Recarga la página e inténtalo de nuevo.");
      return;
    }
    saveBlob(blob, fileName(stem, index));
    setOutcome(`Imagen ${index + 1} descargada.`);
  }

  async function downloadAll() {
    const files = await slideFiles();
    if (files === null) {
      setOutcome("No se pudieron generar las imágenes. Recarga la página e inténtalo de nuevo.");
      return;
    }
    files.forEach((file) => saveBlob(file, file.name));
    setOutcome(`${files.length} imágenes descargadas.`);
  }

  async function share() {
    const files = await slideFiles();
    if (files === null) {
      setOutcome("No se pudieron generar las imágenes. Recarga la página e inténtalo de nuevo.");
      return;
    }
    try {
      await navigator.share({ files, text: caption.text });
      setOutcome("Imágenes enviadas a la aplicación elegida.");
    } catch (error) {
      setOutcome(error instanceof DOMException && error.name === "AbortError"
        ? "" : "No se pudieron compartir. Descárgalas y súbelas a mano.");
    }
  }

  async function copyCaption() {
    try {
      await navigator.clipboard.writeText(caption.text);
      setOutcome("Texto copiado.");
    } catch {
      setOutcome("No se pudo copiar: selecciona el texto y cópialo a mano.");
    }
  }

  const ready = painted.size === slides.length;
  return <>
    <div className="admin-control-actions">
      <button className="button button-primary" type="button" disabled={!ready}
        onClick={() => { void downloadAll(); }}>Descargar todas</button>
      {shareable ? <button className="button" type="button" disabled={!ready || !caption.valid}
        onClick={() => { void share(); }}>Compartir imágenes</button> : null}
      {!ready ? <p className="admin-quiet" role="status">Preparando las imágenes…</p> : null}
    </div>
    {network === "X" && carousel.slides.length > slides.length
      ? <p className="admin-quiet">Para X se exportan la portada y los tres primeros juegos de Destacados.</p> : null}
    <ol className="social-slides" aria-label={`Diapositivas del carrusel (${slides.length})`}>
      {slides.map((slide, index) => <li className="social-slide" key={`${carousel.period}-${index}`}>
        <SlideCanvas slide={slide} index={index} total={slides.length} assets={assets}
          onPainted={markPainted} register={(canvas) => { canvases.current[index] = canvas; }} />
        <div className="social-slide-foot">
          <span>{index + 1} de {slides.length}</span>
          <button className="button" type="button" disabled={!ready}
            aria-label={`Descargar diapositiva ${index + 1}`}
            onClick={() => { void downloadOne(index); }}>Descargar</button>
        </div>
      </li>)}
    </ol>
    <div className="admin-field">
      <label htmlFor="social-opening">Entradilla para {network} (opcional)</label>
      <textarea id="social-opening" rows={3} maxLength={1500} className="admin-prompt social-opening" value={opening}
        placeholder="¿Qué juego merece un hueco en tu lista y por qué?"
        onChange={(event) => { setOutcome(""); onEdit(event.target.value); }} />
    </div>
    <div className="admin-field">
      <label htmlFor="social-caption">Texto de la publicación</label>
      <textarea id="social-caption" className="admin-prompt" readOnly rows={14} value={caption.text} />
    </div>
    {caption.count !== null ? <p className="admin-quiet" role="status">
      X · {caption.count}/280 caracteres.
      {caption.omitted > 0 ? ` Se incluyen ${carousel.lines.length - caption.omitted} de ${carousel.lines.length} juegos en el texto.` : ""}
      {!caption.valid ? " Revisa o acorta la entradilla para poder copiar o compartir." : ""}
    </p> : null}
    <div className="admin-control-actions">
      <button className="button" type="button" disabled={!caption.valid} onClick={() => { void copyCaption(); }}>Copiar texto</button>
    </div>
    <p className="admin-quiet" role="status">{outcome}</p>
  </>;
}

function Publication({ carousel, network }: { carousel: ReadyCarousel; network: Network }) {
  const [openings, setOpenings] = useState({ Instagram: "", X: "" });
  return <CarouselPreview key={network} carousel={carousel} network={network} opening={openings[network]}
    onEdit={(value) => setOpenings({ ...openings, [network]: value })} />;
}

export function SocialCarousel() {
  const [params, setParams] = useSearchParams();
  const [network, setNetwork] = useState<Network>("Instagram");
  // The catalogue's other tabs already own "month".
  const query = new URLSearchParams();
  const month = params.get("socialMonth");
  if (month === "current") query.set("granularity", "month");
  else if (month !== null) query.set("month", month);
  else if (params.has("week")) query.set("week", params.get("week") ?? "");
  // The carousel is prepared weekly, whatever period Destacados opens on.
  else query.set("granularity", "week");
  const search = readFeaturedSearch(query);
  const monthly = search.granularity === "month";
  const label = monthly ? "Mes" : "Semana";
  const phrase = monthly ? "del mes" : "de la semana";
  const featured = useQuery<FeaturedReleasesResponse, ReleasesApiError, FeaturedReleasesViewModel>({
    ...featuredReleasesQueryOptions(search),
    select: toFeaturedReleasesViewModel,
  });
  const data = featured.data;
  const carousel = useMemo(() => data && toCarousel(data), [data]);

  function select(granularity: FeaturedGranularity, period: string | null = null) {
    const updated = new URLSearchParams(params);
    updated.delete("socialMonth");
    updated.delete("week");
    if (granularity === "month") updated.set("socialMonth", period ?? "current");
    else if (period) updated.set("week", period);
    setParams(updated);
  }

  return <section className="admin-section" aria-labelledby="social-title">
    <h2 id="social-title">Carrusel de destacados</h2>
    <p className="admin-lead">Elige el periodo y la red. Para programar el próximo mes, selecciona Mes y
      luego Mes siguiente. Descarga las imágenes y copia el texto en tu gestor de redes.</p>
    <div className="admin-control-actions" role="group" aria-label="Periodo">
      {(["week", "month"] as const).map((unit) => <button key={unit} type="button"
        className={unit === search.granularity ? "button button-primary" : "button"}
        aria-pressed={unit === search.granularity} onClick={() => { if (unit !== search.granularity) select(unit); }}>
        {unit === "month" ? "Mes" : "Semana"}</button>)}
    </div>
    <div className="admin-control-actions social-week">
      <button className="button" type="button" disabled={!data?.previous}
        onClick={() => { if (data?.previous) select(search.granularity, data.previous.period); }}>{label} anterior</button>
      <button className="button" type="button" disabled={!data || data.isCurrent}
        onClick={() => select(search.granularity)}>{label} actual</button>
      <button className="button" type="button" disabled={!data?.next}
        onClick={() => { if (data?.next) select(search.granularity, data.next.period); }}>{label} siguiente</button>
    </div>
    {data ? <h3>{data.periodLabel}</h3> : null}
    <div className="admin-control-actions" role="group" aria-label="Red social">
      {(["Instagram", "X"] as const).map((name) => <button key={name} type="button"
        className={network === name ? "button button-primary" : "button"}
        aria-pressed={network === name} onClick={() => setNetwork(name)}>{name}</button>)}
    </div>
    {featured.isPending ? <p className="result-count" role="status">Cargando los destacados {phrase}…</p>
      : featured.isError ? <div className="notice notice-danger" role="alert">
        <h3>No se pudieron leer los destacados {phrase}</h3>
        <p>{featured.error.status === 422 ? "Periodo fuera del intervalo disponible." : "Inténtalo de nuevo en unos momentos."}</p>
        <div className="admin-control-actions">
          <button className="button" type="button" onClick={() => { void featured.refetch(); }}>Reintentar</button>
          {search.period ? <button className="button" type="button" onClick={() => select(search.granularity)}>
            Volver al periodo actual</button> : null}
        </div>
        {featured.error.correlationId ? <p className="notice-reference">Referencia para soporte: {featured.error.correlationId}</p> : null}
      </div>
        : carousel?.status === "empty" ? <div className="notice notice-empty" role="status">
          <h3>No hay lanzamientos destacados {monthly ? "este mes" : "esta semana"}</h3>
          <p>Sin fechas confirmadas para {carousel.range} no se genera ninguna imagen.</p>
        </div>
          : carousel?.status === "ready" ? <Publication key={carousel.period} carousel={carousel} network={network} /> : null}
  </section>;
}
