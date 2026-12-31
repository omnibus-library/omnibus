import {
  type KeyboardEvent,
  type ReactNode,
  useCallback,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
} from "react";
import { flushSync } from "react-dom";
import { prefersReducedMotion } from "../../motion";

export const TABS = [
  { id: "overview", label: "Overview" },
  { id: "reviews", label: "Reviews & Journal", short: "Reviews" },
  { id: "highlights", label: "Highlights" },
  { id: "files", label: "Files & Details", short: "Files" },
] as const;

export type TabId = (typeof TABS)[number]["id"];

/** One tab of a page's strip; `short` is the visible text under 720 px. */
export type PageTab<Id extends string> = {
  id: Id;
  label: string;
  short?: string;
};

export const indexOf = (id: TabId) => TABS.findIndex((tab) => tab.id === id);

/** Whether `id` names one of the book page's tabs. */
export const isTabId = (id: unknown): id is TabId =>
  TABS.some((tab) => tab.id === id);

/** The book page's tabs, opening on `first`: Overview unless a link asked for another. */
export const useBookTabs = (first: TabId = "overview") =>
  usePageTabs<TabId>(TABS, first);

/** Resolves once the panel that just opened has slid in, or another tab cut its slide short. */
export const panelSlidIn = async (): Promise<void> => {
  const slides = document
    .getAnimations()
    .filter(
      (animation) =>
        animation instanceof CSSAnimation &&
        animation.animationName === "bp-page-in",
    );
  await Promise.all(slides.map((slide) => slide.finished.catch(() => {})));
};

/** The open tab of `tabs` and how to change it. The new panel slides in on the live page, so a click mid-slide lands at once; `--dir` tells it which side to come from. */
export function usePageTabs<Id extends string>(
  tabs: readonly PageTab<Id>[],
  first: Id,
) {
  const [tab, setTab] = useState<Id>(first);
  // The panel that just opened plays its own entrance.
  const [entering, setEntering] = useState<Id | null>(null);
  // The tab last asked for, read by a `selectTab` whose closure predates the last switch.
  const target = useRef<Id>(first);
  /** Shows `next` before it returns; the promise resolves at once, or with `settled` once the panel has slid in and laid itself out. */
  const selectTab = useCallback(
    (next: Id, settled = false): Promise<void> => {
      if (next === target.current) return Promise.resolve();
      const at = (id: Id) => tabs.findIndex((t) => t.id === id);
      document.documentElement.style.setProperty(
        "--dir",
        at(next) > at(target.current) ? "1" : "-1",
      );
      target.current = next;
      flushSync(() => {
        setTab(next);
        setEntering(prefersReducedMotion() ? null : next);
      });
      return settled ? panelSlidIn() : Promise.resolve();
    },
    [tabs],
  );
  /** Whether `id` is still the tab last asked for, so a caller that waited on a slide can tell the reader moved on. */
  const stillOn = useCallback((id: Id) => target.current === id, []);
  return { tab, entering, selectTab, stillOn };
}

/** The id of a tab, for a caller that moves focus onto it. */
export const tabId = (id: string, prefix = "bp") => `${prefix}-tab-${id}`;
/** The id of a tab's panel, for a caller that reaches into one once it is shown. */
export const panelId = (id: string, prefix = "bp") => `${prefix}-panel-${id}`;

type PageTabsProps<Id extends string> = {
  tabs: readonly PageTab<Id>[];
  /** The tab list's accessible name. */
  label: string;
  /** Starts every tab and panel id, so two strips never share one. */
  prefix: string;
  tab: Id;
  entering: Id | null;
  onSelect: (tab: Id) => void;
  /** Every panel stays mounted: a hidden one keeps its drafts and its queue. */
  panels: Record<Id, ReactNode>;
};

type BookTabsProps = Omit<PageTabsProps<TabId>, "tabs" | "label" | "prefix">;

/** The book page's four tabs. */
export const BookTabs = (props: BookTabsProps) => (
  <PageTabs tabs={TABS} label="Book sections" prefix="bp" {...props} />
);

