import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { Link, useSearchParams } from "react-router-dom";

import {
  AdministrationError, getSynchronizationStatus, SYNCHRONIZATION_STATUS_KEY, type SynchronizationStatus,
} from "../features/catalogue-administration/administration-api";
import { CatalogueTranslations } from "../features/catalogue-administration/catalogue-translations";
import { EditorialAttention } from "../features/catalogue-administration/editorial-attention";
import { GameOfTheYearEditions } from "../features/catalogue-administration/game-of-the-year-editions";
import { HistoricalSynchronization } from "../features/catalogue-administration/historical-synchronization";
import { ProductSettings } from "../features/catalogue-administration/product-settings";
import { CoverageExplorer, MAX_YEAR, MIN_YEAR } from "../features/catalogue-administration/coverage-explorer";
import { ReviewModeration } from "../features/catalogue-administration/review-moderation";
import { SpanishOrigin } from "../features/catalogue-administration/spanish-origin";
import { RunControls } from "../features/catalogue-administration/synchronization-control";
import { SynchronizationRequest } from "../features/catalogue-administration/synchronization-request";
import {
  readRequestedRun, type RequestedRun,
} from "../features/catalogue-administration/synchronization-request-state";
import { CurrentRunPanel, RecentRuns } from "../features/catalogue-administration/synchronization-runs";
import { SocialCarousel } from "../features/social-carousel/social-carousel";
import { authenticationStartUrl } from "../features/session/auth-entry";
import { useSession } from "../features/session/use-session";
import { HeroTitle } from "../shared/ui/hero-title";

const ADMIN_GROUPS = [
  { label: "Sincronización y cobertura", sections: [
    { id: "ejecuciones", label: "Ejecuciones" },
    { id: "cobertura", label: "Cobertura" },
    { id: "historica", label: "Sincronización histórica" },
    { id: "traducciones", label: "Traducciones" },
  ] },
  { label: "Interés editorial", sections: [
    { id: "interes", label: "Destacados por periodo" },
    { id: "anual", label: "Lo mejor del año" },
    { id: "espanoles-anual", label: "Españoles del año" },
    { id: "goty", label: "GOTY" },
    { id: "espanoles", label: "Videojuegos españoles" },
  ] },
  { label: "Comunidad", sections: [
    { id: "resenas", label: "Reseñas" },
  ] },
  { label: "Configuración", sections: [
    { id: "ajustes", label: "Ajustes" },
    { id: "topometro", label: "TOPómetro" },
    { id: "redes", label: "Redes sociales" },
  ] },
] as const;

type AdminGroup = typeof ADMIN_GROUPS[number];
type AdminSection = AdminGroup["sections"][number]["id"];

/** While a run is in flight the status is read again on this cadence; no push channel exists. */
const RUNNING_REFRESH_MS = 15_000;
/** A run this page requested, or one asked to stop, is followed more closely until it finishes. */
const REQUESTED_REFRESH_MS = 5_000;

function selectedYear(value: string | null, fallback: number): number {
  const year = value !== null && /^\d{4}$/.test(value) ? Number(value) : fallback;
  return year >= MIN_YEAR && year <= MAX_YEAR ? year : fallback;
}

function selectedMonth(value: string | null): number | null {
  if (value === null || !/^\d{1,2}$/.test(value)) return null;
  const month = Number(value);
  return month >= 1 && month <= 12 ? month : null;
}

function SignInRequired() {
  return <div className="notice notice-empty" role="status">
    <p className="notice-kicker">Sesión</p>
    <h2>Necesitas una sesión activa</h2>
    <p>Inicia sesión con una cuenta de operador del catálogo para acceder a la administración.</p>
    <a className="button button-primary" href={authenticationStartUrl("/administracion/catalogo")}>Iniciar sesión</a>
  </div>;
}

function AccessDenied() {
  return <div className="notice notice-warning" role="status">
    <p className="notice-kicker">Acceso restringido</p>
    <h2>Tu cuenta no puede administrar el catálogo</h2>
    <p>
      Esta vista solo está disponible para cuentas con el rol de operador del catálogo. Si acabas de
      recibirlo, cierra la sesión y vuelve a entrar.
    </p>
    <Link className="button button-primary" to="/">Volver al inicio</Link>
  </div>;
}

