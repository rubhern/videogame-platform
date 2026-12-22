import twitterText from "twitter-text";

import type { FeaturedArt, FeaturedItem, FeaturedReleasesViewModel } from "../releases/featured-releases-view-model";
import { featuredSearchPath } from "../releases/featured-search";
import { formatWeekRange } from "../releases/featured-releases-view-model";
import { shortMonthName } from "../../shared/catalogue/release-date";
import { isPlatformLogoName, type PlatformLogoName } from "../../shared/catalogue/platform-logo-assets";
import { platformIcon } from "../../shared/catalogue/taxonomy-icons";

/** An Instagram portrait slide; X and Bluesky accept the same 4:5 ratio. */
export const SLIDE_WIDTH = 1080;
export const SLIDE_HEIGHT = 1350;
/** Destacados ranks one featured release plus up to five more; the carousel never shows more. */
export const MAX_GAME_SLIDES = 6;
export const SITE_HOST = "gameometro.com";

/**
 * An image a slide draws. `fill` crops landscape art to the frame; `contain` shows a portrait cover
 * whole over its own blurred light, never stretched.
 */
export type SlideImage = { url: string; fit: "fill" | "contain" };

/** A calendar day set as the slide's date seal: `24` beside `MARTES` and `NOV 2026`. */
export type SlideDay = { day: string; weekday: string; monthYear: string };

export type SlidePlatform = { name: string; logo: PlatformLogoName | null };

export type CoverSlide = {
  kind: "cover";
  /** `Lanzamientos de la`, then the lit word `semana`. */
  heading: { lead: string; accent: string };
  /** `23–29 nov 2026`, as Destacados's period selector shows it. */
  range: string;
  /** Every featured game's cover, in rank order. */
  covers: SlideImage[];
};

export type GameSlide = {
  kind: "game";
  /** The period's most important release, introduced as `Lanzamiento de la semana`. */
  featured: boolean;
  periodName: string;
  title: string;
  day: SlideDay;
  /** The visible release date in words for assistive technology. */
  date: string;
  platforms: SlidePlatform[];
  genres: string[];
  /** The game's landscape art, else its cover shown whole, else the product's own fallback. */
  art: SlideImage;
};

export type ClosingSlide = {
  kind: "closing";
  question: { lead: string; accent: string; end: string };
  lines: string[];
  host: string;
  cue: string;
  credit: string;
};

export type CarouselSlide = CoverSlide | GameSlide | ClosingSlide;

export type Carousel =
  | {
      status: "ready";
      period: string;
      range: string;
      slides: CarouselSlide[];
      heading: string;
      lines: string[];
      link: string;
      /** `gameometro-lanzamientos-2026-W47`, the stem of every exported file. */
      fileStem: string;
    }
  | { status: "empty"; period: string; range: string };

export const CREDIT = "Datos e imágenes: IGDB";
const HASHTAGS = "#Gameómetro #Lanzamientos #Videojuegos";
const FALLBACK_COVER = "/assets/covers/fallback.svg";
const FALLBACK_ART = "/assets/featured/fallback.svg";
const WEEKDAYS = ["domingo", "lunes", "martes", "miércoles", "jueves", "viernes", "sábado"] as const;

/** The seal of a `YYYY-MM-DD` calendar day; the weekday follows from the date itself. */
export function toSlideDay(value: string | null): SlideDay | null {
  const match = value === null ? null : /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (match === null) return null;
  const [, year = "", month = "", day = ""] = match;
  const date = new Date(0);
  date.setUTCFullYear(Number(year), Number(month) - 1, Number(day));
  const monthName = shortMonthName(month);
  const weekday = WEEKDAYS[date.getUTCDay()];
  if (monthName === null || weekday === undefined) return null;
  return { day: String(Number(day)), weekday: weekday.toUpperCase(), monthYear: `${monthName.toUpperCase()} ${year}` };
}

function toImage(art: FeaturedArt | undefined): SlideImage | null {
  return art === undefined ? null : { url: art.url, fit: art.kind === "cover" ? "contain" : "fill" };
}

/** Landscape art first, whatever the featured position preferred, then the cover, then the fallback. */
function gameArt(item: FeaturedItem): SlideImage {
  return toImage(item.art.find((art) => art.kind === "artwork" || art.kind === "screenshot"))
    ?? toImage(item.art.find((art) => art.kind === "cover"))
    ?? (item.cover.kind === "provider" ? { url: item.cover.url, fit: "contain" } : { url: FALLBACK_ART, fit: "fill" });
}

/** Every platform the game launches on in this period, once each and in release order. */
function platforms(item: FeaturedItem): SlidePlatform[] {
  const seen = new Set<string>();
  const result: SlidePlatform[] = [];
  for (const group of item.releaseGroups) {
    group.platforms.forEach((name, index) => {
      const icon = platformIcon(group.platformIds[index] ?? "", name);
      const logo = isPlatformLogoName(icon) ? icon : null;
      const key = logo ?? `name:${name}`;
      if (seen.has(key)) return;
      seen.add(key);
      result.push({ name, logo });
    });
  }
  return result;
}

