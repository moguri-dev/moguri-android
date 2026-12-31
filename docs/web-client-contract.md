# What the web client can rely on

The app shows the [Moguri mobile client](https://github.com/moguri-dev/moguri-mobile-client) in a WebView. The client is built and versioned separately and is served by the computer's phone gateway, so one version of the app meets many versions of the client. This page is the contract between the two. Changing anything listed here needs a matching change in the client.

## User agent token

The app appends one product token to the WebView's own user agent:

```
<WebView user agent> MoguriAndroid/<versionName>
```

- `<versionName>` is the app's version name, `X.Y.Z`, the same as `moguriVersion` in `gradle.properties` and as the release tag without its `v`.
- The token is the last one in the string, separated by one space. Match it with `/\bMoguriAndroid\/(\d+\.\d+\.\d+)\b/`.
- It is there from the first request of every page the app loads, so the client can tell that it runs in the app, and in which version, before any script of the app is reachable.
- The app sends the bare token, `MoguriAndroid/<versionName>`, as the whole user agent of its own update check against GitHub.

The token is built in one place, `AppInfo.userAgent`, and `AppInfoTest` pins its form.

## `window.MoguriAndroid`

Present only on pages of the gateway the WebView was opened for; every other origin is refused before it loads. All methods are synchronous. Check that a method exists before calling it: older versions of the app do not have the newer ones.

| Method | Since | What it does |
| --- | --- | --- |
| `notificationsEnabled(): boolean` | 0.2.0 | Whether this computer's notifications are on in the app. |
| `enableNotifications(origin, token, profileId, protocolVersion): void` | 0.2.0 | Hands the app what it needs to fetch this computer's notifications. Ignored unless `origin` is the page's own gateway origin, the computer is still in the app's list, `token` is 32 to 256 characters, `profileId` is 1 to 256 characters and `protocolVersion` is a positive integer. Call it again on every load while notifications are on, so the app always has the current token and protocol version. The app also remembers `protocolVersion` for its About screen. |
| `disableNotifications(): void` | 0.2.0 | Deletes what `enableNotifications` stored for this computer and stops its notifications. |
| `computerName(): string` | 0.3.0 | The name this phone uses for the page's computer, or `""`. |
| `openComputers(): void` | 0.3.0 | Opens the app's list of computers. |
| `appInfo(): string` | 0.4.0 | A JSON object describing the app, see below. It also says whether file inputs open a picker. |
| `reportProtocolVersion(protocolVersion: number): void` | 0.4.0 | Tells the app which phone gateway protocol version the client speaks, so About can show it even when notifications are off. Ignored unless it is an integer from 1 to 1000000. Stored for the page's own computer only. Optional. |
| `openAbout(): void` | 0.4.0 | Opens the app's About screen. |

### `appInfo()`

```json
{
  "versionName": "0.3.0",
  "versionCode": 3000,
  "buildType": "release",
  "packageName": "dev.moguri.android",
  "androidRelease": "17",
  "sdkInt": 37,
  "webView": "com.google.android.webview 150.0.0.0",
  "backgroundCheckMinutes": 10,
  "fileChooser": true
}
```

- `versionCode` is `X * 1000000 + Y * 1000 + Z`.
- `buildType` is `release` or `debug`.
- `webView` is the WebView package and its version, or `null` when Android does not say.
- `backgroundCheckMinutes` is how often the app asks the computer for missed notifications while it is not on screen, at best. Use it to word the client's notification settings honestly: see [notifications.md](notifications.md) for what can make it longer.
- `fileChooser` is `true` when a file input opens the phone's picker, see [File inputs](#file-inputs). A shell without the field has no picker.
- Later versions may add fields. They will not remove or retype these.
- The phone's model and the list of other computers are not included.

## File inputs

Activating an `<input type="file">` opens the phone's own file picker, from the version that reports `"fileChooser": true` in `appInfo()`. Older versions set no `WebChromeClient`, so the tap did nothing and the page got no event.

- `accept` and `multiple` are honored. `accept` may list MIME types (`image/png`, `image/*`) and file extensions (`.pdf`); without a usable entry the picker offers every file. With `multiple` the page gets every picked file, in the picker's order; without it, at most one.
- Cancelling the picker gives the input no files, like in a browser. Every request is answered exactly once, so a later tap always opens a new picker. If the phone has no app that can pick a file, the request is answered with no files and the app says so.
- Only the page of the computer the screen was opened for gets a picker. A request while the main frame shows any other origin is answered with no files.
- The page only ever receives `content:` addresses that the picker granted. Anything else a picker app returns is dropped.
- The app declares no storage permission. Its camera permission is only for its own QR scanner: a page gets no camera access. The `capture` attribute is ignored and the picker does not offer the camera directly: the person takes the photo with a camera app first and then picks it.

Setting the `WebChromeClient` for this has one side effect the client should know: `alert()`, `confirm()` and `prompt()` now show Android's default dialog. In a WebView without a `WebChromeClient` they return at once as if cancelled.

## Notification delivery, for the client's wording

While the app is on screen, notifications arrive at once. Otherwise the app has no connection and no permanent notification: it asks the gateway for missed events every `backgroundCheckMinutes` to 15 minutes at best, and Android can delay that to an hour or more. A client that describes Android notifications as instant is wrong for this app from the version that has `appInfo()` on. The app shows its own explanation the first time notifications are turned on for a computer.

## Gateway protocol

The app speaks `WS /phone/v1/notifications` with the token, profile and protocol version the client handed over, and nothing else of the phone gateway. It has no protocol version of its own: the number About shows is the one the client reported.
