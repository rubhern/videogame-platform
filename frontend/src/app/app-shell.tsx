import { useEffect, useRef } from "react";
import { NavLink, Outlet, useLocation, useNavigation } from "react-router-dom";

import { NotificationArrival, NotificationBell } from "../features/notifications/release-notifications";
import { useNotifications } from "../features/notifications/use-notifications";
import { CalendarIcon } from "../features/releases/featured-icons";
import { FEATURED_PATH } from "../features/releases/featured-search";
import { CALENDAR_PATH } from "../features/releases/release-calendar-search";
import { AnalyticsBoundary } from "../features/analytics/analytics-boundary";
import { BrandLogo, BrandMark } from "../shared/brand/brand-logo";
import { useMediaQuery } from "../shared/browser/use-media-query";
import { AccountControl, AccountSheet } from "./account-control";
import { CatalogueSearch } from "./catalogue-search";
import { NavigationMenu } from "./navigation-menu";
import { NavigationLoading } from "./navigation-loading";
import { SiteFooter } from "./site-footer";

export function AppShell() {
  const mainContentRef = useRef<HTMLElement>(null);
  const location = useLocation();
  const navigation = useNavigation();
  const inbox = useNotifications();
  const bellRef = useRef<HTMLButtonElement>(null);
  const pageIdentity = location.pathname;
  const arrivalNotice = pageIdentity === "/" ? inbox.items[0] : undefined;
  const previousPage = useRef(pageIdentity);
  // Phones move navigation and search to the bottom bar.
  const compactHeader = useMediaQuery("(max-width: 719px)");

  useEffect(() => {
    if (previousPage.current === pageIdentity) {
      return;
    }

    previousPage.current = pageIdentity;
    mainContentRef.current?.focus({ preventScroll: true });
  }, [pageIdentity]);

  const search = <CatalogueSearch mobile={compactHeader} key={`${location.pathname}?${location.search}`} />;
  return (
    <div className="app-frame">
      {/* Light unsharp mask, applied only to the large game-detail cover. The provider CDN
          has no cover size big enough for that frame, so the artwork is always upscaled
          there; this restores edge definition without touching the source. The kernel sums
          to 1, so brightness is preserved. */}
      <svg aria-hidden="true" className="filter-defs" focusable="false">
        <filter id="cover-unsharp" x="0" y="0" width="100%" height="100%">
          <feConvolveMatrix
            order="3"
            preserveAlpha="true"
            kernelMatrix="0 -0.22 0 -0.22 1.88 -0.22 0 -0.22 0"
          />
        </filter>
      </svg>
      <a className="skip-link button button-primary" href="#main-content">
        Saltar al contenido
      </a>
      <AnalyticsBoundary />
      <header className="site-header">
        <div className="header-layout page-container">
          <NavLink end className="brand" to="/" aria-label="Gameómetro · Inicio">
            <BrandMark className="brand-mark" />
            <BrandLogo className="brand-logo" />
          </NavLink>

          {!compactHeader && <NavigationMenu />}

          <div className={compactHeader ? "mobile-nav" : "desktop-search"}
            role={compactHeader ? "group" : undefined} aria-label={compactHeader ? "Accesos rápidos" : undefined}>
            {compactHeader && <NavLink end to="/">
              <svg aria-hidden="true" viewBox="0 0 24 24"><path d="M3 10 12 3l9 7v11h-6v-7H9v7H3Z" /></svg>
              Inicio
            </NavLink>}
            {compactHeader && <NavLink to={CALENDAR_PATH}><CalendarIcon />Calendario</NavLink>}
            {search}
            {compactHeader && <NavLink end to={FEATURED_PATH}>
              <svg aria-hidden="true" viewBox="0 0 24 24">
                <path d="m12 2 3.1 6.4 7 1-5.1 5 1.2 7-6.2-3.3-6.2 3.3 1.2-7-5.1-5 7-1Z" />
              </svg>
              Destacados
            </NavLink>}
            {compactHeader && <NavigationMenu above />}
          </div>

          <div className="header-account-actions">
            <NotificationBell key={inbox.scope} inbox={inbox} bellRef={bellRef} />
            {compactHeader ? <AccountSheet /> : <AccountControl />}
          </div>
        </div>
      </header>

      <NavigationLoading pending={navigation.state !== "idle"} />
      <main aria-busy={navigation.state !== "idle"} id="main-content" ref={mainContentRef} tabIndex={-1}>
        {inbox.csrfToken !== null && (
          <NotificationArrival key={inbox.scope} item={arrivalNotice} bellRef={bellRef} />
        )}
        <Outlet />
      </main>

      <SiteFooter />
    </div>
  );
}
