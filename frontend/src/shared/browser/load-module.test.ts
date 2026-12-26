import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { loadModule } from "./load-module";

const failure = new TypeError("Failed to fetch dynamically imported module");

beforeEach(() => { vi.useFakeTimers(); });
afterEach(() => { vi.useRealTimers(); });

it("loads a module once when it arrives", async () => {
  const load = vi.fn().mockResolvedValue("page");

  await expect(loadModule(load)).resolves.toBe("page");
  expect(load).toHaveBeenCalledTimes(1);
});

it("asks again for a module that failed", async () => {
  const load = vi.fn().mockRejectedValueOnce(failure).mockRejectedValueOnce(failure).mockResolvedValue("page");

  const loaded = loadModule(load);
  await vi.runAllTimersAsync();

  await expect(loaded).resolves.toBe("page");
  expect(load).toHaveBeenCalledTimes(3);
});

it("gives up with the module's own error after three attempts", async () => {
  const load = vi.fn().mockRejectedValue(failure);

  const loaded = expect(loadModule(load)).rejects.toBe(failure);
  await vi.runAllTimersAsync();

  await loaded;
  expect(load).toHaveBeenCalledTimes(3);
});