function toGameSlide(item: FeaturedItem, day: SlideDay, date: string, featured: boolean, periodName: string): GameSlide {
  return {
    kind: "game",
    featured,
    periodName,
    title: item.title,
    day,
    date,
    platforms: platforms(item),
    genres: item.genres.slice(0, 2).map((genre) => genre.name),
    art: gameArt(item),
  };
}

export type Network = "Instagram" | "X";
export type ReadyCarousel = Extract<Carousel, { status: "ready" }>;

export function composeCaption(carousel: ReadyCarousel, network: Network, opening: string) {
  const { heading, lines, link } = carousel;
  const intro = opening.trim();
  const join = (...parts: string[]) => parts.filter(Boolean).join("\n\n");
  if (network === "Instagram") {
    const text = join(intro, heading, lines.join("\n"), `Más información en ${SITE_HOST}. Enlace en el perfil.`, HASHTAGS);
    return { text, count: null, valid: true, omitted: 0 };
  }

  // X counts URLs at their shortened length. Keep the editor's opening and whole titles.
  const start = intro || heading;
  const included = [...lines];
  const draft = () => join(start, included.join("\n"), link, HASHTAGS);
  while (included.length && twitterText.parseTweet(draft()).weightedLength > 280) included.pop();
  const text = draft();
  const { weightedLength, valid } = twitterText.parseTweet(text);
  return { text, count: weightedLength, valid, omitted: lines.length - included.length };
}

export function toCarousel(featured: FeaturedReleasesViewModel): Carousel {
  const { period, granularity } = featured;
  const monthly = granularity === "month";
  const periodName = monthly ? "del mes" : "de la semana";
  const range = monthly ? featured.periodPhrase : formatWeekRange(featured.window.from, featured.window.to);
  const items = featured.lead === null ? [] : [featured.lead, ...featured.others].slice(0, MAX_GAME_SLIDES);
  const dated = items.flatMap((item) => {
    const [release] = item.releaseGroups;
    const date = release?.day;
    const day = toSlideDay(date ?? null);
    return release && date && day ? [{ item, date, day, label: release.date,
      line: `${day.day} ${shortMonthName(date.slice(5, 7))} · ${item.title}` }] : [];
  });
  if (!dated.length) return { status: "empty", period, range };
  const games = dated.map(({ item, day, label }, index) => toGameSlide(item, day, label, index === 0, periodName));
  const campaign = monthly ? "monthly-carousel" : "weekly-carousel";
  const path = featuredSearchPath({ granularity, period });
  return {
    status: "ready",
    period,
    range,
    heading: `Lanzamientos destacados ${monthly ? "de " : ""}${range}:`,
    lines: dated.toSorted((a, b) => a.date.localeCompare(b.date)).map(({ line }) => line),
    link: `https://${SITE_HOST}${path}&utm_source=x&utm_medium=social&utm_campaign=${campaign}`,
    slides: [
      {
        kind: "cover",
        heading: monthly ? { lead: "Lanzamientos del", accent: "mes" } : { lead: "Lanzamientos de la", accent: "semana" },
        range: featured.periodLabel,
        covers: dated.map(({ item }) => ({ url: item.cover.kind === "fallback" ? FALLBACK_COVER : item.cover.url, fit: "fill" })),
      },
      ...games,
      {
        kind: "closing",
        question: { lead: "¿Cuál vas a ", accent: "jugar", end: "?" },
        lines: [`Todos los lanzamientos ${periodName},`, "filtrados por tus plataformas"],
        host: SITE_HOST,
        cue: "Enlace en el perfil",
        credit: CREDIT,
      },
    ],
    fileStem: `gameometro-lanzamientos-${period}`,
  };
}

/** The accessible description of a slide, which the drawn image cannot carry itself. */
export function describeSlide(slide: CarouselSlide): string {
  if (slide.kind === "cover") {
    const count = slide.covers.length;
    return `Portada: ${slide.heading.lead} ${slide.heading.accent}, ${slide.range}. ${count} ${count === 1 ? "portada" : "portadas"} de juegos.`;
  }
  if (slide.kind === "closing") {
    return `Cierre: ${slide.question.lead}${slide.question.accent}${slide.question.end} ${slide.lines.join(" ")}. ${slide.host}. ${slide.cue}. ${slide.credit}.`;
  }
  const parts = [
    slide.featured ? `Lanzamiento ${slide.periodName}: ${slide.title}` : slide.title,
    slide.date,
    slide.platforms.map((platform) => platform.name).join(", ") || null,
    slide.genres.join(" · ") || null,
  ];
  return `${parts.filter((part): part is string => part !== null).join(". ")}.`;
}
