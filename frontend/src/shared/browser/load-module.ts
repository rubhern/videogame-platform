/** Waits between attempts: long enough for a dropped connection, short enough for a visitor. */
const RETRY_DELAYS_MS = [500, 2_000];

/**
 * Runs a dynamic `import()` again when it fails. A browser fetches a failed module anew, so a lost
 * connection or a refused request recovers here. A chunk a newer release replaced never does: only
 * a new document names the current ones, so the last failure is left to the caller.
 */
export async function loadModule<T>(load: () => Promise<T>): Promise<T> {
  for (const delay of RETRY_DELAYS_MS) {
    try {
      return await load();
    } catch {
      await new Promise((resolve) => setTimeout(resolve, delay));
    }
  }
  return load();
}
