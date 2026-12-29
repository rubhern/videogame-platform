import { keepPreviousData } from "@tanstack/react-query";

import type { components } from "../../shared/api/generated/schema";
import { productApiClient } from "../../shared/api/product-api-client";

export type GameReview = components["schemas"]["GameReview"];
export type GameReviewPage = components["schemas"]["GameReviewPage"];
export type PersonalReview = components["schemas"]["PersonalReview"];
export type ReviewWrite = components["schemas"]["ReviewWrite"];
export type ReviewReason = components["schemas"]["ReviewReason"];
type ProblemCode = components["schemas"]["ProblemCode"];
type ProblemBody = { code?: ProblemCode; correlationId?: string };

export const REVIEW_MIN = 50;
export const REVIEW_MAX = 2000;
export const REVIEW_PAGE_SIZE = 10;

export const reviewReasons: Record<ReviewReason, string> = {
  insults: "Insultos o acoso",
  spam: "Spam o publicidad",
  spoilers: "Spoilers sin aviso",
  illegal_content: "Contenido ilegal",
  other: "Otro motivo",
};

export function gameReviewsKey(gameId: string) {
  return ["game-reviews", gameId] as const;
}

export function myReviewKey(gameId: string) {
  return ["me", "reviews", gameId] as const;
}

/** A refused or unconfirmed request; `code` is null when no answer arrived. */
export class ReviewError extends Error {
  constructor(
    readonly status: number | null,
    readonly code: ProblemCode | null,
    readonly correlationId: string | null,
  ) {
    super("The review request could not be completed.");
  }
}

function failure(response: Response, problem: ProblemBody | undefined) {
  return new ReviewError(
    response.status,
    problem?.code ?? null,
    problem?.correlationId ?? response.headers.get("X-Correlation-ID"),
  );
}

const unreachable = () => {
  throw new ReviewError(null, null, null);
};

async function listGameReviews(gameId: string, page: number, signal: AbortSignal): Promise<GameReviewPage> {
  const { data, error, response } = await productApiClient
    .GET("/games/{gameId}/reviews", {
      params: { path: { gameId }, query: { page, pageSize: REVIEW_PAGE_SIZE } },
      cache: "no-store",
      signal,
    })
    .catch(unreachable);
  if (data !== undefined) return data;
  throw failure(response, error);
}

export function gameReviewsQueryOptions(gameId: string, page: number) {
  return {
    queryKey: [...gameReviewsKey(gameId), page] as const,
    queryFn: ({ signal }: { signal: AbortSignal }) => listGameReviews(gameId, page, signal),
    placeholderData: keepPreviousData<GameReviewPage>,
    retry: false,
  };
}

/** The author's own review, or null without one. */
export async function getMyReview(gameId: string, signal?: AbortSignal): Promise<PersonalReview | null> {
  const { data, error, response } = await productApiClient
    .GET("/me/reviews/{gameId}", {
      params: { path: { gameId } },
      cache: "no-store",
      ...(signal ? { signal } : {}),
    })
    .catch(unreachable);
  if (data !== undefined) return data;
  if (response.status === 404) return null;
  throw failure(response, error);
}

/** Creates the review, or replaces exactly the version the author was editing. */
export async function putMyReview(
  gameId: string,
  write: ReviewWrite,
  base: PersonalReview | null,
  csrfToken: string,
): Promise<PersonalReview> {
  const { data, error, response } = await productApiClient
    .PUT("/me/reviews/{gameId}", {
      params: {
        path: { gameId },
        header: {
          "X-CSRF-Token": csrfToken,
          ...(base === null ? { "If-None-Match": "*" as const } : { "If-Match": base.entityTag }),
        },
      },
      body: write,
      cache: "no-store",
    })
    .catch(unreachable);
  if (data !== undefined) return data;
  throw failure(response, error);
}

export async function deleteMyReview(gameId: string, entityTag: string, csrfToken: string): Promise<void> {
  const { error, response } = await productApiClient
    .DELETE("/me/reviews/{gameId}", {
      params: { path: { gameId }, header: { "X-CSRF-Token": csrfToken, "If-Match": entityTag } },
      cache: "no-store",
    })
    .catch(unreachable);
  if (!response.ok) throw failure(response, error);
}

/** Anonymous on purpose: the session never travels with a report. */
export async function reportReview(reviewId: string, reason: ReviewReason, details: string): Promise<void> {
  const { error, response } = await productApiClient
    .POST("/reviews/{reviewId}/reports", {
      params: { path: { reviewId } },
      body: { reason, ...(details ? { details } : {}) },
      credentials: "omit",
      redirect: "error",
    })
    .catch(unreachable);
  if (!response.ok) throw failure(response, error);
}
