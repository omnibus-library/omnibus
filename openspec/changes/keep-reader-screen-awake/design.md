# Design

## Context

iOS has no public API to read or change the Auto-Lock interval. The one lever an app has is `UIApplication.shared.isIdleTimerDisabled`, a single process-wide flag: while it is `true` the screen doesn't dim or lock, and when it goes back to `false` the system's own countdown starts from zero.

`CarModeView` is the only code that uses the flag today. It saves the value it found on appear and restores it on disappear. The reader and the full-screen player are app-global presentations: `MainTabView.body`'s `fullScreenCover(item: readerBinding)` is the one place `ReaderView`, `PDFReaderView` and `ComicReaderView` are presented.

## Goals / Non-Goals

**Goals:**
- Keep the screen on for 4 minutes after the last touch while any of the three readers is open, then give the screen back to Auto-Lock.
- Make the flag's owner one place, so two surfaces holding the screen can't undo each other.

**Non-Goals:**
- A setting for the duration, or an "always on" option.
- Android and the web client.
- Counting page turns made without a touch (a hardware keyboard, a switch, an audiobook follow). Only a touch renews the hold, so a reader who turns pages with no touch gets the hold's 4 minutes from their last one.
- A Low Power Mode special case.

## Decisions

- **A fixed 4-minute hold, then the timer goes back to the system.** With no way to read the reader's Auto-Lock setting, the app can't hold the screen for "a bit longer than Auto-Lock", and holding it for as long as a book is open would drain a battery on a book left on a table. 4 minutes is long enough for a slow page and short enough that an abandoned book costs little. After it, `isIdleTimerDisabled` goes back to `false` and Auto-Lock counts down as the reader set it. The alternative, changing the system setting, isn't possible for an app.
- **One owner, `ScreenAwake`, with a set of holders.** The flag is `true` while any holder (`carMode`, `reader`) is in the set and `false` once the set is empty; it is the only code that writes `isIdleTimerDisabled`. Car Mode's save-and-restore protected other holders from being stamped on, but it breaks once a second surface toggles the flag: Car Mode's restore could bring back a stale `true`, and the reader's hold lapsing could clear Car Mode's. A set keeps both guarantees, and releasing a holder that isn't in it is harmless. The owner takes the write as an injected closure, so tests read what it was told rather than the system's flag.
- **Touches are seen by a gesture recognizer on the window.** The reader's own surfaces swallow touches in different ways (a `WKWebView` that posts messages from JavaScript, PDFKit's scrollers, the comic pager's zoom view, sheets over the reader), so hooking each reader would miss some and repeat the work three times. A recognizer on the `UIWindow` sees every touch begin whichever view takes it. On `touchesBegan` it reports and sets `state = .failed`; with `cancelsTouchesInView`, `delaysTouchesBegan` and `delaysTouchesEnded` all `false`, it never recognizes anything and no reader gesture changes. The alternative, overriding `UIApplication.sendEvent`, would mean replacing the app's entry point to watch for something a recognizer already sees.
- **A probe view starts and ends the hold, attached once in `MainTabView`.** A zero-size, hit-test-transparent `UIView` in the reader cover's background moves to a window when the cover appears and leaves it when it is dismissed; those are the two moments that start and end the hold, and it finds the window it must watch from where it is rather than from a global. One attachment around the three readers means a fourth reader can't forget it. `UIApplication.didBecomeActiveNotification` renews the hold while the probe is in a window, so unlocking onto an open book gets its 4 minutes without a touch.
- **The countdown is a task with an injected wait.** `renew()` cancels the running countdown, holds `reader`, and starts a task that waits 240 seconds and then releases. The wait is a parameter (`Task.sleep` in the app) so tests finish it on demand. A wait that finished but hasn't resumed when `renew()` cancels it must not release, so the task checks for cancellation after the wait.

## Risks / Trade-offs

- [A reader who goes over 4 minutes on one page sees the screen dim as Auto-Lock takes over] → Any touch renews the hold, and what applies is the reader's own Auto-Lock setting, not a shorter one.
- [The recognizer sits on the window for the whole time a book is open] → It fails on the first touch of each sequence, so it costs one callback per touch, and it is removed from that window when the book is closed.
- [Two surfaces holding the screen] → `ScreenAwake`'s holder set; `ScreenAwakeTests` covers one holder releasing while the other holds.
