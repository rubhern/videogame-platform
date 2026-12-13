import { Link, useSearchParams } from "react-router-dom";

import { PlatformSwitcher } from "../features/platform-catalogue/platform-switcher";
import { useInterests, usePlatformList } from "../features/platform-preferences/use-platform-preferences";
import { otherPlatforms, PLATFORM_PARAM, readDiscoveryPlatformKey, resolvePlatformContext } from "../features/platforms/platform-context";
import { useAnnualRankingDay } from "../features/rankings/annual-ranking-date";
import { ANNUAL_PREFERRED_PLATFORM, annualRankingPath, annualRankingTitle, readRankingSource } from "../features/rankings/ranking-search";
import { TopometroRanking } from "../features/rankings/topometro-ranking";

export function AnnualRankingPage() {
  const [params, setParams] = useSearchParams();
  const day = useAnnualRankingDay();
  const indieOnly = params.get("indie") === "true";
  const source = readRankingSource(params);
  const platformKey = readDiscoveryPlatformKey(params);
  const directory = usePlatformList();
  const interests = useInterests();
  const preferred = platformKey === ANNUAL_PREFERRED_PLATFORM;
  const platform = platformKey === undefined || preferred
    ? null
    : resolvePlatformContext(platformKey, directory.data ?? []);
  const waitingForPlatform = platformKey !== undefined && !preferred && platform === null && directory.isPending;
  const waitingForPreferences = preferred && interests.status === "pending";
  const unavailable = platformKey !== undefined && (
    preferred
      ? interests.status !== "ready" && !waitingForPreferences
      : platform === null && !waitingForPlatform
  );

  if (unavailable) {
    return (
      <section className="hero-page topometro-page">
        <div className="page-container topometro-section">
          <h1 className="topometro-annual-title">{annualRankingTitle(undefined, indieOnly)}</h1>
          <div className="notice notice-info ranking-notice" role="status">
            <h2>{preferred ? "Mis plataformas no está disponible" : "No se pudo seleccionar la plataforma"}</h2>
            <Link className="text-link" to={annualRankingPath(source, undefined, indieOnly)}>Ver todas las plataformas</Link>
            {!preferred && directory.isError && (
              <button className="button" onClick={() => void directory.refetch()} type="button">Reintentar</button>
            )}
          </div>
        </div>
      </section>
    );
  }

  return (
    <TopometroRanking
      annual={{
        day,
        indieOnly,
        platformIds: preferred && interests.status === "ready"
          ? interests.platforms.map((option) => option.platformId).sort()
          : platform?.platformIds ?? [],
        platformName: preferred ? "tus plataformas" : platform?.name,
        platformKey,
        platformPending: waitingForPlatform || waitingForPreferences,
        platformSelector: (
          <PlatformSwitcher
            current={platform}
            others={directory.data === undefined ? null : otherPlatforms(directory.data)}
            pathFor={(option) => annualRankingPath(source, option.key, indieOnly)}
            filters={{
              current: preferred ? "preferred" : platformKey === undefined ? "all" : null,
              preferredAvailable: interests.status === "ready",
              onChange: (choice) => {
                setParams((previous) => {
                  const next = new URLSearchParams(previous);
                  if (choice === "preferred") next.set(PLATFORM_PARAM, ANNUAL_PREFERRED_PLATFORM);
                  else next.delete(PLATFORM_PARAM);
                  return next;
                }, { preventScrollReset: true });
              },
            }}
          />
        ),
      }}
      source={source}
    />
  );
}
