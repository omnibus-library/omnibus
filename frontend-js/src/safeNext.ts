const SIGNED_OUT_PATHS = ["/login", "/register", "/connect"];

/** Whether `pathname` is a screen for someone who is not signed in. */
export const isSignedOutPath = (pathname: string) =>
  SIGNED_OUT_PATHS.includes(pathname);

/**
 * The in-app path a `?next=` asks to return to, or `null` when it would leave
 * the app or land back on a signed-out screen. Mirrors `routes::safe_next`.
 */
export function safeNext(next: string | null): string | null {
  if (next === null) return null;
  const isLocalPath =
    next.startsWith("/") &&
    !next.startsWith("//") &&
    !next.includes("\\") &&
    !next.includes("://") &&
    ![...next].some((ch) => /\p{Cc}/u.test(ch));
  if (!isLocalPath) return null;
  const pathname = next.split(/[?#]/)[0] ?? "";
  return isSignedOutPath(pathname) ? null : next;
}

/** /login, carrying the page a guest was sent away from. */
export function loginHref(from: string): string {
  return from === "/" ? "/login" : `/login?next=${encodeURIComponent(from)}`;
}
