import "@testing-library/jest-dom/vitest";
import { focusManager, onlineManager } from "@tanstack/react-query";
import { cleanup, configure } from "@testing-library/react";
import { afterEach } from "vitest";

// A lazy route's chunk transforms on first use, which outlasts the 1 s default `findBy*` wait
// once the storybook project shares the machine; the stories' preview waits 4 s for the same reason.
configure({ asyncUtilTimeout: 4000 });

afterEach(() => {
  cleanup();
  focusManager.setFocused(undefined);
  onlineManager.setOnline(true);
  localStorage.clear();
});

// jsdom lays nothing out, so it has no ResizeObserver.
globalThis.ResizeObserver ??= class {
  observe() {}
  unobserve() {}
  disconnect() {}
};

// jsdom plays no media; the player's calls on its <audio> do nothing here.
Object.assign(HTMLMediaElement.prototype, {
  load() {},
  pause() {},
  play: () => Promise.resolve(),
});
