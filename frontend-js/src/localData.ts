// A book's position kept on this device, whoever was signed in.
const POSITION_PREFIXES = ["omn.reading::", "omn.listening::"];

/** Removes what this browser stored for `userId`: their per-account keys and the local book positions. Device preferences (views, theme, typography) stay. */
export function forgetAccountData(
  userId: number,
  storage: Storage = localStorage,
) {
  const owned = `::${userId}::`;
  try {
    const keys = Array.from({ length: storage.length }, (_, i) =>
      storage.key(i),
    ).filter((key): key is string => key !== null);
    for (const key of keys) {
      if (
        key.includes(owned) ||
        POSITION_PREFIXES.some((prefix) => key.startsWith(prefix))
      ) {
        storage.removeItem(key);
      }
    }
  } catch {
    // Storage blocked: nothing was kept there.
  }
}
