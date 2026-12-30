# Proposal

## Why

On the iPhone the screen locks in the middle of a page. Reading a page takes longer than the shortest Auto-Lock setting (30 seconds), and a reader who isn't touching the screen has nothing else to keep it on. They tap to wake the phone and may unlock it again before they can carry on (#3407).

## What Changes

- While a book is open in the iOS reader (EPUB, PDF or comic), the screen stays on for 4 minutes after the last touch. A touch starts the 4 minutes again.
- Coming back to the app with a book open starts the 4 minutes again, so unlocking onto an open book doesn't leave the screen on a stale countdown.
- After the 4 minutes, the iPhone's own Auto-Lock setting applies as the reader set it. Closing the book hands it back at once.
- Car Mode keeps its own hold on the screen, whatever the reader does or doesn't do.

## Capabilities

### New Capabilities
- `reader-screen-awake`: how long the iPhone's screen stays on while a book is open in the reader.

### Modified Capabilities

## Impact

- `omnibus-ios`: a new owner for the system's idle-timer flag (`Services/ScreenAwake.swift`), which Car Mode now holds through instead of writing the flag itself; a reader hold (`Reader/ReaderScreenAwake.swift`) attached once around the three readers in `App/MainTabView.swift`.
- Docs: `omnibus-ios/README.md` and `site/src/docs/ios.html`.
- Server, web, Android and the `/api/*` contract: no change.
