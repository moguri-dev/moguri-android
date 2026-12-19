# Moguri for Android

Steer your [Moguri](https://github.com/moguri-dev/moguri) sessions from an Android phone.

The app is a thin native shell around the [Moguri mobile client](https://github.com/moguri-dev/moguri-mobile-client). It loads the client from **your own computer's phone gateway**, reached privately over [Tailscale Serve](https://tailscale.com/docs/features/tailscale-serve), so:

- the client always matches the protocol version of the Moguri you run (the gateway refuses to pair when they differ);
- the gateway's same-origin check passes, because the client comes from the gateway itself;
- the app never holds the main service token, only the paired device token the client stores.

> **Status: alpha.** Everything the mobile client does works here, plus Android notifications. It is built and tested in CI; try it against your own Moguri before relying on it.

## What it does

- Checks GitHub once a day for a newer release of the app and offers to install it, unless [Obtainium](#updates-with-obtainium) installed it. The download is checked against the release checksum, and Android only accepts it when it is signed with the same key. Nothing is downloaded before you agree. The download goes straight into Android's installer, never into your Downloads folder, and Android deletes it once the update is installed or cancelled.
- When you open the app and no VPN is up, it offers to connect Tailscale: it asks the Tailscale app to connect and opens it if that does not work. If Tailscale is not installed, it offers to get it. Signing in and Android's VPN permission stay in the Tailscale app.
- First run asks for your computer's tailnet address (for example `my-mac.example.ts.net`) and remembers it.
- **Several computers**, such as home and work: each with its own pairing and notifications. See [Several computers](#several-computers).
- Shows the mobile client full screen: Inbox, sessions with search, filters and sorting, chat, Stop, questions, one-off approvals, and the session panes (terminal, agent commands, changes, files, plan, pull request and more). See the client's [threat model](https://github.com/moguri-dev/moguri-mobile-client/blob/main/docs/threat-model.md) for what a paired phone can and cannot do.
- **Notifications** when a session needs your input or approval, finished, failed or stopped. Turn on **Phone notifications** in Moguri on your computer, then tap **Turn on notifications** in the app. Tapping one opens its session.
- **Terminal and agent commands** from the client: open a session's terminal, run commands and read their output, once **Phone terminals** is on in Moguri on your computer.
- Opens `https://*.ts.net` links, such as `https://my-mac.example.ts.net/#pair=ABCD-2345`, and pre-fills the pairing code. A link to a computer you added opens that computer; any other address asks you to confirm before it is added.
- Links to other sites open in your browser. Certificate errors are always refused.
- Long-press the app icon, then **Computers**, to switch, add, rename or remove one.
- Nothing is backed up or transferred to a new phone: pair again after a reinstall.

Requires Android 11 (API 30) or newer and the [Tailscale app](https://tailscale.com/download/android) signed in to the same tailnet as your computer.

## Notifications

A WebView has no Web Push, and this app uses no push service at all. While notifications are on, the app keeps one connection to your computer's gateway over your tailnet and Android shows an ongoing "Moguri notifications" entry for it (you can hide that channel in Android settings; the session notifications are a separate channel).

**What one shows.** By default a fixed sentence, such as "A session finished.". When **Include session title and message preview in OS banners** is on in the notification settings of Moguri on your computer, the title is the session's name and the text is the start of the response. They come straight from your computer over your tailnet. On a locked screen that hides sensitive content, Android shows the fixed sentence instead.

**What is not lost.** The app remembers the last event it handled. After a reconnect, a restart of the phone or an app update it asks your computer for what it missed: at most 50 notifications, none older than a day. One that was answered or read elsewhere disappears from the phone. The same event is never shown twice as two notifications.

**Reconnecting.** The app tries again by itself when your computer or tailnet was away, waiting up to five minutes between tries, and at once when the network is back. Android lets a sleeping phone do this only now and then, so a notification can be some minutes late. If you force-stop the app, Android keeps everything in it off until you open it again.

To hold a connection the app stores the paired device token in its private storage, which is not backed up. Turning notifications off in the client deletes it and stops the connection.

## Several computers

Tap the computer's name at the top of the client, or long-press the app icon and pick **Computers**. Each computer has its own:

- address and name. The name is only on this phone; without one the app uses the first part of the address;
- pairing. Pair the phone once in Moguri on each computer;
- storage. Every computer is a different `https` origin, so the WebView keeps its token, cache and service worker apart from the others. Two gateways on one computer need different ports;
- notification connection. With more than one computer, each notification carries the computer's name, and tapping it opens that computer.

The phone has to reach all of them over the tailnet it is signed in to at that moment. For computers in different tailnets, share one into the other tailnet or switch accounts in the Tailscale app: while you are in one tailnet, notifications from the other wait.

**Remove** deletes the computer's token, cache and notifications from the phone, also while that computer is off. It cannot tell the computer: click **Unpair** there too.

Coming from a version with one address, that address is already in the list and stays paired.

## Setup

1. In Moguri on your computer: **Settings → Integrations → Phone**. Turn the gateway on and add your Tailscale login.
2. Run the `tailscale serve` command Moguri shows (Moguri never runs it for you and never uses Funnel).
3. Install the APK (see below), open Moguri, enter the tailnet address and tap **Connect**.
4. In Moguri on your computer, click **Pair a phone** and type the code on the phone.

### Getting the APK

- **[Obtainium](#updates-with-obtainium):** installs the release and keeps it up to date.
- **Release builds:** signed APKs are attached to [GitHub releases](https://github.com/moguri-dev/moguri-android/releases) with a `SHA256SUMS` file.
- **Development builds:** every CI run uploads a debug APK as the `moguri-debug-apk` artifact.

Sideloading needs "Install unknown apps" allowed for the app you open the APK with.

### Updates with Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) installs and updates apps from their release pages.

1. On the phone, open [Add Moguri to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/moguri-dev/moguri-android), or paste `https://github.com/moguri-dev/moguri-android` under **Add App** in Obtainium.
2. Leave every setting at its default. Each release has one APK, so no filter is needed, and releases are never pre-releases.

Updates keep your pairings, because every release is signed with the same key. That also means you can switch to Obtainium with the app already installed.

Moguri asks Android which app installed it, and does not offer updates itself when that was Obtainium. If you installed the first APK by hand, Moguri keeps offering updates until Obtainium has installed one. It also keeps offering them when Obtainium is set to install under another app's name.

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
- `NotificationService.kt`: the foreground service and the notifications. `GatewayConnection.kt`: one computer's connection, its position and its retries. `NotificationBridge.kt`: `window.MoguriAndroid`, the calls the client makes. `PhoneNotices.kt`: the socket's wire format (unit tested). `NotificationStore.kt`: what each connection needs. `BootReceiver.kt`: restart after boot.
- `ComputersActivity.kt`: the list of computers. `SetupActivity.kt`: adding one. `Computers.kt`: the list's stored form and names (unit tested). `ComputerStore.kt`: where it is kept. `SiteEraser.kt`: deletes a removed computer's WebView data. `GatewayUrl.kt`: address parsing and origin checks (unit tested).
- `AppUpdater.kt` and `UpdateReceiver.kt`: the update prompt and install. `AppUpdate.kt`: reading the release (unit tested).

## Releasing

See [docs/releasing.md](docs/releasing.md).

## License

MIT, see [LICENSE.md](LICENSE.md).
