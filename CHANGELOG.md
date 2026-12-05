## 0.6.0

- Optional event-driven TiviMuse Companion source for Android media sessions, without Cast or repeated media polling.
- Supports native apps with MediaSession metadata, authenticated playback controls, multiple retained sessions and foreground selection.
- Clears metadata on disconnect, carries duration/position timestamps, and proxies authenticated bitmap artwork.
- Includes standalone companion source, pairing instructions and the personal-install APK.

## 0.5.6

- Keep the previous channel's programme information and ready logo during a channel change, then promote the next channel's metadata and artwork together.
- Reserve the stacked TiviMuse app icon for foreground idle state; never substitute it for a playing channel's missing or loading logo.
- Keep clearing stale channel data on app switches and disconnection, with bounded handling of failed new-logo downloads.

## 0.5.5

- Correct the idle TiviMuse app icon to the transparent stacked tv/tivimuse wordmark.
- Change the artwork identity so Home Assistant and Remote 3 refresh cached images.

## 0.5.4

- Show the bundled blue TiviMuse app icon when TiviMuse is foreground but no channel is playing.
- Keep channel logos during playback and preserve app/Shield fallbacks when switching apps or disconnecting.
- Serve the fallback locally through Home Assistant's image proxy, with no extra guide download.

# Changelog

## 0.5.3

- Restore original foreground app-icon replacement, including launcher and other app mappings. Use the configured fallback (NVIDIA Shield on this installation) when no app icon exists, instead of an empty URL ignored by older Remote 3 drivers.

## 0.5.2

- Clear artwork when a media app closes, including configured fallback/launcher logos, off/unavailable foreground states and a disconnected TiviMuse session.

## 0.5.1

- Give wide channel logos 20% more horizontal room while preserving the selected height limit, aspect ratio and safe margins. Tall logos retain their existing size.

## 0.5.0

- Show TiviMuse programme progress in the Remote 3 display in live and timeshift modes, using the programme start/end times instead of buffer size. Translate programme-bar seeks into available buffer coordinates. The native HA player retains its buffer controls.
- Restore the original 640-pixel Remote 3 poster compositor, title lookup, cached artwork, app-name mappings and per-app artwork ordering. Source images and app logos are no longer resized or blurred as posters.
- Clear title, channel, artwork and progress explicitly on app changes, including idle/unavailable foreground states, so the remote does not retain the previous TV guide.
- Load and retry TiviMuse logos before publishing their image URLs, preventing first-fetch failures from leaving Remote 3 with a cached missing logo.

## 0.4.2

- Correct native Cast metadata matching: a generic `AndroidNativeApp` ID no longer masks a recognized Nuvio or SmartTube app name. This was reproduced on the live source while Nuvio supplied Colony metadata. Known conflicting app identities remain rejected.

## 0.4.1

- Accept generic selected media sources without an Android app ID, matching the original Remote 3 display behaviour. The separate foreground-app entity still identifies Nuvio and SmartTube. Explicit conflicting app IDs are rejected.
- Document the native-player sound-mode setting required to avoid circular input when using Unfolded Circle playback metadata.

## 0.4.0

- Restore Remote 3-style device-page switches, artwork selectors, sizing sliders, maintenance buttons and status sensors. Version 0.3.0 omitted these configuration platforms.
- Apply display options live without interrupting the native connection; preserve them when changing connection/source options.
- Restore Shield power, volume, mute and volume-step forwarding during TiviMuse playback.
- Add channel-logo size, shape and automatic/black/white/transparent background rendering.
- Document the separate Remote 3 activity/entity selection step: the new Home Assistant entity does not automatically replace the old TV Room source on the remote.

## 0.3.0

- Add an optional single Remote 3 display for TiviMuse, Nuvio and SmartTube, with foreground-app switching and app-specific controls.
- Keep the combined display available for Nuvio/SmartTube while TiviMuse is closed.
- Preserve optional TMDB posters, source artwork, app logos, fitted posters and blurred backgrounds for Nuvio/SmartTube. TiviMuse uses only its own programme data and logos.
- Suggest compatible settings from one existing legacy display entry privately, without importing guide feeds or observer configuration.
- Reject stale cross-app metadata and artwork when foreground/source updates arrive out of order.
- Keep existing native media-player identities, pairing and automations intact.

## 0.2.0

- Include Remote 3 display support in the existing TiviMuse media player: programme title, channel subtitle and playlist metadata.
- Use TiviMuse programme updates and EPG logos directly, without a separate guide download, webhook or observer.
- Preserve existing entity IDs, pairing settings, controls and stable channel selection.
- Clear inactive display metadata, retain paused/buffering information and restore it after reconnecting.
- Cache fitted logos briefly and reject artwork responses for a channel that is no longer playing.
- Return a proper not-found response for missing or corrupt artwork through the Home Assistant proxy.

Validation covers programme changes on the same channel, artwork fitting/caching and channel-change races, inactive/reconnected state, controls and the real Home Assistant image proxy. Remote hardware verification remains a separate step.
