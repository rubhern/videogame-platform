import type { ReactNode } from "react";
import type { PlayerAvatar as Avatar } from "./public-profile-api";

/** Paints a detail with the ground, so it reads as cut out of the motif. */
const cut = "var(--avatar-ground)";

/** Gameómetro's own set, drawn on a 64-unit square with the ink of the chosen ground. */
export const avatarMotifs: readonly { id: Avatar["motif"]; name: string; art: ReactNode }[] = [
  {
    id: "controller", name: "Mando", art: <>
      <path d="M20 20h24a13 13 0 0 1 12.6 9.8l2 9.6a7 7 0 0 1-12.2 6.1L41 40H23l-5.4 5.5a7 7 0 0 1-12.2-6.1l2-9.6A13 13 0 0 1 20 20Z" />
      <path fill={cut} d="M18.4 24.5h3.6v3.4h3.4v3.6H22v3.4h-3.6v-3.4H15v-3.6h3.4z" />
      <circle fill={cut} cx="41" cy="32" r="2.5" />
      <circle fill={cut} cx="46.5" cy="27" r="2.5" />
    </>,
  },
  {
    id: "dpad", name: "Cruceta", art: <>
      <path d="M26 11h12a2 2 0 0 1 2 2v11h11a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H40v11a2 2 0 0 1-2 2H26a2 2 0 0 1-2-2V40H13a2 2 0 0 1-2-2V26a2 2 0 0 1 2-2h11V13a2 2 0 0 1 2-2Z" />
      <circle fill={cut} cx="32" cy="32" r="4.4" />
      <path fill={cut} d="m32 14.5 3.6 5h-7.2zM32 49.5l3.6-5h-7.2zM14.5 32l5-3.6v7.2zM49.5 32l-5-3.6v7.2z" />
    </>,
  },
  {
    id: "joystick", name: "Palanca", art: <>
      <circle cx="32" cy="18" r="9" />
      <path d="M29.3 26h5.4v14h-5.4z" />
      <path d="M16 39h32a4 4 0 0 1 4 4v8a2 2 0 0 1-2 2H14a2 2 0 0 1-2-2v-8a4 4 0 0 1 4-4Z" />
      <circle fill={cut} cx="44" cy="46" r="3" />
      <path fill={cut} d="M17 44.5h14v3H17z" />
    </>,
  },
  {
    id: "cartridge", name: "Cartucho", art: <>
      <path d="M16 10h32a3 3 0 0 1 3 3v36a3 3 0 0 1-3 3h-3v3H19v-3h-3a3 3 0 0 1-3-3V13a3 3 0 0 1 3-3Z" />
      <rect fill={cut} x="19.5" y="17" width="25" height="18" rx="1.5" />
      <path fill={cut} d="M22 41h2.6v8H22zM28 41h2.6v8H28zM34 41h2.6v8H34zM40 41h2.6v8H40z" />
      <path d="m27 30 5-8 5 8z" />
    </>,
  },
  {
    id: "sword", name: "Espada", art: <g transform="rotate(45 32 32)">
      <path d="m32 2 5 7v30H27V9Z" />
      <path fill={cut} d="M31.2 10h1.6v27h-1.6z" />
      <rect x="19" y="40" width="26" height="5.5" rx="2.5" />
      <path d="M29.5 45h5v11h-5z" />
      <circle cx="32" cy="58" r="3.8" />
    </g>,
  },
  {
    id: "shield", name: "Escudo", art: <>
      <path d="M32 8c6 4 13 5.5 20 5.5V31c0 13-9 20.5-20 25C21 51.5 12 44 12 31V13.5C19 13.5 26 12 32 8Z" />
      <path fill={cut} d="M32 14.5c-4.5 2.6-9.5 3.8-15 4.2V31c0 9.7 6.3 15.5 15 19.5Z" />
    </>,
  },
  {
    id: "potion", name: "Poción", art: <>
      <rect x="24" y="8" width="16" height="5.5" rx="2" />
      <path d="M26.5 13h11v11l12.3 20.5A7 7 0 0 1 43.8 55H20.2a7 7 0 0 1-6-10.5L26.5 24Z" />
      <path fill={cut} d="M30.3 17h3.4v8l4.8 8H25.5l4.8-8Z" />
      <circle fill={cut} cx="27" cy="46" r="2.6" />
      <circle fill={cut} cx="36" cy="42" r="2" />
      <circle fill={cut} cx="38" cy="49" r="1.6" />
    </>,
  },
  {
    id: "die", name: "Dado", art: <>
      <path d="M32 7 53.5 19.5v25L32 57 10.5 44.5v-25Z" />
      <path fill="none" stroke={cut} strokeWidth="2" strokeLinejoin="round" d="m32 20 13 21H19ZM32 7v13M10.5 19.5 32 20l21.5-.5M10.5 44.5 19 41l13 16 13-16 8.5 3.5M10.5 19.5 19 41M53.5 19.5 45 41" />
    </>,
  },
  {
    id: "spaceship", name: "Nave", art: <>
      <path d="M32 5c7.5 7.5 10.5 16 10.5 25.5v3L53 43v9l-13-4.5H24L11 52v-9l10.5-9.5v-3C21.5 21 24.5 12.5 32 5Z" />
      <circle fill={cut} cx="32" cy="24" r="4.8" />
      <path d="M27 51h10l-5 9z" />
    </>,
  },
  {
    id: "robot", name: "Robot", art: <>
      <circle cx="32" cy="9.5" r="4" />
      <path d="M30.4 12h3.2v8h-3.2zM7 30h4.5v12H7zM52.5 30H57v12h-4.5z" />
      <rect x="13.5" y="19" width="37" height="33" rx="7" />
      <circle fill={cut} cx="24" cy="32" r="4.2" />
      <circle fill={cut} cx="40" cy="32" r="4.2" />
      <path fill={cut} d="M22 42.5h20v3.5H22z" />
    </>,
  },
  {
    id: "gem", name: "Gema", art: <>
      <path d="M19 12h26l11 14-24 29L8 26Z" />
      <path fill="none" stroke={cut} strokeWidth="2" strokeLinejoin="round" d="M8 26h48M23.5 26 32 55l8.5-29L32 12ZM19 12l4.5 14M45 12l-4.5 14" />
    </>,
  },
  {
    id: "key", name: "Llave", art: <g transform="rotate(-45 32 32)">
      <circle cx="32" cy="15" r="12" />
      <circle fill={cut} cx="32" cy="14" r="5" />
      <path d="M29.2 25h5.6v34h-5.6z" />
      <path d="M34 45h8v5h-8zM34 53h11v5H34z" />
    </g>,
  },
];

/** The colours of each ground live in `avatar.css`. */
export const avatarGrounds: readonly { id: Avatar["ground"]; name: string }[] = [
  { id: "night", name: "Noche" },
  { id: "ice", name: "Hielo" },
  { id: "mint", name: "Menta" },
  { id: "sand", name: "Arena" },
  { id: "coral", name: "Coral" },
  { id: "mist", name: "Niebla" },
];
