# Releasing

Ventus Mobile has not had a public release. The scripts in `apps/android/scripts` can build, sign and check one.

## Before the first release

The app is `com.neuraspheres.ventus`. That ID can't be changed once people have installed it. Debug builds use `com.neuraspheres.ventus.debug`, so both can be installed side by side.

These are still open:

| What | Where |
| --- | --- |
| Voice download, which still comes from Ardia's release | `packages/phone/android/src/main/java/com/ardia/talk/TalkVoicePack.kt` |
| Account settings | `cloud.env`, described in [BUILDING.md](BUILDING.md#ventus-account) |
| Google Drive client ID | `ARDIA_GOOGLE_DRIVE_ANDROID_CLIENT_ID` environment variable |

Create a new signing key and back it up somewhere safe. Android only accepts updates signed with the same key, so losing it means existing users can't update. Never commit it.

## Build types

| Target | Output | Updates |
| --- | --- | --- |
| `-PardiaUpgradeTarget=store` | APK for GitHub Releases | The app checks GitHub and installs updates itself |
| `-PardiaUpgradeTarget=play` | App Bundle for Google Play | Google Play |

Both leave out debug signing and need the Talk to Me engine described in [BUILDING.md](BUILDING.md).

## Steps

Release builds need macOS or Linux and a clean checkout. The examples use version 1.0.0.

1. Update [CHANGELOG.md](../CHANGELOG.md) and commit it.
2. Build the unsigned APK:

   ```sh
   apps/android/scripts/build-release-apk out --version 1.0.0
   ```

   Add `--format aab` for Google Play. Choose an output folder outside the repository if Git doesn't ignore it.

3. Sign it. The script reads `ANDROID_RELEASE_KEYSTORE_B64`, `ANDROID_RELEASE_KEYSTORE_PASSWORD` and `ANDROID_RELEASE_KEY_ALIAS` from the environment. `sign-release-aab` does the same for an App Bundle.

   ```sh
   apps/android/scripts/sign-release-apk out/android-1.0.0.apk out/Ventus-1.0.0.apk
   ```

4. Check the result, using the certificate fingerprint printed in step 3:

   ```sh
   python3 -I apps/android/scripts/check-release-apk out/Ventus-1.0.0.apk \
     --commit "$(git rev-parse HEAD)" --version 1.0.0 --signer <fingerprint> --updater optional
   ```

5. Install it on a phone. Test a new install and an update from the previous version.
6. Publish the release with its notes and SHA-256 checksum.
