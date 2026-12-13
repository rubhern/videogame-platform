import { useSyncExternalStore } from "react";

import { msUntilNextMadridDay } from "../releases/period-timeline";

const madridDate = new Intl.DateTimeFormat("en-CA", { dateStyle: "short", timeZone: "Europe/Madrid" });

/** Cache by Madrid day so a previously visited annual list cannot carry over into a new day. */
export function annualRankingDay() {
  return madridDate.format();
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

export function useAnnualRankingDay() {
  return useSyncExternalStore(subscribe, annualRankingDay);
}
