# Design

## Context

iOS has no public API to read or change the Auto-Lock interval. The one lever an app has is `UIApplication.shared.isIdleTimerDisabled`, a single process-wide flag: while it is `true` the screen doesn't dim or lock, and when it goes back to `false` the system's own Auto-Lock countdown takes over.

`CarModeView` was the only code that used the flag. It saved the value it found on appear and restored it on disappear. The reader and the full-screen player are app-global presentations: `MainTabView.body`'s `fullScreenCover(item: readerBinding)` is the one place `ReaderView`, `PDFReaderView` and `ComicReaderView` are presented. The app supports several iPad windows, and `Presentation.shared.reader` presents in each of them.

## Goals / Non-Goals

**Goals:**
- Keep the screen on for 4 minutes after the last touch while any of the three readers is open, then give the screen back to Auto-Lock.
- Make the flag's owner one place, so two surfaces holding the screen can't undo each other.

**Non-Goals:**
- A setting for the duration, or an "always on" option.
- Android and the web client.
- Counting page turns made without a touch (a hardware keyboard, a switch, an audiobook follow). Only a touch renews the hold, so a reader who turns pages with no touch gets the hold's 4 minutes from their last one.
- Counting typing on the system keyboard, which has its own window.
- A Low Power Mode special case.

## Decisions

- **A fixed 4-minute hold, then the timer goes back to the system.** With no way to read the reader's Auto-Lock setting, the app can't hold the screen for "a bit longer than Auto-Lock", and holding it for as long as a book is open would drain a battery on a book left on a table. 4 minutes is long enough for a slow page and short enough that an abandoned book costs little. After it, `isIdleTimerDisabled` goes back to `false` and the system's Auto-Lock takes over as the reader set it. The alternative, changing the system setting, isn't possible for an app.
- **One owner, `ScreenAwake`, holding by instance.** The flag is `true` while the set of holder ids isn't empty and `false` once it is; it is the only code that writes `isIdleTimerDisabled`. Each reader (`ReaderScreenHold`) and each Car Mode screen holds under a `UUID` of its own, not under a role: with several iPad windows open, two readers or two Car Mode screens would share a role, and one's lapse or closing would drop the other's hold. Car Mode's save-and-restore protected other holders from being stamped on, but it breaks once a second surface toggles the flag: its restore could bring back a stale `true`, and the reader's hold lapsing could clear Car Mode's. A set of ids keeps both guarantees, and releasing an id that isn't in it is harmless. The owner takes the write as an injected closure, so tests read what it was told rather than the system's flag.
- **Touches are seen through a gesture recognizer delegate on the window.** The reader's own surfaces swallow touches in different ways (a `WKWebView` that posts messages from JavaScript, PDFKit's scrollers, the comic pager's zoom view, sheets over the reader), so hooking each reader would miss some and repeat the work three times. The probe puts a plain `UIGestureRecognizer` on the `UIWindow` with itself as its delegate. UIKit asks `gestureRecognizer(_:shouldReceive:)` for each new touch in the window; the probe renews the hold and answers `false`, so the recognizer never receives a touch and no reader gesture changes. A recognizer that instead fails in `touchesBegan` would get nothing more until every finger lifts, so a thumb resting on the page would hide later taps. The alternative, overriding `UIApplication.sendEvent`, would mean replacing the app's entry point to watch for something a delegate already sees.
- **A probe view starts and ends the hold, attached once in `MainTabView`.** A `UIView` that takes no touches, in the reader cover's background, moves to a window when the cover appears and leaves it when it is dismissed; those are the two moments that start and end the hold, and it finds the window it must watch from where it is rather than from a global. One attachment around the three readers means a fourth reader can't forget it. A full-screen cover over the reader, such as the player, takes the probe out of its window, so the hold ends there and starts afresh on return. That is deliberate: the player isn't a page being read.
- **Coming back renews the hold through the scene, not the app.** The probe renews when `UIScene.didActivateNotification` is posted for the scene its window is in, so unlocking onto an open book gets its 4 minutes without a touch. `UIApplication.didBecomeActiveNotification` isn't posted when CarPlay or another iPad window kept the app active, and another window's scene activating must not renew this one.
- **The countdown is a task with an injected wait.** `renew()` cancels the running countdown, holds the reader's id, and starts a task that waits 240 seconds and then releases. The wait is a parameter (`Task.sleep` in the app) so tests finish it on demand. The task captures `ScreenAwake`, the wait and the id rather than the hold, so a hold freed mid-countdown still lets the screen go. A wait that finished but hasn't resumed when `renew()` cancels it must not release, so the task checks for cancellation after the wait.

## Risks / Trade-offs

- [A reader who goes over 4 minutes on one page sees the screen dim as Auto-Lock takes over] → Any touch renews the hold, and what applies is the reader's own Auto-Lock setting, not a shorter one.
- [Whether the system's countdown restarts from zero when the flag clears, or locks sooner because the screen has been idle all along, isn't documented] → Unconfirmed; it needs a device with Auto-Lock set to 30 seconds.
- [The recognizer sits on the window for the whole time a book is open] → It refuses every touch, so it costs one delegate call per new touch, and it is removed from that window when the book is closed.
- [Two surfaces holding the screen] → `ScreenAwake`'s set of ids; `ScreenAwakeTests` covers one holder releasing while another holds, and `ReaderScreenHoldTests` covers two readers over one `ScreenAwake`.
