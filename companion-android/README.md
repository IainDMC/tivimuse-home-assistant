# TiviMuse Companion

Android TV notification-listener service that observes MediaSession callbacks and sends authenticated server-sent events to the existing TiviMuse Home Assistant integration. It does not read notification contents, download an EPG, connect to Cast, run ADB commands, or repeatedly query playback position.

Supports any app that publishes a standard Android media session, including Nuvio, SmartTube and potentially ABC iview. An app that omits metadata cannot supply a title/progress through this service. TiviMuse continues using its richer native programme data.

## Pairing

1. Install the APK on the same Shield as TiviMuse.
2. Open TiviMuse Companion and enable its notification access in Android settings. Android's permission covers notifications; the implementation only uses it to obtain media-session access.
3. In the existing HA TiviMuse integration options, enable Companion, leave port **42992**, and enter the pairing key shown by the companion. The existing Shield foreground entity is still used to select the displayed app. The Cast source is unused in companion mode.

Home Assistant opens a persistent authenticated LAN event stream. Playback callbacks push complete snapshots containing one entry per active media app. Keepalive comments every 20 seconds check the connection without reading media sessions. On disconnect the HA client clears playback and retries after five seconds. Changing foreground apps selects that app's snapshot or the existing app-icon fallback.

The bearer key grants access to media metadata and playback controls on this Shield. Keep it private; use only on a trusted local network. HTTP is local and unencrypted. No HA access token is stored on the Shield. Clearing companion app data generates a new pairing key.

Controls carry the package and media ID; stale requests are rejected. Seek requires a valid position within the current duration. The network server uses bounded clients, request sizes and queues. App removal/permission revocation stops its server. Android rebinds the listener after boot; force-stopping the app can require opening it again.

## Build

Use JDK 17, Gradle 8.11.1, Android SDK 35: `gradle :app:assembleRelease`. The initial personal build uses the Android debug signing key; use the same key for updates. The companion is a separate package, **app.tivimuse.companion**, and does not replace the TV app.

Hardware verification must cover play, pause, seek, app switches, stop/exit, reconnect, permission revocation and reboot. Support for individual apps is only confirmed after hardware testing.
