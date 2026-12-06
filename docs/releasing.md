# Releasing

Release APKs are built and signed by `.github/workflows/release.yml` when a `vX.Y.Z` tag is pushed. The tag sets `versionName` (`X.Y.Z`) and `versionCode` (`X * 1000000 + Y * 1000 + Z`), so every tag must be higher than the last one.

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

```sh
git checkout main && git pull
git tag v0.1.0
git push origin v0.1.0
```

The workflow runs the unit tests, builds the signed release APK, checks it with `apksigner verify`, and publishes a GitHub release with `moguri-X.Y.Z.apk` and `SHA256SUMS`.

## Building a signed APK locally

```sh
export MOGURI_ANDROID_KEYSTORE=/path/to/moguri-release.jks
export MOGURI_ANDROID_KEYSTORE_PASSWORD=... MOGURI_ANDROID_KEY_ALIAS=moguri MOGURI_ANDROID_KEY_PASSWORD=...
./gradlew :app:assembleRelease -PmoguriVersion=0.1.0
```

Without those variables, `assembleRelease` produces `app-release-unsigned.apk`.
