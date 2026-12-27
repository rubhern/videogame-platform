/**
 * The campaign of a visit that arrived through a link Gameómetro shared itself (#650, ADR-0038
 * campaign amendment). Only the closed vocabulary of the
 * [UTM convention](../../../../docs/marketing/utm-convention.md) leaves the browser: an unknown
 * source or medium drops the whole campaign, an unknown campaign drops only that value, and
 * every other query parameter is never read.
 */
const SOURCES = new Set(["instagram", "x", "tiktok", "youtube"]);
const MEDIUMS = new Set(["social"]);
const CAMPAIGNS = new Set(["bio", "weekly-carousel", "monthly-carousel", "video", "radar"]);

/** The query string GA4 attributes the visit by, or an empty string for any other visit. */
export function campaignQuery(search: string): string {
  const params = new URLSearchParams(search);
  const source = params.get("utm_source");
  const medium = params.get("utm_medium");
  if (source === null || medium === null || !SOURCES.has(source) || !MEDIUMS.has(medium)) {
    return "";
  }
  const kept = new URLSearchParams({ utm_source: source, utm_medium: medium });
  const campaign = params.get("utm_campaign");
  if (campaign !== null && CAMPAIGNS.has(campaign)) kept.set("utm_campaign", campaign);
  return `?${kept.toString()}`;
}
