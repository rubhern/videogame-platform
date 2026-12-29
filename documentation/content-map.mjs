import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
const root = new URL('../',import.meta.url);
// Curated reader journeys. Source paths remain repository paths, never editable copies.
export const groups = [
  ['Start here', [
    ['README.md', 'Project overview'], ['docs/README.md', 'Documentation map'],
    ['docs/development/local-setup.md', 'Local setup'],
    ['backend/README.md', 'Backend quick start'], ['frontend/README.md', 'Frontend quick start'],
    ['documentation/README.md', 'Using this portal'],
  ]],
  ['Product & direction', [
    ['docs/product/product-brief.md', 'Product brief & future direction'],
    ['docs/product/mvp-story-map.md', 'Accepted MVP story map'],
    ['docs/product/assumptions-and-decisions.md', 'Assumptions & decisions'],
    ['docs/product/glossary.md', 'Glossary'],
    ['docs/marketing/README.md', 'Growth & promotion · proposed'],
    ['docs/marketing/roadmap.md', 'Growth & promotion roadmap · proposed'],
    ['docs/marketing/utm-convention.md', 'UTM convention for shared links'],
    ['docs/marketing/brand-voice.md', 'Brand voice and editorial guide'],
    ['docs/marketing/departments.md', 'Growth departments'],
    ['docs/marketing/growth-system.md', 'Agent-run growth system'],
    ['docs/marketing/daily-digest.md', 'Daily growth digest setup'],
    ['tools/visibility-report/README.md', 'Weekly visibility report collector'],
    ['tools/growth-loop/README.md', 'Growth log tool'],
    ['tools/seo-audit/README.md', 'Monthly SEO audit collector'],
  ]],
  ['Architecture & contracts', [
    ['docs/architecture/mvp-solution-architecture.md', 'Solution architecture'],
    ['docs/architecture/diagrams/README.md', 'Visual architecture'],
    ['docs/architecture/domain/mvp-domain-model.md', 'Domain model'],
    ['docs/architecture/application/mvp-use-cases.md', 'Application use cases'],
    ['docs/architecture/api/api-conventions.md', 'API conventions'],
    ['docs/development/openapi.md', 'OpenAPI workflow & contract'],
    ['backend/postman/README.md', 'API requests & Postman'],
    ['backend/postman/igdb-exploration.md', 'IGDB integration exploration'],
    ['docs/architecture/technology/mvp-technology-baseline.md', 'Technology baseline'],
  ]],
  ['Decisions', [
    ['docs/decisions/README.md', 'Decision register'],
    ['docs/decisions/0061-measure-monthly-return.md', 'Monthly return · accepted'],
    ['docs/decisions/0060-colour-the-calendar-by-its-most-anticipated-game.md', 'Calendar colours by expectation · accepted'],
    ['docs/decisions/0059-count-first-verified-signups.md', 'First verified sign-ups · accepted'],
    ['docs/decisions/0058-measure-first-week-activation.md', 'First-week rating activation · accepted'],
    ['docs/decisions/0057-rank-every-general-view-by-one-stored-editorial-order.md', 'One editorial order for interest · accepted'],
    ['docs/decisions/0056-store-release-attention-on-one-catalogue-wide-scale.md', 'Stored catalogue interest · accepted'],
    ['docs/decisions/0055-classify-spanish-developed-games-from-studio-countries-and-editorial-evidence.md', 'Spanish-developed games · proposed'],
    ['docs/decisions/0054-publish-social-posts-through-buffer-free.md', 'Social publishing through Buffer · accepted'],
    ['docs/decisions/0053-publish-revocable-player-profiles-by-alias.md', 'Opt-in public profiles · accepted'],
    ['docs/decisions/0052-roll-back-compatible-production-releases-by-owner-triggered-reverse-handover.md', 'Production release rollback · accepted'],
    ['docs/decisions/0051-keep-one-exclusive-personal-state-per-library-entry.md', 'Personal game states · accepted'],
    ['docs/decisions/0050-store-private-game-wishes-in-the-catalogue.md', 'Private game wishlist · accepted'],
    ['docs/decisions/0049-insert-link-preview-metadata-into-the-served-entry-point.md', 'Link-preview metadata · accepted'],
    ['docs/decisions/0048-project-presented-releases-for-platform-catalogue.md', 'Platform catalogue projection · accepted'],
    ['docs/decisions/0046-keep-sampled-production-traces-in-tempo.md', 'Sampled production traces · accepted'],
    ['docs/decisions/0047-run-self-service-account-deletion-on-the-production-vps.md', 'Self-service deletion on the VPS · accepted'],
    ['docs/decisions/0045-offer-google-and-microsoft-sign-in-through-keycloak-brokering.md', 'Google and Microsoft sign-in · accepted'],
    ['docs/decisions/0044-run-the-unverified-account-cleanup-unattended-on-the-production-vps.md', 'Unattended unverified-account cleanup · accepted'],
    ['docs/decisions/0043-reduce-planned-downtime-with-online-captures-and-an-application-handover.md', 'Planned-downtime reduction · accepted'],
    ['docs/decisions/0042-manage-approved-product-settings-in-postgresql.md', 'Product settings · accepted'],
    ['docs/decisions/0041-rank-release-attention-by-igdb-signals-and-an-editorial-list.md', 'Release attention ranking · accepted'],
    ['docs/decisions/0040-aggregate-production-application-logs-in-loki.md', 'Production application logs · accepted'],
    ['docs/decisions/0039-let-private-dev-promotion-install-its-own-revision.md', 'Self-installing private-dev promotion · accepted'],
    ['docs/decisions/0037-align-local-and-private-dev-with-production.md', 'Local and private dev parity · accepted'],
    ['docs/decisions/0036-use-protected-actions-for-production-recovery.md', 'Protected Actions recovery · accepted'],
    ['docs/decisions/0035-separate-private-production-admin-ingress.md', 'Private production admin ingress · accepted'],
    ['docs/decisions/0033-select-lite-3-and-immutable-offhost-storage.md', 'Production host & immutable storage · accepted'],
    ['docs/decisions/0032-checkpoint-historical-synchronization-by-month.md', 'Historical month checkpoints · accepted'],
  ]],
  ['Development & quality', [
    ['docs/development/delivery-lifecycle.md', 'Delivery & validation'],
    ['docs/development/work-management.md', 'Issues & Project workflow'],
    ['docs/development/continuous-integration.md', 'Continuous integration'],
    ['docs/development/database-migrations.md', 'Database migrations'],
    ['docs/development/frontend-design.md', 'Frontend design'],
    ['frontend/public/assets/platforms/README.md', 'Platform logos · sources & permissions'],
    ['docs/development/ai-assistance.md', 'AI assistance'],
  ]],
  ['Platform & operations', [
    ['docs/architecture/deployment/mvp-platform-and-delivery.md', 'Private platform design'],
    ['deploy/private-dev/README.md', 'Private-dev operator guide'],
    ['deploy/public-production/README.md', 'Production runtime · private operations'],
    ['docs/development/grafana-guide.md', 'Grafana guide · alerts, dashboards, logs, traces'],
    ['docs/development/observability.md', 'Observability'],
    ['docs/development/operations-runbook.md', 'Operations & acceptance evidence'],
    ['docs/development/data-protection.md', 'Data protection & rights procedures'],
    ['docs/legal/public-texts-es.md', 'Spanish legal texts · owner-approved'],
  ]],
  ['Research & history', [
    ['docs/research/README.md', 'Research index & limitations'],
    ['docs/research/browser-session-lifetime.md', 'Browser session lifetime · #361'],
    ['docs/research/historical-sync-pilot.md', 'Historical sync pilot · #246'],
    ['docs/research/product-analytics.md', 'Product analytics evaluation · #330'],
    ['docs/research/search-engine-discoverability.md', 'Search-engine discoverability · #537'],
    ['docs/research/spanish-games-coverage.md', 'Spanish-developed games · #614'],
    ['docs/research/social-publishing-routes.md', 'Social publishing routes · #692'],
    ['docs/research/public-production-candidate-acceptance.md', 'Production candidate acceptance · #275'],
    ['docs/research/public-production-release-acceptance.md', 'Production release acceptance · #276'],
    ['docs/research/public-production-backup-storage.md', 'Off-host backup storage · #276'],
    ['docs/research/reviews/keycloak-account-journey-review-2026-11-12.md', 'Post-launch Keycloak account journeys · #472'],
    ['docs/research/reviews/user-facing-copy-audit-2026-10-19.md', 'User-facing copy audit · #286'],
    ['tools/igdb-poc/README.md', 'IGDB proof of concept'],
  ]],
];
export function routeFor(source) {
  if (source === 'README.md') return '/overview/';
  return '/' + source.replace(/\/README\.md$/, '').replace(/\.md$/, '').toLowerCase() + '/';
}
export const labels = new Map(groups.flatMap(([, entries]) => entries));
export function groupFor(source) {
  return groups.find(([, entries]) => entries.some(([path]) => path === source))?.[0]
    ?? (source.startsWith('docs/decisions/') ? 'Decisions' : 'Research & history');
}
export function sidebar(sources) {
  return [ { label: 'Knowledge base', link: '/' }, ...groups.map(([label, entries]) => ({
    label, collapsed: !['Start here', 'Architecture & contracts'].includes(label),
    items: [...entries.map(([path, title]) => ({label: title, link: routeFor(path)})),
      ...sources.filter(source => !labels.has(source) && groupFor(source) === label)
        .map(source => ({label: readFileSync(fileURLToPath(new URL(source,root)),'utf8').match(/^# (.+)$/m)?.[1] || source, link: routeFor(source)}))],
  })) ];
}
