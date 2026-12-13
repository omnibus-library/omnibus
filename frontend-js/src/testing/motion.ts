/**
 * Makes the page ask for reduced motion until the returned function is called. A `matchMedia` stub would never
 * reach the stylesheet, so this emulates the media feature itself.
 */
export async function reduceMotion() {
  const { cdp } = await import("vitest/browser");
  const session = cdp();
  await session.send("Emulation.setEmulatedMedia", {
    features: [{ name: "prefers-reduced-motion", value: "reduce" }],
  });
  return () =>
    session.send("Emulation.setEmulatedMedia", {
      features: [{ name: "prefers-reduced-motion", value: "" }],
    });
}
