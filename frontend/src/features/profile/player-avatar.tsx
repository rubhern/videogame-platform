import { avatarMotifs } from "./avatar-catalogue";
import type { PlayerAvatar as Avatar } from "./public-profile-api";

/** The chosen illustration, or the empty place it would take. `named` when nothing beside it says what it is. */
export function PlayerAvatar({ avatar, named = false }: { avatar?: Avatar | undefined; named?: boolean }) {
  const motif = avatarMotifs.find(({ id }) => id === avatar?.motif);
  if (!motif) {
    return (
      <span aria-hidden="true" className="player-avatar player-avatar-empty">
        <svg fill="none" stroke="currentColor" strokeLinejoin="round" strokeWidth="1.2" viewBox="0 0 20 20">
          <circle cx="10" cy="6" r="3" />
          <path d="M4 17v-2a6 6 0 0 1 12 0v2H4Z" />
        </svg>
      </span>
    );
  }
  return (
    <span className="player-avatar" data-ground={avatar?.ground}
      {...(named ? { role: "img", "aria-label": `Avatar: ${motif.name.toLowerCase()}` } : { "aria-hidden": true })}>
      <svg aria-hidden="true" fill="currentColor" viewBox="0 0 64 64">{motif.art}</svg>
    </span>
  );
}
