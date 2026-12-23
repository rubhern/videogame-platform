/** Paired strokes keep the silhouettes distinct even in a monochrome theme. */
const glyphs = {
  genre: ["m12 2 10 5-10 5L2 7zM2 12l10 5 10-5M2 17l10 5 10-5", "m12 12 7-3.5"],
  history: ["M3 11a9 9 0 1 1 2 7M3 5v6h6M12 7v5", "m12 12 4 2"],
  year: ["M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2ZM7 3v4m10-4v4M3 10h18", "m9 16 2 2 4-5"],
  filters: ["M3 6h5m4 0h9M3 12h11m4 0h3M3 18h3m4 0h11M8 4h4v4H8zM6 16h4v4H6z", "M14 10h4v4h-4z"],
  arcade: ["M3 15h18v6H3zM9 15V9M6 15l-1-3h8l-1 3M16 12h2", "M12 6a3 3 0 1 1-6 0 3 3 0 1 1 6 0Z"],
  adventure: ["M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM3 12h2m14 0h2M12 3v2m0 14v2M10 10l-3 7 7-3", "m10 10 7-3-3 7Z"],
  "point-and-click": ["m5 4 14 9-6 1 3 6-3 1-3-6-4 4z", "m13 5 2-3m2 6 4-1M2 10l-1 2"],
  racing: ["M4 21V4m1 1c6-5 9 4 16 0v10c-7 4-10-5-16 0M5 10c6-5 9 4 16 0", "M10 4v5m6 2v5"],
  "card-and-board-game": ["M7 18H3V3h11v3M10 7h11v14H10z", "m15.5 11 2.5 3-2.5 3-2.5-3z"],
  sport: ["M21.5 12a9.5 9.5 0 1 1-19 0 9.5 9.5 0 1 1 19 0ZM12 3v5m4 3 5-2m-6 6 3 4m-9-4-3 4m2-8L3 9", "m12 8 4 3-1.5 4.5h-5L8 11z"],
  shooter: ["M20 12a8 8 0 1 1-16 0 8 8 0 1 1 16 0ZM12 1v6m0 10v6M1 12h6m10 0h6", "M11 12h2m-1-1v2"],
  strategy: ["M4 3v6l3 3-1 6-2 3h16l-2-3-1-6 3-3V3h-4v3h-2V3h-4v3H8V3zM7 12h10M6 18h12", "M12 12v3"],
  "real-time-strategy-rts": ["M19 11a8 8 0 1 1-8-8M11 8v4l-3 2M4 5l-2 2", "m18 2-4 6h4l-1 5 5-7h-4z"],
  "turn-based-strategy-tbs": ["M3 8a9 9 0 0 1 16-2l2 3m0-6v6h-6M21 16a9 9 0 0 1-16 2l-2-3m0 6v-6h6", "m10 9 5 3-5 3z"],
  "hack-and-slash-beat-em-up": ["m4 20 4-4M5 13l6 6M7 15 18 4l3-1-1 4L9 17M3 3l4 1 3 3-3 3-3-3z", "m14 14 6 6m-7-1 6-6"],
  indie: ["M12 21V11C5 11 3 8 3 4c6 0 9 3 9 7M7 21h10", "M12 14c0-6 4-9 10-9 0 6-4 9-10 9Z"],
  fighting: ["M6 14 3 11V7a2 2 0 0 1 4 0V5a2 2 0 0 1 4 0v1a2 2 0 0 1 4 0v1a2 2 0 0 1 4 0v6l-3 4v4H7v-4l-1-3ZM7 7v3m4-4v4m4-3v3", "M7 17h9m-6-4h5"],
  moba: ["M3 3h18v18H3zM3 9h6V3m6 18v-6h6M3 16 10 9m4 6 7-7", "M6 18 18 6m-4 0h4v4"],
  music: ["M9 17V6l12-3v12M9 10l12-3", "M9 17a3.5 3 0 1 1-7 0 3.5 3 0 1 1 7 0Zm12-2a3.5 3 0 1 1-7 0 3.5 3 0 1 1 7 0Z"],
  "visual-novel": ["M12 7C9 4 6 4 2 5v14c4-1 7-1 10 2 3-3 6-3 10-2V5c-4-1-7-1-10 2v14M5 9l4 1m-4 3 4 1", "M15 5v8l2-2 2 2V5"],
  pinball: ["M5 21V6l3-3h8l3 3v15M5 15l5 4m9-4-5 4M8 12l3-3", "M16 8a2 2 0 1 1-4 0 2 2 0 1 1 4 0Z"],
  platform: ["M2 19h8v3H2zM14 14h8v3h-8zM5 14V9l3-3 4 1", "M14 3h5v5h-5z"],
  "quiz-trivia": ["M6 18H3V4h18v14h-9l-5 4v-4", "M9 9a3 3 0 1 1 5 2l-2 1m0 3v.1"],
  puzzle: ["M4 4h5a3 3 0 1 0 6 0h5v6a3 3 0 1 0 0 6v4h-5a3 3 0 1 0-6 0H4v-5", "M4 15a3 3 0 1 1 0-6V4"],
  "role-playing-rpg": ["m12 2 8 3v6c0 5-4 9-8 11-4-2-8-6-8-11V5zM9 14h6m-3 0v3", "M12 6v8m-2-5 2-3 2 3"],
  simulator: ["M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM3 10l7 2 2 9 2-9 7-2", "M8 7h8"],
  tactical: ["M3 4h5v5H3zM16 15h5v5h-5zM5 13v5h7M12 6h7v5", "m9 15 3 3-3 3"],
} as const;

export function RankingIcon({ kind }: { kind: string }) {
  const [outline, accent] = Object.hasOwn(glyphs, kind) ? glyphs[kind as keyof typeof glyphs] : glyphs.genre;
  return <svg className="ranking-icon" aria-hidden="true" width="22" height="22" viewBox="0 0 24 24"
    fill="none" stroke="var(--color-ice)" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round">
    <path d={outline} />
    <path stroke="var(--color-fire)" strokeWidth="2" d={accent} />
  </svg>;
}
