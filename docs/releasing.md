# Releasing

The app version is `moguriVersion` in `gradle.properties`. Every merge to `main` that changes more than Markdown runs `.github/workflows/auto-release.yml`, which tags a version and starts `.github/workflows/release.yml`, which builds, signs and publishes the APK. The version sets `versionName` (`X.Y.Z`) and `versionCode` (`X * 1000000 + Y * 1000 + Z`), so every release must be higher than the last one.

## The signing key

Android only installs an update signed with the same key as the installed app, so the key exists once. On a maintainer's computer it is in `~/.signing/moguri-android`: `moguri-release.jks`, and its password in `password`. Keep a backup of both outside GitHub. `SIGNING_DIR` names another folder than `~/.signing`.

The release workflow reads the key from these Actions secrets, which the `moguri-dev` organization holds:

| Secret | Value |
| --- | --- |
| `MOGURI_ANDROID_KEYSTORE_BASE64` | The base64 keystore |
| `MOGURI_ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `MOGURI_ANDROID_KEY_ALIAS` | `moguri` (or your alias) |
| `MOGURI_ANDROID_KEY_PASSWORD` | Key password |

A fork needs its own key. Run this in a clone whose `origin` is the fork:

```sh
scripts/create-signing-key.sh
```

It creates a key in the same place and stores it as the secrets above in the fork. It refuses to create a second key for this repository, and the release workflow here fails for an APK signed with any key other than the one in `scripts/release-certificate.sha256`. A fork that publishes releases must also change the two addresses in `AppUpdate.kt`, or its app looks for updates here and refuses them.

The workflow fails with the names of any missing secrets. The keystore is written to the runner's temp folder and deleted when the step ends.

## Each release

Merge a pull request. Nothing else is needed:

- **`moguriVersion` has no `vX.Y.Z` tag yet:** that version is tagged and released as it is. Set it in your pull request for a minor or major release.
- **The version is already released:** the workflow opens a `release: X.Y.Z` pull request with the next patch version, merges it and tags it.

Merges made while a release is being prepared can ship together in one version. If the workflow fails before it tags, run it again: `gh workflow run auto-release.yml`. If the tag exists but its release failed, run `gh workflow run release.yml --ref vX.Y.Z`. Pushing a `vX.Y.Z` tag by hand still works and releases that tag.

The bump needs **Allow GitHub Actions to create and approve pull requests** (Settings → Actions → General) and a `main` ruleset that requires no approving review.

The workflow runs the unit tests, builds the signed release APK, checks it with `apksigner verify`, and publishes a GitHub release with `moguri-X.Y.Z.apk` and `SHA256SUMS`.

Keep exactly that one APK and that name. The app's own update check looks for it and refuses an APK with another checksum, package name or signing key, or without a higher version code, and Obtainium needs no filter only while there is a single APK. CI and the release both run `scripts/single-apk.sh`, which fails when the release build produces more than one APK, for example after adding splits per ABI.

## Building a signed APK locally

```sh
./gradlew :app:assembleRelease
```

This signs with the key in `~/.signing/moguri-android`. `MOGURI_ANDROID_KEYSTORE` (a path), `MOGURI_ANDROID_KEYSTORE_PASSWORD`, `MOGURI_ANDROID_KEY_ALIAS` and `MOGURI_ANDROID_KEY_PASSWORD` name another key. Without either, `assembleRelease` produces `app-release-unsigned.apk`.
