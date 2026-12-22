import AxeBuilder from "@axe-core/playwright";
import type { Page } from "@playwright/test";

/**
 * axe 4.14 enabled this rule by default. It reports existing controls whose accessible name
 * rewords or expands the visible text, such as a day button showing "vie 30" and named with its
 * full date. Those names are product copy, so the rule stays off, as before 4.14, until they are
 * reviewed. Every other default rule runs.
 */
export const DEFERRED_RULES = ["label-content-name-mismatch"];

/**
 * Runs axe once finite entrance animations have finished, so contrast is measured on settled
 * text rather than mid fade-in. Looping ambient layers (mist, motes) are excluded: they never
 * finish and carry no text.
 */
export async function analyzeAccessibility(page: Page) {
  await page.evaluate(async () => {
    await document.fonts.ready;
    const nextFrame = () => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
    // Late-rendered content can start its entrance after the first wait, so settle until quiet.
    for (;;) {
      await nextFrame();
      const running = document
        .getAnimations()
        .filter((animation) => animation.playState === "running")
        .filter((animation) => Number.isFinite(animation.effect?.getComputedTiming().endTime ?? Infinity));
      if (running.length === 0) return;
      await Promise.all(running.map((animation) => animation.finished.catch(() => undefined)));
    }
  });
  return new AxeBuilder({ page }).disableRules(DEFERRED_RULES).analyze();
}
