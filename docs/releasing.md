# Releasing

The app version is `moguriVersion` in `gradle.properties`. Every merge to `main` that changes more than Markdown runs `.github/workflows/auto-release.yml`, which tags a version and starts `.github/workflows/release.yml`, which builds, signs and publishes the APK. The version sets `versionName` (`X.Y.Z`) and `versionCode` (`X * 1000000 + Y * 1000 + Z`), so every release must be higher than the last one.

## One-time: signing key

Android only installs an update signed with the same key as the installed app, so create the key once and keep a backup outside GitHub.

```sh
keytool -genkeypair -v -keystore moguri-release.jks -alias moguri \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -i moguri-release.jks | pbcopy   # macOS; on Linux: base64 -w0 moguri-release.jks
```

Add these repository secrets (Settings → Secrets and variables → Actions):

| Secret | Value |
| --- | --- |
| `MOGURI_ANDROID_KEYSTORE_BASE64` | The base64 keystore |
| `MOGURI_ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `MOGURI_ANDROID_KEY_ALIAS` | `moguri` (or your alias) |
| `MOGURI_ANDROID_KEY_PASSWORD` | Key password |

The workflow fails with the names of any missing secrets. The keystore is written to the runner's temp folder and deleted when the step ends.

## Each release

Merge a pull request. Nothing else is needed:

- **`moguriVersion` has no `vX.Y.Z` tag yet:** that version is tagged and released as it is. Set it in your pull request for a minor or major release.
- **The version is already released:** the workflow opens a `release: X.Y.Z` pull request with the next patch version, merges it and tags it.

Merges made while a release is being prepared can ship together in one version. If the workflow fails before it tags, run it again: `gh workflow run auto-release.yml`. If the tag exists but its release failed, run `gh workflow run release.yml --ref vX.Y.Z`. Pushing a `vX.Y.Z` tag by hand still works and releases that tag.

The bump needs **Allow GitHub Actions to create and approve pull requests** (Settings → Actions → General) and a `main` ruleset that requires no approving review.

The workflow runs the unit tests, builds the signed release APK, checks it with `apksigner verify`, and publishes a GitHub release with `moguri-X.Y.Z.apk` and `SHA256SUMS`.

Keep exactly that one APK and that name. The app's own update check looks for it, and Obtainium needs no filter only while there is a single APK. CI and the release both run `scripts/single-apk.sh`, which fails when the release build produces more than one APK, for example after adding splits per ABI.

## Building a signed APK locally

```sh
export MOGURI_ANDROID_KEYSTORE=/path/to/moguri-release.jks
export MOGURI_ANDROID_KEYSTORE_PASSWORD=... MOGURI_ANDROID_KEY_ALIAS=moguri MOGURI_ANDROID_KEY_PASSWORD=...
./gradlew :app:assembleRelease
```

Without those variables, `assembleRelease` produces `app-release-unsigned.apk`.
