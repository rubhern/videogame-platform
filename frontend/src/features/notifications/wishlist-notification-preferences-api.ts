import type { components } from "../../shared/api/generated/schema";
import { productApiClient } from "../../shared/api/product-api-client";

export const NOTIFICATION_PREFERENCES_KEY = ["me", "notification-preferences"] as const;
type Preferences = components["schemas"]["WishlistNotificationPreferences"];
type PreferenceChange = components["schemas"]["WishlistNotificationPreferenceChange"];
const NOTICE_VERSION: PreferenceChange["noticeVersion"] = "wishlist-launch-email-v1";

export async function readNotificationPreferences(signal: AbortSignal): Promise<Preferences> {
  const { data } = await productApiClient.GET("/me/notifications/preferences", { cache: "no-store", signal });
  if (data === undefined) throw new Error("Wishlist notification preferences could not be read");
  return data;
}

export async function saveNotificationPreferences(emailEnabled: boolean, csrfToken: string): Promise<Preferences> {
  const { data } = await productApiClient.PUT("/me/notifications/preferences", {
    cache: "no-store",
    params: { header: { "X-CSRF-Token": csrfToken } },
    body: { emailEnabled, noticeVersion: NOTICE_VERSION },
  });
  if (data === undefined) throw new Error("Wishlist notification preferences could not be saved");
  return data;
}

export async function unsubscribeWishlistEmail(token: string): Promise<void> {
  const { response } = await productApiClient.POST("/notifications/wishlist-email/unsubscribe", {
    cache: "no-store",
    credentials: "omit",
    params: { query: { token } },
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: { "List-Unsubscribe": "One-Click" },
    bodySerializer: body => new URLSearchParams(body),
  });
  if (response.status !== 204) throw new Error("Wishlist email withdrawal could not be confirmed");
}
