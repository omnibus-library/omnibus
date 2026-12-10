import { useQuery, useQueryClient } from "@tanstack/react-query";
import { type RefObject, useEffect, useRef, useState } from "react";
import { Outlet, useLocation, useNavigate, useParams } from "react-router";
import {
  type BookUuid,
  coverUrl,
  type BookDetail as Detail,
  parseBookUuid,
} from "../../api";
import { Loading } from "../../components/Loading/Loading";
import { PageError, PageNotFound } from "../../components/PageState/PageState";
import { PageTitle } from "../../components/PageTitle/PageTitle";
import { ToastProvider } from "../../components/Toast/Toast";
import { prefersReducedMotion } from "../../motion";
import { type BookDialog, BookDialogs } from "./BookDialogs";
import {
  BookTabs,
  indexOf,
  isTabId,
  panelId,
  tabId,
  useBookTabs,
} from "./BookTabs";
import { FilesDetails } from "./FilesDetails";
import { Hero } from "./Hero";
import { Highlights } from "./Highlights";
import { Overview } from "./Overview";
import { bookQuery } from "./queries";
import { SERIES_ID } from "./Related";
import { ReviewsTab } from "./ReviewsTab";
import { useMyRating } from "./useMyRating";
import "./BookDetail.css";
import "./BookPage.css";

/** Where "Leave a review" can land on the Reviews tab, best first. */
const REVIEW_FOCUS = [
  '[data-testid="review-read-full"]',
  '[data-testid="review-stars"] [tabindex="0"]',
  "textarea",
];

/** Whether the element is out of the viewport, so a drifting backdrop can stop. */
function useOffscreen(target: RefObject<HTMLElement | null>) {
  const [offscreen, setOffscreen] = useState(false);
  useEffect(() => {
    const element = target.current;
    if (!element || !("IntersectionObserver" in window)) return;
    // Entries queue oldest first; the last is where the element is now.
    const watch = new IntersectionObserver((entries) =>
      setOffscreen(!entries.at(-1)?.isIntersecting),
    );
    watch.observe(element);
    return () => watch.disconnect();
  }, [target]);
  return offscreen;
}

/** The cover, blurred and tinted behind the hero; a book with none gets its accent instead. */
export function Backdrop({ book }: { book: Detail }) {
  return (
    <div className="bp-backdrop" aria-hidden="true">
      <div className="bp-cam">
        <div className={book.hasCover ? "bp-drift" : "bp-drift is-plain"}>
          {book.hasCover && <img src={coverUrl(book.uuid)} alt="" />}
        </div>
      </div>
      <div className="bp-warm" />
      <div className="bp-shade" />
      <div className="bp-dim" />
    </div>
  );
}

