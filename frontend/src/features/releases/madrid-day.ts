import { useSyncExternalStore } from "react";

import { msUntilNextMadridDay } from "./period-timeline";

const madridDate = new Intl.DateTimeFormat("en", {
  year: "numeric", month: "2-digit", day: "2-digit", timeZone: "Europe/Madrid",
});

/** Cache by Madrid day so a previously visited selection cannot carry over into a new day. */
export function madridDay() {
  const parts = Object.fromEntries(madridDate.formatToParts(new Date()).map(({ type, value }) => [type, value]));
  return `${parts.year}-${parts.month}-${parts.day}`;
}

function subscribe(onChange: () => void) {
  let timer: ReturnType<typeof setTimeout>;
  const refresh = () => {
    clearTimeout(timer);
    timer = setTimeout(refresh, msUntilNextMadridDay(new Date()) + 500);
    onChange();
  };
  timer = setTimeout(refresh, msUntilNextMadridDay(new Date()) + 500);
  document.addEventListener("visibilitychange", refresh);
  return () => {
    clearTimeout(timer);
    document.removeEventListener("visibilitychange", refresh);
  };
}

export function useMadridDay() {
  return useSyncExternalStore(subscribe, madridDay);
}
