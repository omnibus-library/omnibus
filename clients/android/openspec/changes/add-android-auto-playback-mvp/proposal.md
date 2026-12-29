# Proposal

## Why

An Omnibus listener who starts an audiobook on their phone should be able to control it from the car screen. The [accepted Android Auto feature spec](../../../docs/features/android-auto.md) describes a broader experience. This MVP delivers its basic playback controls first for a sideloaded build.

## What Changes

- Make Omnibus available as an Android Auto media app. Open an audiobook on the phone before driving and use Android Auto's Now Playing screen for the loaded book, including when playback is paused.
- Show the book cover thumbnail, book and author, and current chapter. The scrubber represents the chapter, shows elapsed playback over total chapter runtime, and seeks within that chapter. For books without chapter markers, the scrubber represents the whole audiobook.
- Place transport controls below the scrubber in the phone player's order: Previous chapter, Back 15 seconds, Play or Pause, Forward 30 seconds, and Next chapter. Reuse the phone player's iconography for app-provided controls. Android Auto renders the screen and can move chapter actions into its overflow menu.
- Keep the car and phone on the same playback session. Time skips can cross chapter boundaries, chapter actions follow the phone player's rules, and playback changes appear on both surfaces. For books without chapter markers, the chapter controls are hidden.
- Keep this slice to the loaded audiobook. Defer in-car browsing and selection, cold resumption and connect-time autoplay, voice requests, and car-specific progress sync behavior.
- Verify the sideloaded build with Android Auto's Desktop Head Unit and a parked car using Android Auto's developer setting for unknown sources.

## Capabilities

### New Capabilities

- `android-auto-playback` covers Android Auto discovery, Now Playing, and transport controls for the audiobook loaded on the phone.

### Modified Capabilities

## Impact

The Android manifest and existing Media3 playback service and session callback provide the integration. The car receives the existing session's metadata and controls. This uses the Android client's existing Media3 dependency and server APIs.
