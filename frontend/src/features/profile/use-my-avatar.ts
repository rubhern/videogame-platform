import { useQuery } from "@tanstack/react-query";

import { getMyPublicProfileSettings, PROFILE_SETTINGS_KEY } from "./public-profile-api";

/**
 * The signed-in player's own avatar, shared or not, for surfaces only they see. It reads the
 * settings Mi perfil edits, so a change there shows at once; opening a menu never asks again.
 */
export function useMyAvatar() {
  return useQuery({
    queryKey: PROFILE_SETTINGS_KEY,
    queryFn: ({ signal }) => getMyPublicProfileSettings(signal),
    retry: false,
    staleTime: 5 * 60_000,
  }).data?.avatar;
}
