import { useId } from "react";

/** The Game Awards' winged emblem in one ink; decorative, the words beside it name the award. */
export function AwardEmblem() {
  return (
    <svg aria-hidden="true" className="goty-emblem" focusable="false" viewBox="0 0 250 232">
      <path d="M0 0 190 182 187 206 22 48Z" />
      <path d="M250 0 243 29 140 130 140 105Z" />
      <path d="M28 82 174 232 138 232 40 131Z" />
      <path d="M225 80 218 110 178 154 164 140Z" />
      <path d="M88 158 106 170 70 206 59 190Z" />
      <path d="M112 192 130 210 110 232 78 232Z" />
    </svg>
  );
}

/** One side's leaves, from the crown to the ribbon: where each grows and where its tip points. */
const LEAVES = [
  [71, 40, -62],
  [40, 82, -112],
  [48, 96, -58],
  [28, 122, -132],
  [55, 138, -66],
  [38, 160, -146],
  [78, 176, -76],
  [62, 198, -158],
  [112, 208, -92],
  [102, 224, -164],
  [168, 238, -158],
  [156, 242, 176],
] as const;

const LEAF = "M0 0C10 -15 32 -15 48 0C32 11 10 10 0 0Z";

function LaurelSide() {
  return LEAVES.map(([x, y, turn]) => (
    <path d={LEAF} key={`${x}-${y}`} transform={`translate(${x} ${y}) rotate(${turn})`} />
  ));
}

/** The winner's laurel and cup, the one place the product draws a prize; decorative. */
export function WinnerLaurel() {
  const id = useId();
  return (
    <svg aria-hidden="true" className="goty-laurel" fill={`url(#${id})`} focusable="false" viewBox="0 0 365 252">
      <defs>
        <linearGradient gradientUnits="userSpaceOnUse" id={id} x1="0" x2="0" y1="0" y2="252">
          <stop className="goty-gold-light" offset="0" />
          <stop className="goty-gold" offset="0.45" />
          <stop className="goty-gold-deep" offset="1" />
        </linearGradient>
      </defs>
      <LaurelSide />
      <g transform="translate(365 0) scale(-1 1)"><LaurelSide /></g>
      <path d="M126 38H239V54H271C271 88 253 112 224 116C216 128 206 136 195 141V172H214V184H224V195H141V184H151V172H170V141C159 136 149 128 141 116C112 112 94 88 94 54H126ZM126 68H108C110 84 118 95 131 100C128 90 126 80 126 68ZM239 68C239 80 237 90 234 100C247 95 255 84 257 68Z" fillRule="evenodd" />
    </svg>
  );
}
