import { queryOptions } from "@tanstack/react-query";

import type { components } from "../../shared/api/generated/schema";
import { productApiClient, type ProductApiClient } from "../../shared/api/product-api-client";

type Problem = components["schemas"]["Problem"];

/** Every cached edition; rating commands and the operator's loads invalidate them all. */
export const GAME_OF_THE_YEAR_KEY = ["game-of-the-year"] as const;

export class GameOfTheYearApiError extends Error {
  readonly code: Problem["code"] | "GAME_OF_THE_YEAR_REQUEST_FAILED";
  readonly correlationId: string | null;

  constructor(code: Problem["code"] | "GAME_OF_THE_YEAR_REQUEST_FAILED", correlationId: string | null) {
    super("The Game of the Year request failed.");
    this.name = "GameOfTheYearApiError";
    this.code = code;
    this.correlationId = correlationId;
  }
}

/** One edition, the newest when no year is named, with the years a visitor may choose. */
export async function getGameOfTheYear(
  year: number | undefined,
  signal?: AbortSignal,
  client: ProductApiClient = productApiClient,
) {
  const { data, error, response } = await client
    .GET("/game-of-the-year", {
      params: { query: year === undefined ? {} : { year } },
      signal: signal ?? null,
    })
    .catch(() => {
      // Network and response-decoding failures have no usable HTTP Problem.
      throw new GameOfTheYearApiError("GAME_OF_THE_YEAR_REQUEST_FAILED", null);
    });
  if (data !== undefined) return data;
  throw new GameOfTheYearApiError(
    error?.code ?? "GAME_OF_THE_YEAR_REQUEST_FAILED",
    error?.correlationId ?? response.headers.get("X-Correlation-ID"),
  );
}

export type GameOfTheYearResponse = Awaited<ReturnType<typeof getGameOfTheYear>>;

export function gameOfTheYearQueryOptions(year: number | undefined) {
  return queryOptions<GameOfTheYearResponse, GameOfTheYearApiError>({
    queryKey: [...GAME_OF_THE_YEAR_KEY, year ?? "latest"],
    queryFn: ({ signal }) => getGameOfTheYear(year, signal),
    staleTime: 60_000,
  });
}
