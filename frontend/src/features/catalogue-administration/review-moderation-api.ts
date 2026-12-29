import type { components } from "../../shared/api/generated/schema";
import { productApiClient } from "../../shared/api/product-api-client";
import { ADMINISTRATION_KEY, AdministrationError, failure } from "./administration-api";

export type ModeratedReview = components["schemas"]["ModeratedReview"];
export type ModeratedReviewPage = components["schemas"]["ModeratedReviewPage"];
export type ReviewModerationView = components["schemas"]["ReviewModerationView"];
export type ReviewDecision = components["schemas"]["ReviewDecision"];
export type ReviewHeldTerms = components["schemas"]["ReviewHeldTerms"];

export const REVIEW_MODERATION_KEY = [...ADMINISTRATION_KEY, "reviews"] as const;
export const REVIEW_TERMS_KEY = [...ADMINISTRATION_KEY, "review-held-terms"] as const;

const unreachable = () => { throw new AdministrationError(null, null); };

export async function listModeratedReviews(
  view: ReviewModerationView, page: number, signal: AbortSignal,
): Promise<ModeratedReviewPage> {
  const { data, error, response } = await productApiClient.GET("/admin/catalogue/reviews", {
    params: { query: { view, page } }, cache: "no-store", signal,
  }).catch(unreachable);
  if (data !== undefined) return data;
  throw failure(response, error);
}

/** Decides on exactly the text the operator read: another version answers with a conflict. */
export async function decideReview(
  review: ModeratedReview, decision: ReviewDecision, csrfToken: string,
): Promise<ModeratedReview> {
  const { data, error, response } = await productApiClient.POST("/admin/catalogue/reviews/{reviewId}/decisions", {
    params: { path: { reviewId: review.reviewId }, header: { "X-CSRF-Token": csrfToken, "If-Match": review.entityTag } },
    body: decision, cache: "no-store",
  }).catch(unreachable);
  if (data !== undefined) return data;
  throw failure(response, error);
}

export async function getReviewHeldTerms(signal: AbortSignal): Promise<ReviewHeldTerms> {
  const { data, error, response } = await productApiClient.GET("/admin/catalogue/review-held-terms", {
    cache: "no-store", signal,
  }).catch(unreachable);
  if (data !== undefined) return data;
  throw failure(response, error);
}

export async function replaceReviewHeldTerms(body: ReviewHeldTerms, csrfToken: string): Promise<ReviewHeldTerms> {
  const { data, error, response } = await productApiClient.PUT("/admin/catalogue/review-held-terms", {
    params: { header: { "X-CSRF-Token": csrfToken } }, body, cache: "no-store",
  }).catch(unreachable);
  if (data !== undefined) return data;
  throw failure(response, error);
}
