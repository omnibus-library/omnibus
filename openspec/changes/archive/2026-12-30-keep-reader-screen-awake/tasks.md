# Tasks

## 1. One owner for the idle timer

- [x] 1.1 Add `ScreenAwake` (`omnibus-ios/omnibus/Services/ScreenAwake.swift`) and add `ScreenAwakeTests` for the flag being on while anyone holds and off once nobody does, one holder releasing leaving the other's hold, and releasing without a hold being harmless
- [x] 1.2 Hold through it from `CarModeView` on appear and release on disappear, and verify with `git grep -n isIdleTimerDisabled -- '*.swift'` that `ScreenAwake` is the only writer

## 2. The reader's hold

- [x] 2.1 Add `ReaderScreenHold` (`omnibus-ios/omnibus/Reader/ReaderScreenAwake.swift`) with an injected wait, and add `ReaderScreenAwakeTests` for `renew()` holding and releasing after exactly 240 seconds, a second `renew()` cancelling the first countdown, `end()` releasing at once, a hold freed mid-countdown still releasing, and two readers' holds over one `ScreenAwake` not undoing each other
- [x] 2.2 Add the probe view that renews on entering a window and ends on leaving it, renews when its window's scene becomes active (`UIScene.didActivateNotification`), and sees each new touch through a recognizer delegate on the window that refuses it, and add tests in `ReaderScreenAwakeTests` for each, with the probe in a `UIWindow` as `PDFStageGestureTests` does
- [x] 2.3 Attach the probe once around the reader cover in `MainTabView`, and add `modifierHoldsTheIdleTimerWhileOnScreen`, which hosts the modifier in a window and checks the system's idle timer goes on and off, and verify with `git diff` that no reader view carries its own

## 3. Docs

- [x] 3.1 Update the Car Mode paragraph and add a reader paragraph in `omnibus-ios/README.md`, and verify they match `ScreenAwake` and `ReaderScreenHold`
- [x] 3.2 Add the 4-minute hold under "Reading an ebook" in `site/src/docs/ios.html`, and verify `just site-docs-check` passes

## 4. Integration

- [x] 4.1 Run `just lint` and `just test` and verify both exit 0

## Workflow follow-up

- The Swift tests run only in CI, on the `iOS` workflow; the PR's gate is that run being green.
