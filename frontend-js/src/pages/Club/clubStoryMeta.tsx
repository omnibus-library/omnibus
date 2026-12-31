import type { Meta } from "@storybook/react-vite";
import { Route, Routes } from "react-router";
import { within } from "storybook/test";
import {
  type ClubWorld,
  type ClubWrite,
  clubHandlers,
  clubWorld,
} from "../../testing/clubHandlers";
import { Club } from "./Club";

export const writes: ClubWrite[] = [];

/** The world each story starts from; a story's `beforeEach` changes it before the page reads it. */
export const story: { world: ClubWorld } = { world: clubWorld() };

/** What both Club story files share; each adds its own `title`. Ada owns Sunday Readers (club 1). */
export const clubMeta = {
  component: Club,
  parameters: { path: "/clubs/1" },
  beforeEach({ msw }) {
    writes.length = 0;
    story.world = clubWorld();
    msw.use(...clubHandlers(story.world, writes));
  },
  render: () => (
    <Routes>
      <Route path="/clubs/:id" element={<Club />} />
      <Route path="/clubs" element={<p>The clubs index</p>} />
    </Routes>
  ),
} satisfies Meta<typeof Club>;

type Canvas = ReturnType<typeof within>;

/** Waits for the club's name, so the page has its answer. */
export const opened = (canvas: Canvas, name = "Sunday Readers") =>
  canvas.findByRole("heading", { level: 1, name });

/** Opens the ⋯ menu and returns it. */
export async function openMenu(
  canvas: Canvas,
  userEvent: { click: (e: Element) => Promise<void> },
) {
  await userEvent.click(
    await canvas.findByRole("button", { name: "Club actions" }),
  );
  return within(canvas.getByRole("menu", { name: "Club actions" }));
}