function AdminNavigation({ group, active, params }: {
  group: AdminGroup; active: AdminSection; params: URLSearchParams;
}) {
  function destination(section: AdminSection) {
    const next = new URLSearchParams(params);
    next.set("tab", section);
    return { search: next.toString() };
  }

  return <div className="admin-navigation">
    <nav aria-label="Grupos de administración" className="admin-groups">
      {ADMIN_GROUPS.map(item => (
        <Link key={item.label} className="admin-group-link"
          aria-current={item === group ? "true" : undefined}
          to={destination(item === group ? active : item.sections[0].id)}>
          {item.label}
        </Link>
      ))}
    </nav>
    <nav aria-label={group.label} className="admin-sections">
      {group.sections.map(section => (
        <Link key={section.id} className="admin-section-link"
          aria-current={section.id === active ? "page" : undefined} to={destination(section.id)}>
          {section.label}
        </Link>
      ))}
    </nav>
  </div>;
}

export function CatalogueAdministrationPage() {
  const session = useSession();
  const [params] = useSearchParams();
  const tab = params.get("tab");
  const requestedSection = tab === "indies" ? "interes" : tab;
  const group = ADMIN_GROUPS.find(item => item.sections.some(section => section.id === requestedSection)) ?? ADMIN_GROUPS[0];
  const active = group.sections.find(section => section.id === requestedSection) ?? group.sections[0];
  // Freshness is judged against one instant per visit, so every row reads against the same now.
  const [now] = useState(() => new Date());
  const year = selectedYear(params.get("year"), now.getUTCFullYear());
  const month = selectedMonth(params.get("month"));
  const authenticated = session.data?.authenticated === true;
  const csrfToken = session.data?.authenticated === true ? session.data.csrfToken : null;
  // The run this visit requested; its progress is read from the ordinary status, never stored.
  const [requested, setRequested] = useState<RequestedRun | null>(null);
  const status = useQuery<SynchronizationStatus, AdministrationError>({
    queryKey: SYNCHRONIZATION_STATUS_KEY,
    queryFn: ({ signal }) => getSynchronizationStatus(signal),
    enabled: authenticated,
    staleTime: 0,
    refetchInterval: (query) => {
      const phase = requested ? readRequestedRun(requested, query.state.data, query.state.dataUpdatedAt).phase : null;
      if (phase === "accepted" || phase === "running") return REQUESTED_REFRESH_MS;
      const current = query.state.data?.currentRun;
      if (current?.stopRequestedAt) return REQUESTED_REFRESH_MS;
      return current ? RUNNING_REFRESH_MS : false;
    },
  });
  const code = status.error?.code;

  return <section className="hero-page admin-page" aria-labelledby="admin-title">
    <div className="page-container">
      <header className="page-head">
        <HeroTitle id="admin-title" title="Administración del catálogo" />
      </header>
      {session.isPending ? <p className="result-count" role="status">Comprobando sesión…</p>
        : session.isError ? <div className="notice notice-danger" role="alert">
          <p className="notice-kicker">Sesión</p>
          <p>No se pudo comprobar tu sesión.</p>
          <button className="button button-danger" type="button" onClick={() => { void session.refetch(); }}>Reintentar</button>
        </div>
          : !authenticated || code === "AUTHENTICATION_REQUIRED" ? <SignInRequired />
            : code === "ACCESS_DENIED" ? <AccessDenied />
              : status.isError ? <div className="notice notice-danger" role="alert">
                <p className="notice-kicker">Error de carga</p>
                <h2>No se pudo leer el estado de la sincronización</h2>
                <p>Los datos del catálogo no han cambiado. Inténtalo de nuevo en unos momentos.</p>
                <button className="button button-danger" type="button" onClick={() => { void status.refetch(); }}>Reintentar</button>
                {status.error.correlationId ? <p className="notice-reference">Referencia para soporte: {status.error.correlationId}</p> : null}
              </div>
                : status.isPending ? <p className="result-count" role="status">Cargando el estado de la sincronización…</p>
                  : <>
                    <AdminNavigation group={group} active={active.id} params={params} />
                    <section className="admin-panel" aria-label={`Contenido de ${active.label}`}>
                    {active.id === "ejecuciones" ? <>
                    {csrfToken ? <section className="admin-section" aria-labelledby="admin-request-title">
                      <h2 id="admin-request-title">Solicitar sincronización</h2>
                      <p className="admin-lead">
                        Sincroniza con el proveedor los juegos que se lanzan entre dos fechas, con la misma
                        reconciliación que la sincronización programada. La solicitud responde en cuanto la
                        ejecución empieza; su progreso y su resultado se leen de su estado.
                      </p>
                      <SynchronizationRequest csrfToken={csrfToken} status={status.data}
                        statusReadAt={status.dataUpdatedAt} requested={requested} onAccepted={setRequested} />
                    </section> : null}
                    <section className="admin-section" aria-labelledby="admin-current-title">
                      <div className="admin-section-head">
                        <h2 id="admin-current-title">Ejecución actual</h2>
                        <button className="button" type="button" disabled={status.isFetching}
                          onClick={() => { void status.refetch(); }}>
                          {status.isFetching ? "Actualizando…" : "Actualizar estado"}
                        </button>
                      </div>
                      <CurrentRunPanel run={status.data.currentRun} />
                      {csrfToken ? <RunControls csrfToken={csrfToken} status={status.data} /> : null}
                    </section>
                    <section className="admin-section" aria-labelledby="admin-runs-title">
                      <h2 id="admin-runs-title">Ejecuciones recientes</h2>
                      <p className="admin-lead">
                        Historial operativo limitado a las últimas ejecuciones conservadas. Una ejecución
                        fallida, interrumpida o abandonada nunca cambia la cobertura ya registrada.
                      </p>
                      <RecentRuns status={status.data} />
                    </section>
                    </> : active.id === "traducciones" && csrfToken ? <CatalogueTranslations csrfToken={csrfToken} />
                      : (active.id === "interes" || active.id === "anual" || active.id === "espanoles-anual") && csrfToken
                      ? <EditorialAttention key={active.id} section={active.id} csrfToken={csrfToken} now={now} />
                      : (active.id === "ajustes" || active.id === "topometro") && csrfToken ? <ProductSettings key={active.id} rankings={active.id === "topometro"} csrfToken={csrfToken} />
                      : active.id === "goty" && csrfToken ? <GameOfTheYearEditions csrfToken={csrfToken} now={now} />
                      : active.id === "espanoles" && csrfToken ? <SpanishOrigin csrfToken={csrfToken} />
                      : active.id === "resenas" && csrfToken ? <ReviewModeration csrfToken={csrfToken} />
                      : active.id === "redes" ? <SocialCarousel />
                      : active.id === "historica" && csrfToken ? <HistoricalSynchronization csrfToken={csrfToken} ordinary={status.data} /> : <section className="admin-section" aria-labelledby="admin-coverage-title">
                      <h2 id="admin-coverage-title">Cobertura histórica</h2>
                      <dl className="admin-glossary">
                        <div>
                          <dt>Cubierto</dt>
                          <dd>
                            Una sincronización leyó por completo esas fechas de lanzamiento en el momento indicado.
                            No garantiza que el proveedor no cambie esos datos después.
                          </dd>
                        </div>
                        <div>
                          <dt>Nunca cubierto</dt>
                          <dd>
                            Ninguna sincronización completa ha recorrido esas fechas desde que se registra la
                            cobertura. Las ejecuciones anteriores a ese registro no cuentan, aunque el catálogo ya
                            tenga juegos de esas fechas.
                          </dd>
                        </div>
                        <div>
                          <dt>Frescura</dt>
                          <dd>Antigüedad del escaneo completo más antiguo. Es una lectura de esta vista, no una caducidad.</dd>
                        </div>
                      </dl>
                      <CoverageExplorer year={year} month={month} now={now} />
                    </section>}
                    </section>
                  </>}
    </div>
  </section>;
}
