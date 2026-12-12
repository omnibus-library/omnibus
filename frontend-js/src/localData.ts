import { READING_POSITION_PREFIX } from "./pages/Reader/start";
import { LISTENING_POSITION_PREFIX } from "./playback/boot";

// A book's position kept on this device, whoever was signed in.
const POSITION_PREFIXES = [READING_POSITION_PREFIX, LISTENING_POSITION_PREFIX];

/** Removes what this browser stored for `userId`: their per-account keys and the local book positions. Device preferences (views, theme, typography) stay. */
export function forgetAccountData(userId: number) {
  const owned = `::${userId}::`;
  try {
    const keys = Array.from({ length: localStorage.length }, (_, i) =>
      localStorage.key(i),
    ).filter((key): key is string => key !== null);
    for (const key of keys) {
      if (
        key.includes(owned) ||
        POSITION_PREFIXES.some((prefix) => key.startsWith(prefix))
      ) {
        localStorage.removeItem(key);
      }
    }
  } catch {
    // Storage blocked: nothing was kept there.
  }
}
