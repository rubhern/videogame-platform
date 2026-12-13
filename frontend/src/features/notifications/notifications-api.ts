import type { components } from "../../shared/api/generated/schema";
import { productApiClient } from "../../shared/api/product-api-client";
import { toCover, type ReleaseCover } from "../releases/releases-view-model";

export const NOTIFICATIONS_KEY = ["me", "notifications"] as const;
export type ReleaseNotification = Omit<components["schemas"]["WishlistReleaseNotification"], "cover"> & {
  cover: ReleaseCover;
};

export class NotificationRequestError extends Error {
  constructor(readonly status: number) {
    super("The notifications request failed.");
  }
}

export async function listNotifications(signal: AbortSignal): Promise<ReleaseNotification[]> {
  const { data, response } = await productApiClient.GET("/me/notifications", { cache: "no-store", signal });
  if (!response.ok || data === undefined) throw new NotificationRequestError(response.status);
  return data.items.map(item => ({ ...item, cover: toCover(item.cover) }));
}

export async function markReleaseNotificationRead(
  item: ReleaseNotification, csrfToken: string,
): Promise<void> {
  const { response } = await productApiClient.PUT("/me/notifications/releases/{gameId}/{releaseDay}/read", {
    cache: "no-store",
    params: {
      path: { gameId: item.gameId, releaseDay: item.releaseDay },
      header: { "X-CSRF-Token": csrfToken },
    },
  });
  if (!response.ok) throw new NotificationRequestError(response.status);
}
