# Design

## Context

[`AudiobookPlaybackService`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/media3/AudiobookPlaybackService.kt) owns the audiobook's ExoPlayer and Media3 session. The phone controller attaches to that service through [`PlaybackServiceBridge`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/media3/PlaybackServiceBridge.kt). [`ChapterForwardingPlayer`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/media3/ChapterForwardingPlayer.kt) already publishes chapter-relative position and duration to system controllers, translates seeks back to book time, and supplies the chapter, book, author, and cover or generated artwork.

## Goals / Non-Goals

**Goals**

- Open Omnibus on Android Auto, see Home's audiobook Continue cards, and resume one through the phone's playback session.
- Show the cover thumbnail, chapter and book metadata, and chapter scrubber above the phone player's transport controls.
- Verify the same session and playback position on the phone, Desktop Head Unit, and a parked vehicle.

**Non-Goals**

- Full in-car catalog, search, title selection outside Continue Listening, or voice requests.
- Connect-time autoplay, car-specific sync offers, Android Automotive OS, or Google Play distribution.

## Decisions

### Approved Now Playing mockups

The mockups show a loaded chapter, a compact paused layout, a book without chapter markers, and the idle state. The car host renders all four. The mockups specify the content and control hierarchy. The host determines exact placement, chrome, and time-label formatting. The app supplies both elapsed position and total runtime. [Android playback control guidance](https://developer.android.com/design/ui/cars/guides/app-types/customize-playback-controls)

| Wide display and states | Compact display and states |
| --- | --- |
| ![Approved Now Playing mockup at wide width](mockups/now-playing.png) | ![Approved Now Playing mockup at compact width](mockups/now-playing-compact.png) |

### Approved Continue Listening mockups

The launcher shows the same audiobook entries as Home, with the host's Now Playing affordance when playback is available. The host renders the rows, progress indicators, and messages. Their exact arrangement and copy may vary with the head unit.

| Wide display | Compact display | Light display |
| --- | --- | --- |
| ![Continue Listening in a wide layout](mockups/continue-listening.png) | ![Continue Listening in a compact layout](mockups/continue-listening-compact.png) | ![Continue Listening in a light layout](mockups/continue-listening-light.png) |

### Expose the existing session to the projection host

Expose one `MediaLibrarySession` from `AudiobookPlaybackService` and keep the existing service connection, session activity, and foreground playback lifecycle. The Android Auto launcher asks for browse content separately from the playback controls. Serve a browsable Continue Listening node for hosts that require browsable top-level children, with the listening cards as playable entries. [Media3 library service](https://developer.android.com/media/media3/session/serve-content), [Android Auto browse hierarchy](https://developer.android.com/training/cars/media/create-media-browser/content-hierarchy)

### Share Home's Continue selection and resume behavior

Use [`LibraryRepository.getRecentProgressFlow()`](../../../app/src/main/java/com/omnibus/omnibus/data/library/LibraryRepository.kt) with Home's default limit, then apply the same selection and progress rules as [`ContinueCards`](../../../app/src/main/java/com/omnibus/omnibus/feature/library/ContinueCards.kt) before filtering to the cards presented as Listening. In particular, the five-card Home limit is applied to the combined reading and listening list. Use the existing cover pipeline and bounded thumbnails for browse art. Refresh recent progress on browse and validate the selected card against recent progress in the active session. Unknown cards and responses from a previous account or library cannot select a title.

Keep one player and one controller. Resolve a playback request from the head unit's opaque media ID to its Continue card. Route that card's book and file to the same controller path used by Home to resolve its saved position. If the selected book is already loaded, resume the existing session at its current position. The car's selection never passes an external media URI to ExoPlayer. Keep unsolicited connection events separate from explicit selection and playback commands.

### Use the existing chapter timeline and transport rules

Reuse the chapter metadata and seek translation in `ChapterForwardingPlayer`. At each chapter boundary, refresh the duration, position, and title together so the host can map the thumb to the active chapter. Without a chapter span, publish the book's duration and position. The existing artwork path supplies the cover or generated plate.

Extend [`AudiobookSessionCallback`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/media3/AudiobookSessionCallback.kt) with labeled previous and next chapter actions using the vector icons from [`PlayerTransport`](../../../app/src/main/java/com/omnibus/omnibus/feature/audiobook/player/PlayerTransport.kt). Use the existing 15- and 30-second skip paths and publish the corresponding symbols alongside the chapter actions. Publish the host's standard Play/Pause toggle in the central position. Route the chapter actions to [`AudiobookController`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/AudiobookController.kt) and derive their availability from the existing [`TransportRules`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/TransportRules.kt). Refresh preferences when the chapter or book changes and reject a stale chapter action once its target becomes unavailable.

Use Media3's projected-host identification for presentation and the existing session trust checks for access. Grant the projected host the session commands it needs and publish button preferences through the supported Media3 and platform paths. The legacy platform session shares action visibility among legacy controllers, so verify phone system media controls alongside Android Auto. Keep standard track commands on the existing time-skip path and keep [`RemotePressFilter`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/RemotePressFilter.kt) in that path. [Media3 controller interoperability](https://developer.android.com/media/media3/session/background-playback)

## Risks / Trade-offs

- Platform media sessions and host layouts can differ in time-label format, action order, and overflow placement. Verify the elapsed and total values and access to all applicable actions on the Desktop Head Unit and the target parked car. Record differences from the approved mockup. If the host cannot present total chapter runtime or exposes no path to an action, resolve that discrepancy before marking the MVP verified.
- Verify discovery and playable rows through the legacy media browser as well as Media3. On the Desktop Head Unit and a parked car, enter through the Omnibus app icon with the phone app closed, select a recent audiobook, and confirm Now Playing opens at its saved position. Repeat with a book already loaded.
- An instrumented controller can verify commands and metadata, while a projected host is needed to verify the rendered interface. Validate the sideloaded APK with Android Auto developer mode and unknown sources enabled. [Android Auto testing](https://developer.android.com/training/cars/testing)
