# Moguri for Android

Steer your [Moguri](https://github.com/moguri-dev/moguri) sessions from an Android phone.

The app is a thin native shell around the [Moguri mobile client](https://github.com/moguri-dev/moguri-mobile-client). It loads the client from **your own computer's phone gateway**, reached privately over [Tailscale Serve](https://tailscale.com/docs/features/tailscale-serve), so:

- the client always matches the protocol version of the Moguri you run (the gateway refuses to pair when they differ);
- the gateway's same-origin check passes, because the client comes from the gateway itself;
- the app never holds the main service token, only the paired device token the client stores.

> **Status: alpha.** Everything the mobile client does works here, plus Android notifications. It is built and tested in CI; try it against your own Moguri before relying on it.

## What it does

- Checks GitHub once a day for a newer release of the app and offers to install it. The download is checked against the release checksum, and Android only accepts it when it is signed with the same key. Nothing is downloaded before you agree. The download goes straight into Android's installer, never into your Downloads folder, and Android deletes it once the update is installed or cancelled.
- When you open the app and no VPN is up, it offers to connect Tailscale: it asks the Tailscale app to connect and opens it if that does not work. If Tailscale is not installed, it offers to get it. Signing in and Android's VPN permission stay in the Tailscale app.
- First run asks for your computer's tailnet address (for example `my-mac.example.ts.net`) and remembers it.
- Shows the mobile client full screen: Inbox, sessions, chat, Stop, questions and one-off approvals. See the client's [threat model](https://github.com/moguri-dev/moguri-mobile-client/blob/main/docs/threat-model.md) for what a paired phone can and cannot do.
- **Notifications** when a session needs your input, finished or failed. Turn on **Phone notifications** in Moguri on your computer, then tap **Turn on notifications** in the app. Tapping one opens its session.
- **Terminal and agent commands** from the client: open a session's terminal, run commands and read their output, once **Phone terminals** is on in Moguri on your computer.
- Opens `https://*.ts.net` links, such as `https://my-mac.example.ts.net/#pair=ABCD-2345`, and pre-fills the pairing code. A link to a different computer always asks you to confirm before switching.
- Links to other sites open in your browser. Certificate errors are always refused.
- Long-press the app icon, then **Change address**, to point it at another computer.
- Nothing is backed up or transferred to a new phone: pair again after a reinstall.

Requires Android 11 (API 30) or newer and the [Tailscale app](https://tailscale.com/download/android) signed in to the same tailnet as your computer.

## Notifications

A WebView has no Web Push, and this app uses no push service at all. While notifications are on, the app keeps one connection to your computer's gateway over your tailnet and Android shows an ongoing "Moguri notifications" entry for it (you can hide that channel in Android settings; the session notifications are a separate channel). Each message from the gateway says only that a session needs input, finished or failed, with the session's ID: never a title, a prompt, a path or output. The app shows a fixed sentence.

To hold that connection the app stores the paired device token in its private storage, which is not backed up. Turning notifications off in the client deletes it and stops the connection. The connection comes back after a restart of the phone, and reconnects by itself when your computer or tailnet was away (waiting up to five minutes between tries).

## Setup

1. In Moguri on your computer: **Settings → Integrations → Phone**. Turn the gateway on and add your Tailscale login.
2. Run the `tailscale serve` command Moguri shows (Moguri never runs it for you and never uses Funnel).
3. Install the APK (see below), open Moguri, enter the tailnet address and tap **Connect**.
4. In Moguri on your computer, click **Pair a phone** and type the code on the phone.

### Getting the APK

- **Release builds:** signed APKs are attached to [GitHub releases](https://github.com/moguri-dev/moguri-android/releases) with a `SHA256SUMS` file.
- **Development builds:** every CI run uploads a debug APK as the `moguri-debug-apk` artifact.

Sideloading needs "Install unknown apps" allowed for the app you open the APK with.

## Development

Needs JDK 17 or newer (CI uses 21) and the Android SDK (Android Studio, or `ANDROID_HOME` pointing to the command-line tools). Gradle comes from the wrapper.

| Command | What it does |
| --- | --- |
| `./gradlew :app:testDebugUnitTest` | Unit tests |
| `./gradlew :app:lintDebug` | Android lint |
| `./gradlew :app:assembleDebug` | Debug APK in `app/build/outputs/apk/debug/` |
| `./gradlew :app:installDebug` | Install on a connected device or emulator |
| `./gradlew :app:assembleRelease` | Release APK, signed only when the signing variables are set ([docs/releasing.md](docs/releasing.md)) |

Layout:

- `app/src/main/kotlin/dev/moguri/android/MainActivity.kt`: the WebView, navigation rules, error screen.
- `NotificationService.kt`: the foreground connection and the notifications. `NotificationBridge.kt`: `window.MoguriAndroid`, the three calls the client's notification switch makes. `PhoneNotices.kt`: the socket's wire format (unit tested). `NotificationStore.kt`: what the connection needs. `BootReceiver.kt`: restart after boot.
- `SetupActivity.kt`: the address screen. `GatewayUrl.kt`: address parsing and origin checks (unit tested). `GatewayStore.kt`: the remembered origin.

## Releasing

See [docs/releasing.md](docs/releasing.md).

## License

MIT, see [LICENSE.md](LICENSE.md).
