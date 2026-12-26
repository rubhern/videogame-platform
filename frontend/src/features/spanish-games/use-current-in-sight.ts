import { useEffect, useRef, type RefObject } from "react";

/** A row that scrolls sideways on phones keeps its current link in sight when `current` changes. */
export function useCurrentInSight<Element extends HTMLElement>(current: string): RefObject<Element | null> {
  const row = useRef<Element>(null);
  useEffect(() => {
    const element = row.current;
    const link = element?.querySelector<HTMLElement>("[aria-current]");
    if (!element || !link) return;
    const offset = link.getBoundingClientRect().left - element.getBoundingClientRect().left;
    element.scrollLeft += offset - (element.clientWidth - link.offsetWidth) / 2;
  }, [current]);
  return row;
}
