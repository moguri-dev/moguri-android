# Moguri for Android

Steer your [Moguri](https://github.com/moguri-dev/moguri) sessions from an Android phone.

The app is a thin native shell around the [Moguri mobile client](https://github.com/moguri-dev/moguri-mobile-client). It loads the client from **your own computer's phone gateway**, reached privately over [Tailscale Serve](https://tailscale.com/docs/features/tailscale-serve), so:

- the client always matches the protocol version of the Moguri you run (the gateway refuses to pair when they differ);
- the gateway's same-origin check passes, because the client comes from the gateway itself;
- the app never holds the main service token, only the paired device token the client stores.

> **Status: skeleton.** It builds, installs and loads the gateway, but has not been tried end to end against a real Moguri on a real tailnet yet. There are no push notifications yet.

## What it does

- First run asks for your computer's tailnet address (for example `my-mac.example.ts.net`) and remembers it.
- Shows the mobile client full screen: Inbox, sessions, chat, Stop, questions and one-off approvals. See the client's [threat model](https://github.com/moguri-dev/moguri-mobile-client/blob/main/docs/threat-model.md) for what a paired phone can and cannot do.
- Opens `https://*.ts.net` links, such as `https://my-mac.example.ts.net/#pair=ABCD-2345`, and pre-fills the pairing code. A link to a different computer always asks you to confirm before switching.
- Links to other sites open in your browser. Certificate errors are always refused.
- Long-press the app icon, then **Change address**, to point it at another computer.
- Nothing is backed up or transferred to a new phone: pair again after a reinstall.

Requires Android 11 (API 30) or newer and the [Tailscale app](https://tailscale.com/download/android) signed in to the same tailnet as your computer.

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
- `SetupActivity.kt`: the address screen. `GatewayUrl.kt`: address parsing and origin checks (unit tested). `GatewayStore.kt`: the remembered origin.

## Releasing

See [docs/releasing.md](docs/releasing.md).

## License

MIT, see [LICENSE.md](LICENSE.md).
