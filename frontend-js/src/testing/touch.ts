import { spyOn } from "storybook/test";
import { COARSE_POINTER_QUERY } from "../useMediaQuery";

/** The page's media queries, but with a touch screen's pointer, as a tablet reports. Returns the restore a story's `beforeEach` hands back. */
export function withATouchScreen() {
  const real = window.matchMedia.bind(window);
  const touch = spyOn(window, "matchMedia").mockImplementation((query) => {
    if (query !== COARSE_POINTER_QUERY) return real(query);
    const list: MediaQueryList = {
      matches: true,
      media: query,
      onchange: null,
      addEventListener: () => {},
      removeEventListener: () => {},
      addListener: () => {},
      removeListener: () => {},
      dispatchEvent: () => false,
    };
    return list;
  });
  return () => touch.mockRestore();
}