function Page({ book }: { book: Detail }) {
  // A link may open the page on a tab, such as the club page's Share highlights.
  const state = useLocation().state as {
    tab?: unknown;
    select?: unknown;
  } | null;
  const asked = state?.tab;
  const { tab, entering, selectTab, stillOn } = useBookTabs(
    isTabId(asked) ? asked : "overview",
  );
  // One queue for every write to your review, whichever control makes it.
  const rating = useMyRating(book.uuid);
  const [dialog, setDialog] = useState<BookDialog | null>(null);
  // Takes the reader to "Read your review" where the Reviews tab shows one, else their rating, else its composer when the stars can't take focus.
  // Each of these waits for the turn to be drawn, and does nothing if the reader has picked another tab meanwhile.
  const leaveReview = async () => {
    await selectTab("reviews", true);
    if (!stillOn("reviews")) return;
    const panel = document.getElementById(panelId("reviews"));
    // A control the width hides has no boxes, so the next one takes focus.
    const target = REVIEW_FOCUS.map((selector) =>
      panel?.querySelector<HTMLElement>(selector),
    ).find((element) => element?.getClientRects().length);
    target?.focus({ preventScroll: true });
    target?.scrollIntoView({
      behavior: prefersReducedMotion() ? "auto" : "smooth",
      block: "center",
    });
  };
  // Focus lands on the tab, so the next Tab goes into the reviews rather than back to the hero.
  // The scroll waits for the turn: one that ran under it would paint the snapshots over the top bar.
  const openReviews = async () => {
    await selectTab("reviews", true);
    if (!stillOn("reviews")) return;
    const tab = document.getElementById(tabId("reviews"));
    tab?.focus({ preventScroll: true });
    tab?.closest(".bp-tabs")?.scrollIntoView({
      behavior: prefersReducedMotion() ? "auto" : "smooth",
      block: "start",
    });
  };
  const showSeries = async () => {
    await selectTab("overview", true);
    if (!stillOn("overview")) return;
    document.getElementById(SERIES_ID)?.scrollIntoView({
      behavior: prefersReducedMotion() ? "auto" : "smooth",
      block: "start",
    });
  };
  const stage = useRef<HTMLElement>(null);
  const offscreen = useOffscreen(stage);
  return (
    <ToastProvider>
      <div
        className="bp-root"
        style={book.accent ? { "--accent": book.accent } : undefined}
      >
        <PageTitle page={book.title} />
        <header
          ref={stage}
          className={offscreen ? "bp-stage is-offscreen" : "bp-stage"}
          data-tab={tab}
          style={{ "--tab": indexOf(tab) }}
        >
          <Backdrop book={book} />
          <div className="bp-stage-body">
            <Hero
              book={book}
              rating={rating}
              onShowSeries={showSeries}
              onOpenReviews={openReviews}
              onOpenDialog={setDialog}
              onLeaveReview={leaveReview}
            />
          </div>
        </header>
        <BookTabs
          tab={tab}
          entering={entering}
          onSelect={selectTab}
          panels={{
            overview: <Overview book={book} onOpenDialog={setDialog} />,
            reviews: (
              <ReviewsTab
                book={book}
                rating={rating}
                active={tab === "reviews"}
              />
            ),
            highlights: (
              <Highlights book={book} selecting={state?.select === true} />
            ),
            files: <FilesDetails book={book} onOpenDialog={setDialog} />,
          }}
        />
        <BookDialogs
          book={book}
          dialog={dialog}
          onClose={() => setDialog(null)}
        />
        {/* The metadata editor, a sheet over this page, once the book is here to sit under it. */}
        <Outlet />
      </div>
    </ToastProvider>
  );
}

function BookDetailFor({ uuid }: { uuid: BookUuid }) {
  const book = useQuery(bookQuery(uuid));
  const navigate = useNavigate();
  const location = useLocation();
  const client = useQueryClient();
  // A merged-away uuid resolves to the surviving book; its page keys are the survivor's.
  useEffect(() => {
    if (book.data && book.data.uuid !== uuid) {
      // Seeded so the survivor's page opens on this answer instead of a loader and a refetch.
      client.setQueryData(bookQuery(book.data.uuid).queryKey, book.data);
      // The rest of the address, `/edit` included, moves with it. Cut at the segment, since the
      // route's uuid is decoded and the address may not be.
      navigate(
        {
          pathname: location.pathname.replace(
            /^\/books\/[^/]+/,
            `/books/${book.data.uuid}`,
          ),
          search: location.search,
        },
        { replace: true, state: location.state },
      );
    }
  }, [book.data, uuid, location, navigate, client]);
  switch (book.status) {
    case "pending":
      return <Loading kind="page" label="Taking it off the shelf" />;
    case "error":
      return (
        <PageError message={`Couldn't load the book: ${book.error.message}`} />
      );
    case "success":
      return book.data ? (
        <Page key={book.data.uuid} book={book.data} />
      ) : (
        <PageNotFound subject="Book" />
      );
    default: {
      const _exhaustive: never = book;
      return _exhaustive;
    }
  }
}

export function BookDetail() {
  const uuid = parseBookUuid(useParams().uuid);
  return uuid ? <BookDetailFor uuid={uuid} /> : <PageNotFound subject="Book" />;
}
