import { Link, useLocation, useNavigate, useSearchParams } from "react-router-dom";

import { PlatformSwitcher } from "../features/platform-catalogue/platform-switcher";
import { useInterests, usePlatformList } from "../features/platform-preferences/use-platform-preferences";
import { otherPlatforms, readDiscoveryPlatformKey, resolvePlatformContext } from "../features/platforms/platform-context";
import { useAnnualRankingDay } from "../features/rankings/annual-ranking-date";
import {
  ANNUAL_PREFERRED_PLATFORM, ANNUAL_RANKING_PATH, rankingDestination, readRankingFilters, readRankingSource,
  readSpanishRankingFilters, readsSpanishYear,
} from "../features/rankings/ranking-search";
import { PlatformRankingUnavailable, TopometroRanking } from "../features/rankings/topometro-ranking";

/** The ranking of the whole catalogue or, with `spanish`, of **Videojuegos españoles** (#614). */
export function TopometroPage({ spanish = false }: { spanish?: boolean }) {
  const [params] = useSearchParams();
  const { pathname } = useLocation();
  const annual = spanish ? readsSpanishYear(params) : pathname === ANNUAL_RANKING_PATH;
  const navigate = useNavigate();
  const day = useAnnualRankingDay();
  const source = readRankingSource(params);
  const filters = spanish ? readSpanishRankingFilters(params) : readRankingFilters(params, annual);
  const key = readDiscoveryPlatformKey(params);
  const preferred = key === ANNUAL_PREFERRED_PLATFORM;
  const directory = usePlatformList();
  const interests = useInterests();
  const platform = key && !preferred ? resolvePlatformContext(key, directory.data ?? []) : null;
  const destination = (next?: string) => rankingDestination(source, next, annual, filters);

  if (preferred && interests.status !== "ready") {
    if (interests.status === "pending") return <p role="status">Cargando tus plataformas…</p>;
    return <section className="page-container notice"><h1>Mis plataformas no está disponible</h1>
      <Link className="text-link" to={destination()}>Ver todas las plataformas</Link></section>;
  }
  if (key && !preferred && !platform) {
    if (directory.isPending) return <p role="status">Cargando plataforma…</p>;
    if (directory.isError) return <section className="page-container notice" role="alert">
      <h1>No se pudo leer la plataforma</h1>
      <button className="button" type="button" onClick={() => void directory.refetch()}>Reintentar</button>
    </section>;
    return <PlatformRankingUnavailable />;
  }
  const platformIds = preferred && interests.status === "ready"
    ? interests.platforms.map((option) => option.platformId).sort() : platform?.platformIds ?? [];
  return <TopometroRanking filters={filters} source={source} platform={platform ?? undefined}
    platformIds={platformIds} platformKey={key} annualDay={annual ? day : undefined}
    platformSelector={<PlatformSwitcher showMark current={platform}
      others={directory.data ? otherPlatforms(directory.data) : null} pathFor={(option) => destination(option.key)}
      filters={{ current: preferred ? "preferred" : platform ? null : "all", preferredAvailable: interests.status === "ready",
        onChange: (choice) => { void navigate(destination(choice === "preferred" ? ANNUAL_PREFERRED_PLATFORM : undefined)); } }} />}
  />;
}
