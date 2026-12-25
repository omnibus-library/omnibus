import type { Meta, StoryObj } from "@storybook/react-vite";
import { Link, Route, Routes, useLocation, useNavigate } from "react-router";
import { expect, fireEvent, waitFor, within } from "storybook/test";
import { forgetScrollPositions } from "../../scrollRestore";
import { panelSlidIn } from "../BookDetail/BookTabs";
import { Club } from "./Club";
import { clubMeta, opened } from "./clubStoryMeta";

/** The address bar and Back button a memory router doesn't draw. */
function Browser() {
  const navigate = useNavigate();
  const { pathname, search } = useLocation();
  return (
    // Fixed, so a click never scrolls the window to reach it.
    <nav style={{ position: "fixed", bottom: 0, right: 0, zIndex: 10 }}>
      <button type="button" onClick={() => navigate(-1)}>
        Go back
      </button>
      <output data-testid="address">{pathname + search}</output>
    </nav>
  );
}

const meta = {
  ...clubMeta,
  title: "Pages/Club/Tabs",
  beforeEach(context) {
    forgetScrollPositions();
    window.scrollTo(0, 0);
    return clubMeta.beforeEach(context);
  },
  render: () => (
    <div style={{ minHeight: "300vh" }}>
      <Browser />
      <Routes>
        <Route path="/clubs/:id" element={<Club />} />
        <Route path="/books/:uuid" element={<p>A book page</p>} />
        <Route
          path="/start"
          element={<Link to="/clubs/1">Open the club</Link>}
        />
      </Routes>
    </div>
  ),
} satisfies Meta<typeof Club>;

export default meta;
type Story = StoryObj<typeof meta>;

const nextFrame = () => new Promise((frame) => requestAnimationFrame(frame));

/** Scrolls the window and waits out the frame that fires the scroll event and the one that records it. */
async function scrollWindowTo(y: number) {
  window.scrollTo(0, y);
  await waitFor(() => expect(window.scrollY).toBe(y));
  await nextFrame();
  await nextFrame();
}

export const BackFromABookReturnsToTheBooksTabWhereItWas: Story = {
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    await userEvent.click(canvas.getByRole("tab", { name: "Books" }));
    await panelSlidIn();
    await expect(canvas.getByTestId("address")).toHaveTextContent(
      "/clubs/1?tab=books",
    );
    await scrollWindowTo(400);

    const books = within(canvas.getByRole("tabpanel", { name: "Books" }));
    // fireEvent, not userEvent: a pointer click would scroll the link into view first.
    fireEvent.click(books.getByRole("link", { name: "Babel" }));
    await canvas.findByText("A book page");
    await scrollWindowTo(0);
    await userEvent.click(canvas.getByRole("button", { name: "Go back" }));

    await opened(canvas);
    await expect(canvas.getByRole("tab", { name: "Books" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    await waitFor(() => expect(window.scrollY).toBe(400));
  },
};

export const SwitchingTabsLeavesNothingForBackToStepThrough: Story = {
  parameters: { path: "/start" },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("link", { name: "Open the club" }));
    await opened(canvas);
    await userEvent.click(canvas.getByRole("tab", { name: "Highlights" }));
    await expect(canvas.getByTestId("address")).toHaveTextContent(
      "/clubs/1?tab=notes",
    );
    await userEvent.click(canvas.getByRole("tab", { name: "Overview" }));
    await expect(canvas.getByTestId("address").textContent).toBe("/clubs/1");
    await userEvent.click(canvas.getByRole("tab", { name: "Books" }));

    await userEvent.click(canvas.getByRole("button", { name: "Go back" }));
    await expect(
      await canvas.findByRole("link", { name: "Open the club" }),
    ).toBeVisible();
  },
};

export const ALinkToTheOldNotesTabOpensHighlights: Story = {
  parameters: { path: "/clubs/1?tab=notes" },
  play: async ({ canvas }) => {
    await opened(canvas);
    await expect(
      canvas.getByRole("tab", { name: "Highlights" }),
    ).toHaveAttribute("aria-selected", "true");
    await expect(
      canvas.getByRole("tabpanel", { name: "Highlights" }),
    ).toBeVisible();
  },
};
