# Moguri for Android

Steer your [Moguri](https://github.com/moguri-dev/moguri) sessions from an Android phone.

The app is a thin native shell around the [Moguri mobile client](https://github.com/moguri-dev/moguri-mobile-client). It loads the client from **your own computer's phone gateway**, reached privately over [Tailscale Serve](https://tailscale.com/docs/features/tailscale-serve), so:

- the client always matches the protocol version of the Moguri you run (the gateway refuses to pair when they differ);
- the gateway's same-origin check passes, because the client comes from the gateway itself;
- the app never holds the main service token, only the paired device token the client stores.

> **Status: alpha.** Everything the mobile client does works here, plus Android notifications. It is built and tested in CI; try it against your own Moguri before relying on it.

## What it does

- **Updates itself** from its GitHub releases, unless [Obtainium](#updates-with-obtainium) installed it. It downloads a newer version by itself on networks without a data charge, checks it, and then asks you to install it. See [Updates](#updates).
- When you open the app and no VPN is up, it offers to connect Tailscale: it asks the Tailscale app to connect and opens it if that does not work. If Tailscale is not installed, it offers to get it. Signing in and Android's VPN permission stay in the Tailscale app.
- **Pairing by QR code:** on first run, and under **Add a computer**, tap **Scan QR code** and point the camera at the code Moguri shows. You type nothing: tap **Pair** on the next screen. You can also enter your computer's tailnet address (for example `my-mac.example.ts.net`) and type the code.
- **Several computers**, such as home and work: each with its own pairing and notifications. See [Several computers](#several-computers).
- Shows the mobile client full screen: Inbox, sessions with search, filters and sorting, chat, Stop, questions, one-off approvals, and the session panes (terminal, agent commands, changes, files, plan, pull request and more). See the client's [threat model](https://github.com/moguri-dev/moguri-mobile-client/blob/main/docs/threat-model.md) for what a paired phone can and cannot do.
- **Notifications** when a session needs your input or approval, finished, failed or stopped. Turn on **Phone notifications** in Moguri on your computer, then tap **Turn on notifications** in the app. Tapping one opens its session. Nothing stays in the notification shade in between: see [Notifications](#notifications) for when they arrive.
- **Attachments:** the client's **Photo** and **File** buttons open the phone's own file picker, so you can add pictures and files to a message as on the desktop. The app asks for no storage permission: it only gets the files you pick. The camera permission is only for scanning the pairing QR code, and Android asks for it when you tap **Scan QR code**. To send a new photo, take it with your camera app first and then pick it.
- **Terminal and agent commands** from the client: open a session's terminal, run commands and read their output, once **Phone terminals** is on in Moguri on your computer.
- Opens `https://*.ts.net` links, such as `https://my-mac.example.ts.net/#pair=ABCD-2345`, and pre-fills the pairing code. A link to a computer you added opens that computer; any other address asks you to confirm before it is added. A QR code you scan inside the app needs no second confirmation.
- Checks that Moguri itself answers before it opens a page. When Moguri is closed or removed and another app answers at the same address, the app says so and opens nothing.
- **Open on Mac** opens Moguri on your Mac when it was closed, then connects. Shown only when the [Open on Mac](https://github.com/synctune-io/open-on-mac) helper runs on that Mac and allows your Tailscale login.
- Links to other sites open in your browser. Certificate errors are always refused.
- Long-press the app icon, then **Computers**, to switch, add, rename or remove one.
- **About**, at the bottom of **Computers**: the app's version and build, your Android and WebView versions, and what the app knows about the open computer. **Copy details** puts it all on the clipboard for a bug report. Updates are there too. See [About](#about).
- Nothing is backed up or transferred to a new phone: pair again after a reinstall.

Requires Android 11 (API 30) or newer and the [Tailscale app](https://tailscale.com/download/android) signed in to the same tailnet as your computer.

## Notifications

A WebView has no Web Push, and this app uses no push service at all: the phone only ever talks to your own computer, over your tailnet. It also shows no permanent "connected" notification. Android only lets an app hold a connection in the background while it shows one, so the app does this instead:

| When | How notifications arrive |
| --- | --- |
| Moguri is on screen | At once, over a connection to each computer that has notifications on. |
| Moguri is closed or in the background | The phone asks each computer what it missed: about 1, 3 and 8 minutes after you leave the app, then about every 10 to 15 minutes. |
| The phone lies still for a long time (Doze), battery saver is on, or you have not opened Moguri for days | Android holds the checks back. A notification can be an hour or more late, and for an app you no longer use Android allows about one check a day. |
| You force-stopped Moguri, or restricted its background use in Android settings | Nothing arrives until you open Moguri again. |

Android picks the exact moment of each check, so the times above are typical, not promised. Opening the app always brings everything in at once. Setting the app's battery use to **Unrestricted** in Android's app settings can make the checks more timely. The app tells you the same when you turn notifications on. [docs/notifications.md](docs/notifications.md) explains the design and the Android rules behind it.

**What one shows.** By default a fixed sentence, such as "A session finished.". When **Include session title and message preview in OS banners** is on in the notification settings of Moguri on your computer, the title is the session's name and the text is the start of the response. They come straight from your computer over your tailnet. On a locked screen that hides sensitive content, Android shows the fixed sentence instead.

**What is not lost.** The app remembers the last event it handled. Each check, and each time you open the app, it asks your computer for what it missed: at most 50 notifications, none older than a day. One that was answered or read elsewhere disappears from the phone at the next check. The same event is never shown twice as two notifications.

**When a computer is away.** A check that cannot reach your computer or tailnet just waits for the next one. While the app is on screen it tries again by itself, waiting up to five minutes between tries, and at once when the network is back.

**When a computer refuses the phone**, for example after you unpaired it, you get one ordinary notification saying so. Opening that computer in the app reconnects it or shows why it cannot.

**Updates of the app** have their own "App updates" channel, so you can turn them off without losing the others. See [Updates](#updates).

To ask your computer the app stores the paired device token in its private storage, which is not backed up. Turning notifications off in the client deletes it and stops the checks.

Coming from 0.3.0 or older, the "Moguri notifications" entry and its "Connection" channel disappear the first time the new version runs. Your settings for the "Sessions" channel stay.

## Several computers

Tap the computer's name at the top of the client, or long-press the app icon and pick **Computers**. Each computer has its own:

- address and name. The name is only on this phone; without one the app uses the first part of the address;
- pairing. Pair the phone once in Moguri on each computer;
- storage. Every computer is a different `https` origin, so the WebView keeps its token, cache and service worker apart from the others. Two gateways on one computer need different ports;
- notifications. With more than one computer, each notification carries the computer's name, and tapping it opens that computer.

The phone has to reach all of them over the tailnet it is signed in to at that moment. For computers in different tailnets, share one into the other tailnet or switch accounts in the Tailscale app: while you are in one tailnet, notifications from the other wait.

**Remove** deletes the computer's token, last chats, cache and notifications from the phone, also while that computer is off. It cannot tell the computer: click **Unpair** there too.

Coming from a version with one address, that address is already in the list and stays paired.

## About

Open **Computers** (tap the computer's name at the top of the client, or long-press the app icon) and tap **About**. It shows:

- the app: version name and version code, build type, package name, and the `MoguriAndroid/<version>` token it adds to its user agent;
- the phone: Android version and API level, model, and the WebView package and version, which is what actually runs the client;
- the open computer: its name and address, the phone gateway protocol version its client last reported, and whether its notifications are on, with the time and result of the last contact.

**Copy details** copies all of it as plain text. It contains your computer's tailnet address and name but never a token or pairing code. Read it before you paste it somewhere public.

Below that are the app's own [updates](#updates): their status, **Automatic updates** and **Check now**.

What the client itself can read from the app is in [docs/web-client-contract.md](docs/web-client-contract.md).

## Setup

1. In Moguri on your computer: **Settings → Integrations → Phone**. Turn the gateway on and add your Tailscale login.
2. Run the `tailscale serve` command Moguri shows (Moguri never runs it for you and never uses Funnel).
3. Install the APK (see below) and open Moguri on the phone.
4. In Moguri on your computer, click **Pair a phone**. On the phone, tap **Scan QR code**, scan the code and tap **Pair**. Without a camera, enter the tailnet address, tap **Connect** and type the code.

### Getting the APK

- **[Obtainium](#updates-with-obtainium):** installs the release and keeps it up to date.
- **Release builds:** signed APKs are attached to [GitHub releases](https://github.com/moguri-dev/moguri-android/releases) with a `SHA256SUMS` file.
- **Development builds:** every CI run uploads a debug APK as the `moguri-debug-apk` artifact.

Sideloading needs "Install unknown apps" allowed for the app you open the APK with.

### Updates

The app looks for a newer release when you open it (not again within an hour of the last check) and about twice a day in the background.

- **Download:** by itself only on a network without a data charge, such as Wi-Fi. On other networks the app only tells you when you open it, and downloads when you tap **Update** or **Check now**. The background check waits for such a network and for enough battery.
- **Checks:** the APK must match the release checksum, be this app, have a higher version code and be signed with the same key as the installed app. Anything else is deleted.
- **Install:** a dialog in the app, at most once a day per version, or one notification per version when the app is closed. Tapping the notification opens the app and starts the install. Android always asks you to confirm. The first time you also have to allow Moguri to install apps: the app opens that Android page, and goes on when you come back.
- **Turn it off:** **Computers**, **About**, **Automatic updates**. **Check now** keeps working.

The notification needs Android's notification permission, which the app asks for once when a computer first opens, and again when you turn session notifications on. Without it the dialog and About still show the update. The APK stays in the app's private cache until it is installed. Development builds never update themselves.

### Updates with Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) installs and updates apps from their release pages.

1. On the phone, open [Add Moguri to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/moguri-dev/moguri-android), or paste `https://github.com/moguri-dev/moguri-android` under **Add App** in Obtainium.
2. Leave every setting at its default. Each release has one APK, so no filter is needed, and releases are never pre-releases.

Updates keep your pairings, because every release is signed with the same key. That also means you can switch to Obtainium with the app already installed.

Moguri asks Android which app installed it, and does not check, download or offer updates itself when that was Obtainium. If you installed the first APK by hand, Moguri keeps offering updates until Obtainium has installed one. It also keeps offering them when Obtainium is set to install under another app's name.

## Development

Needs JDK 17 or newer (CI uses 21) and the Android SDK (Android Studio, or `ANDROID_HOME` pointing to the command-line tools). Gradle comes from the wrapper.

| Command | What it does |
| --- | --- |
| `./gradlew :app:testDebugUnitTest` | Unit tests |
| `./gradlew :app:lintDebug` | Android lint |
| `./gradlew :app:assembleDebug` | Debug APK in `app/build/outputs/apk/debug/` |
| `./gradlew :app:installDebug` | Install on a connected device or emulator |
| `./gradlew :app:assembleRelease` | Release APK, signed when there is a key in `~/.signing` ([Sign your own build](#sign-your-own-build)) |

Layout:

- `app/src/main/kotlin/dev/moguri/android/MainActivity.kt`: the WebView, navigation rules, error screen, and the file picker for the page's file inputs. `FileChooser.kt`: the picker's rules (unit tested).
- `NotificationSync.kt`: when to hold connections and when to check ([docs/notifications.md](docs/notifications.md)). `BackgroundChecks.kt`: the alarm and the jobs Android runs the checks with. `CheckRules.kt`: their timing and rules (unit tested). `Notifier.kt`: the Android notifications. `GatewayConnection.kt`: one computer's connection, its position and its retries. `NotificationBridge.kt`: `window.MoguriAndroid`, the calls the client makes ([docs/web-client-contract.md](docs/web-client-contract.md)). `PhoneNotices.kt`: the socket's wire format (unit tested). `NotificationStore.kt`: what each connection needs. `BootReceiver.kt`: schedules the checks again after boot or an update. `MoguriApp.kt`: knows whether the app is on screen.
- `AboutActivity.kt`: the About screen, with the update settings. `AppInfo.kt`: its content and the user agent token (unit tested).
- `ComputersActivity.kt`: the list of computers. `SetupActivity.kt`: adding one. `ScanActivity.kt`: the camera screen. `Qr.kt`: reading a QR code (unit tested). `Computers.kt`: the list's stored form and names (unit tested). `ComputerStore.kt`: where it is kept. `SiteEraser.kt`: deletes a removed computer's WebView data. `GatewayUrl.kt`: address parsing and origin checks (unit tested).
- `AppUpdater.kt`: finds, downloads, verifies and installs updates. `UpdateJobService.kt`: the background check. `UpdatePrompt.kt` and `UpdateNotice.kt`: the dialog and the notification. `UpdateReceiver.kt`: Android's answer to an install. `AppUpdate.kt`: reading and verifying a release, and when to check and offer (unit tested).

### Sign your own build

The APKs in the releases here are signed, and Android only installs an update signed with the same key. To build a
release APK yourself or publish a fork, create your own key with the script:

```bash
scripts/create-signing-key.sh --local   # a key on this computer, for builds of your own
scripts/create-signing-key.sh           # in a clone of your fork: also stores it for the fork's releases
```

The key goes to `~/.signing`, where `./gradlew :app:assembleRelease` finds it. Uninstall the app from the releases here before you
install your own build. More in [the signing key](docs/releasing.md#the-signing-key).

## Releasing

See [docs/releasing.md](docs/releasing.md).

## License

MIT, see [LICENSE.md](LICENSE.md).
