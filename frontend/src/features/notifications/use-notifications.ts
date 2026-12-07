import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";

import { SESSION_QUERY_KEY, useSession } from "../session/use-session";
import { wishlistSessionScope } from "../wishlist/wishlist-api";
import {
  listNotifications, markReleaseNotificationRead, NOTIFICATIONS_KEY, NotificationRequestError,
  type ReleaseNotification,
} from "./notifications-api";

export function useNotifications() {
  const session = useSession({ refetchOnMount: false });
  const csrfToken = session.data?.authenticated && !session.isError ? session.data.csrfToken : null;
  const scope = wishlistSessionScope(session.data);
  const query = useQuery({
    queryKey: [...NOTIFICATIONS_KEY, scope],
    queryFn: ({ signal }) => listNotifications(signal),
    enabled: csrfToken !== null,
    staleTime: 30_000,
    retry: false,
  });
  return {
    scope,
    csrfToken,
    items: csrfToken === null || query.isError ? [] : query.data ?? [],
    pending: query.isPending,
    failed: query.isError,
    retry: () => { void query.refetch(); },
  };
}

export function useMarkNotificationRead(scope: number | undefined, csrfToken: string) {
  const client = useQueryClient();
  const queryKey = [...NOTIFICATIONS_KEY, scope];
  return useMutation({
    mutationFn: (item: ReleaseNotification) => markReleaseNotificationRead(item, csrfToken),
    onSuccess: async (_, item) => {
      await client.cancelQueries({ queryKey, exact: true });
      client.setQueryData<ReleaseNotification[]>(queryKey, current => current?.filter(
        notice => notice.gameId !== item.gameId || notice.releaseDay > item.releaseDay,
      ));
      await client.invalidateQueries({ queryKey, exact: true });
    },
    onError: error => {
      if (error instanceof NotificationRequestError && (error.status === 401 || error.status === 403)) {
        void client.invalidateQueries({ queryKey: SESSION_QUERY_KEY });
      }
    },
  });
}