/** The tab strip with its ribbon bookmark, over the panels it switches between. */
export function PageTabs<Id extends string>({
  tabs,
  label,
  prefix,
  tab,
  entering,
  onSelect,
  panels,
}: PageTabsProps<Id>) {
  const list = useRef<HTMLDivElement>(null);
  const ribbon = useRef<HTMLSpanElement>(null);
  const placed = useRef(false);
  const [left, setLeft] = useState(0);
  // Resizes and font loads move the ribbon at once; only a new selection makes it slide.
  const [sliding, setSliding] = useState(false);
  const [swings, setSwings] = useState(0);

  // `left`, from the open tab's measured centre, never a transform.
  const place = useCallback((slide: boolean) => {
    const box = list.current;
    const bookmark = ribbon.current;
    const open = box?.querySelector<HTMLElement>('[aria-selected="true"]');
    if (!box || !bookmark || !open) return;
    const [tabBox, listBox] = [
      open.getBoundingClientRect(),
      box.getBoundingClientRect(),
    ];
    setSliding(slide);
    setLeft(
      tabBox.left - listBox.left + tabBox.width / 2 - bookmark.offsetWidth / 2,
    );
  }, []);

  // biome-ignore lint/correctness/useExhaustiveDependencies: a new selection is what moves the ribbon
  useLayoutEffect(() => {
    place(placed.current);
    if (placed.current && !prefersReducedMotion()) setSwings((n) => n + 1);
    placed.current = true;
  }, [tab, place]);

  useEffect(() => {
    const box = list.current;
    if (!box) return;
    const watch = new ResizeObserver(() => place(false));
    watch.observe(box);
    void document.fonts?.ready.then(() => place(false));
    return () => watch.disconnect();
  }, [place]);

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    // From the focused tab, which moves at once, not the open one, which lags the page turn.
    const at = tabs.findIndex(
      (item) =>
        event.target instanceof Element &&
        event.target.id === tabId(item.id, prefix),
    );
    if (at < 0) return;
    const targets: Record<string, number> = {
      ArrowRight: at + 1,
      ArrowLeft: at - 1,
      Home: 0,
      End: tabs.length - 1,
    };
    const to = targets[event.key];
    if (to === undefined) return;
    event.preventDefault();
    const next = tabs[(to + tabs.length) % tabs.length];
    if (!next) return;
    onSelect(next.id);
    list.current
      ?.querySelector<HTMLElement>(`#${tabId(next.id, prefix)}`)
      ?.focus();
  };

  return (
    <>
      <div className="bp-tabs">
        <div
          ref={list}
          className="bp-tablist"
          role="tablist"
          aria-label={label}
          onKeyDown={onKeyDown}
        >
          {tabs.map((item) => (
            <button
              key={item.id}
              type="button"
              role="tab"
              id={tabId(item.id, prefix)}
              className="bp-tab"
              aria-controls={panelId(item.id, prefix)}
              // Under 720 px the visible text is the short one; the name stays whole.
              aria-label={item.label}
              aria-selected={tab === item.id}
              tabIndex={tab === item.id ? 0 : -1}
              onClick={() => onSelect(item.id)}
            >
              {item.short ? (
                <>
                  {item.short}
                  <span className="bp-tab-long">
                    {item.label.slice(item.short.length)}
                  </span>
                </>
              ) : (
                item.label
              )}
            </button>
          ))}
          <span
            ref={ribbon}
            className="bp-ribbon"
            style={{ left, transition: sliding ? undefined : "none" }}
            aria-hidden="true"
          >
            <svg
              key={swings}
              className={swings > 0 ? "is-swinging" : undefined}
              viewBox="0 0 22 46"
              preserveAspectRatio="none"
              aria-hidden="true"
            >
              <path className="bp-ribbon-cloth" d="M0 0H22V46L11 38L0 46Z" />
              <path d="M0 0H22V4H0Z" fill="#000" fillOpacity="0.35" />
              <path
                d="M3.5 6V41M18.5 6V41"
                stroke="#fff"
                strokeOpacity="0.18"
                strokeWidth="1"
                strokeDasharray="2 2"
              />
            </svg>
          </span>
        </div>
      </div>
      <div className="bp-page">
        <div className="bp-panels">
          {tabs.map((item) => (
            <section
              key={item.id}
              id={panelId(item.id, prefix)}
              className={
                entering === item.id
                  ? "bp-tabpanel bp-page-enter"
                  : "bp-tabpanel"
              }
              role="tabpanel"
              aria-labelledby={tabId(item.id, prefix)}
              hidden={tab !== item.id}
            >
              {panels[item.id]}
            </section>
          ))}
        </div>
      </div>
    </>
  );
}
