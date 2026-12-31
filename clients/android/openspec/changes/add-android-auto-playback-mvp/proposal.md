# Proposal

## Why

An Omnibus listener should be able to open the app in Android Auto, resume a recent audiobook, and control it from the car screen. The [accepted Android Auto feature spec](../../../docs/features/android-auto.md) describes a broader experience. This MVP delivers Continue Listening and basic playback controls for a sideloaded build.

## What Changes

- Make Omnibus available as an Android Auto media app with a Continue Listening list. Show the audiobook cards from Home's Continue list in the same order, with covers and the same progress. Tapping a card resumes it and opens Now Playing, including when the phone app is closed.
- Show the book cover thumbnail, book and author, and current chapter. The scrubber represents the chapter, shows elapsed playback over total chapter runtime, and seeks within that chapter. For books without chapter markers, the scrubber represents the whole audiobook.
- Place transport controls below the scrubber in the phone player's order: Previous chapter, Back 15 seconds, Play or Pause, Forward 30 seconds, and Next chapter. Reuse the phone player's iconography for app-provided controls. Android Auto renders the screen and can move chapter actions into its overflow menu.
- Keep the car and phone on the same playback session. Time skips can cross chapter boundaries, chapter actions follow the phone player's rules, and playback changes appear on both surfaces. For books without chapter markers, the chapter controls are hidden.
- Defer browsing the full library, search, connect-time autoplay, voice requests, and car-specific progress sync behavior.
- Verify the sideloaded build with Android Auto's Desktop Head Unit and a parked car using Android Auto's developer setting for unknown sources.

## Capabilities

### New Capabilities

- `android-auto-playback` covers Android Auto discovery, Continue Listening, and shared Now Playing controls.

### Modified Capabilities

## Impact

The existing Media3 service exposes Home's recent progress feed and the shared audiobook session. This uses the Android client's existing Media3 dependency and server APIs.
