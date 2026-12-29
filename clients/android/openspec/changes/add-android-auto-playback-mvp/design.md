# Design

## Context

[`AudiobookPlaybackService`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/media3/AudiobookPlaybackService.kt) owns the audiobook's ExoPlayer and Media3 session. The phone controller attaches to that service through [`PlaybackServiceBridge`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/media3/PlaybackServiceBridge.kt). [`ChapterForwardingPlayer`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/media3/ChapterForwardingPlayer.kt) already publishes chapter-relative position and duration to system controllers, translates seeks back to book time, and supplies the chapter, book, author, and cover or generated artwork.

## Goals / Non-Goals

**Goals**

- Discover the sideloaded Omnibus build on Android Auto and control the audiobook already loaded on the phone.
- Show the cover thumbnail, chapter and book metadata, and chapter scrubber above the phone player's transport controls.
- Verify the same session and playback position on the phone, Desktop Head Unit, and a parked vehicle.

**Non-Goals**

- In-car catalog, search, title selection, voice requests, or resume from a cold session.
- Connect-time autoplay, car-specific sync offers, Android Automotive OS, or Google Play distribution.

## Decisions

### Approved Now Playing mockups

The mockups show a loaded chapter, a compact paused layout, a book without chapter markers, and the idle state. The car host renders all four. The mockups specify the content and control hierarchy. The host determines exact placement, chrome, and time-label formatting. The app supplies both elapsed position and total runtime. [Android playback control guidance](https://developer.android.com/design/ui/cars/guides/app-types/customize-playback-controls)

| Wide display and states | Compact display and states |
| --- | --- |
| ![Approved Now Playing mockup at wide width](mockups/now-playing.png) | ![Approved Now Playing mockup at compact width](mockups/now-playing-compact.png) |

### Expose the existing session to the projection host

Promote `AudiobookPlaybackService` to `MediaLibraryService` and build one `MediaLibrarySession` around its current player and callback. Declare the Media3 library and legacy media browser actions and add the Android Auto media descriptor to the application manifest. Preserve the app's existing explicit service connection, session activity, and foreground playback lifecycle. Use a minimal root with an empty child list for host discovery. Opening that root needs no account or library request. Media selection and search have no capability in this slice. [Media3 library service](https://developer.android.com/media/media3/session/serve-content), [Android Auto manifest setup](https://developer.android.com/training/cars/media/auto)

When Android Auto connects or disconnects, let the existing service and platform handle audio routing and lifecycle. Play and Pause use the loaded item and the existing controller path, including the pause notification to the controller. Guard the projected host's Play request when there is no loaded book so it cannot activate the wrapper's existing most-recent fallback. Keep that fallback available to its existing callers. Distinguish a loaded book undergoing recovery from an empty session so playback recovery can still run.

### Use the existing chapter timeline and transport rules

Reuse the chapter metadata and seek translation in `ChapterForwardingPlayer`. At each chapter boundary, refresh the duration, position, and title together so the host can map the thumb to the active chapter. Without a chapter span, publish the book's duration and position. The existing artwork path supplies the cover or generated plate.

Extend [`AudiobookSessionCallback`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/media3/AudiobookSessionCallback.kt) with labeled previous and next chapter actions using the vector icons from [`PlayerTransport`](../../../app/src/main/java/com/omnibus/omnibus/feature/audiobook/player/PlayerTransport.kt). Use the existing 15- and 30-second skip paths and publish the corresponding symbols alongside the chapter actions. Publish the host's standard Play/Pause toggle in the central position. Route the chapter actions to [`AudiobookController`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/AudiobookController.kt) and derive their availability from the existing [`TransportRules`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/TransportRules.kt). Refresh preferences when the chapter or book changes and reject a stale chapter action once its target becomes unavailable.

Use Media3's projected-host identification for presentation and the existing session trust checks for access. Grant the projected host the session commands it needs and publish button preferences through the supported Media3 and platform paths. The legacy platform session shares action visibility among legacy controllers, so verify phone system media controls alongside Android Auto. Keep standard track commands on the existing time-skip path and keep [`RemotePressFilter`](../../../app/src/main/java/com/omnibus/omnibus/data/audiobook/playback/RemotePressFilter.kt) in that path. [Media3 controller interoperability](https://developer.android.com/media/media3/session/background-playback)

## Risks / Trade-offs

- Platform media sessions and host layouts can differ in time-label format, action order, and overflow placement. Verify the elapsed and total values and access to all applicable actions on the Desktop Head Unit and the target parked car. Record differences from the approved mockup. If the host cannot present total chapter runtime or exposes no path to an action, resolve that discrepancy before marking the MVP verified.
- The media browser root is intentionally minimal. Test that the projected host can reach the loaded session from the Omnibus app entry with the phone already playing and with the phone paused. If a host requires a playable browse item to reach Now Playing, review that behavior before adding a browse surface.
- An instrumented controller can verify commands and metadata, while a projected host is needed to verify the rendered interface. Validate the sideloaded APK with Android Auto developer mode and unknown sources enabled. [Android Auto testing](https://developer.android.com/training/cars/testing)
