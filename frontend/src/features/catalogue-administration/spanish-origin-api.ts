import type { components } from "../../shared/api/generated/schema";
import { productApiClient } from "../../shared/api/product-api-client";
import { ADMINISTRATION_KEY, AdministrationError, failure } from "./administration-api";

export type SpanishOriginOverview = components["schemas"]["SpanishOriginOverview"];
export type Studio = components["schemas"]["Studio"];
export type StudioPage = components["schemas"]["StudioPage"];
export type StudioDetail = components["schemas"]["StudioDetail"];
export type StudioFilter = components["schemas"]["StudioFilter"];
export type OriginClassification = components["schemas"]["OriginClassification"];
export type GameSpanishOrigin = components["schemas"]["GameSpanishOrigin"];
export type GameDecisionKind = components["schemas"]["GameSpanishOriginDecisionKind"];
export type SpanishOriginDecisionPage = components["schemas"]["SpanishOriginDecisionPage"];
export type Evidence = { justification: string; evidenceUrl?: string };

/** Every read of the section shares this key: one correction can change many games at once. */
export const SPANISH_ORIGIN_KEY = [...ADMINISTRATION_KEY, "spanish-origin"] as const;

const unreachable = () => { throw new AdministrationError(null, null); };

export async function getSpanishOriginOverview(signal: AbortSignal): Promise<SpanishOriginOverview> {
  const { data, error, response } = await productApiClient.GET("/admin/catalogue/spanish-origin", {
    cache: "no-store", signal,
  }).catch(unreachable);
  if (data !== undefined) return data;
  throw failure(response, error);
}

export async function listStudios(
  query: { q?: string; filter: StudioFilter; page: number }, signal: AbortSignal,
): Promise<StudioPage> {
  const { data, error, response } = await productApiClient.GET("/admin/catalogue/studios", {
    params: { query }, cache: "no-store", signal,
  }).catch(unreachable);
  if (data !== undefined) return data;
  throw failure(response, error);
}

export async function getStudio(studioId: string, page: number, signal: AbortSignal): Promise<StudioDetail> {
  const { data, error, response } = await productApiClient.GET("/admin/catalogue/studios/{studioId}", {
    params: { path: { studioId }, query: { page } }, cache: "no-store", signal,
  }).catch(unreachable);
  if (data !== undefined) return data;
  throw failure(response, error);
}

export async function correctStudioCountry(
  studioId: string, country: number, evidence: Evidence, csrfToken: string,
): Promise<void> {
  const { error, response } = await productApiClient.PUT("/admin/catalogue/studios/{studioId}/country-correction", {
    params: { path: { studioId }, header: { "X-CSRF-Token": csrfToken } }, body: { country, ...evidence }, cache: "no-store",
  }).catch(unreachable);
  if (!response.ok) throw failure(response, error);
}

export async function removeStudioCorrection(studioId: string, csrfToken: string): Promise<void> {
  const { error, response } = await productApiClient.DELETE("/admin/catalogue/studios/{studioId}/country-correction", {
    params: { path: { studioId }, header: { "X-CSRF-Token": csrfToken } }, cache: "no-store",
  }).catch(unreachable);
  if (!response.ok) throw failure(response, error);
}

export async function getGameSpanishOrigin(gameId: string, signal: AbortSignal): Promise<GameSpanishOrigin> {
  const { data, error, response } = await productApiClient.GET("/admin/catalogue/games/{gameId}/spanish-origin", {
    params: { path: { gameId } }, cache: "no-store", signal,
  }).catch(unreachable);
  if (data !== undefined) return data;
  throw failure(response, error);
}

export async function decideGameSpanishOrigin(
  gameId: string, decision: GameDecisionKind, evidence: Evidence, csrfToken: string,
): Promise<void> {
  const { error, response } = await productApiClient.PUT("/admin/catalogue/games/{gameId}/spanish-origin", {
    params: { path: { gameId }, header: { "X-CSRF-Token": csrfToken } }, body: { decision, ...evidence }, cache: "no-store",
  }).catch(unreachable);
  if (!response.ok) throw failure(response, error);
}

export async function removeGameDecision(gameId: string, csrfToken: string): Promise<void> {
  const { error, response } = await productApiClient.DELETE("/admin/catalogue/games/{gameId}/spanish-origin", {
    params: { path: { gameId }, header: { "X-CSRF-Token": csrfToken } }, cache: "no-store",
  }).catch(unreachable);
  if (!response.ok) throw failure(response, error);
}

export async function listGameDecisions(page: number, signal: AbortSignal): Promise<SpanishOriginDecisionPage> {
  const { data, error, response } = await productApiClient.GET("/admin/catalogue/spanish-origin/games", {
    params: { query: { page } }, cache: "no-store", signal,
  }).catch(unreachable);
  if (data !== undefined) return data;
  throw failure(response, error);
}
