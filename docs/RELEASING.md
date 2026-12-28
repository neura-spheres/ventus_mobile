# Releasing

Releases are published on the [releases page](https://github.com/neura-spheres/ventus_mobile/releases) of this repository. The same version also goes to Google Play. The app doesn't update itself.

## Versions

`version.env` holds the current version. The tag is always `v` followed by the version.

| Version | Tag | On GitHub |
| --- | --- | --- |
| `1.0.1` | `v1.0.1` | Release |
| `1.1.0-pre.1` | `v1.1.0-pre.1` | Pre-release |

A new version has to be higher than every version already published. `1.1.0-pre.1` counts as lower than `1.1.0`, so people on a beta move to the finished version when it comes out.

Versions started again at 1.0.0 on December 26, 2026, with much smaller version codes (`100010` for 1.0.0). Android won't install a new version over one from before that, so people have to remove the old one first.

## The signing key

The key is `release.p12` in `~/.ventus-mobile`, with its password in `release.password` next to it. Set `VENTUS_KEYS` to use another folder. Back up both files somewhere safe and never commit them. Android refuses an update signed with a different key, so if they are lost, everyone has to remove Ventus and install it again.

`--new-key` makes the key when there is none. That is only for the very first release.

## Making a release

You need the tools from [BUILDING.md](BUILDING.md), the account settings in `cloud.env`, and Python. Publishing also needs the [GitHub CLI](https://cli.github.com), signed in to an account that can write to this repository. It works on macOS, Linux and Windows. On Windows, run it in Git Bash and build the Rust library by hand first. The script stops if the library is missing or out of date.

1. Set the version in `version.env`, describe the changes in [CHANGELOG.md](../CHANGELOG.md), then commit and push. GitHub puts the tag on the newest commit it has, so anything you haven't pushed is missing from the source it offers with the release.
2. Build, sign and check:

   ```sh
   apps/android/scripts/release
   ```

   The files land in `target/release-<version>`. Talk to Me's voice engine is left out unless you add `--phonon <folder>`, and the app then hides the feature.

3. Install the APK on a phone. Try a new install and an update from the previous version.
4. Write the release notes in a file and publish:

   ```sh
   apps/android/scripts/release --publish --title "Short list of what's new" --notes notes.md
   ```

This builds again, uploads the APK and its SHA-256 checksum as a draft, and publishes the draft once both files are there. A version with `-pre` is marked as a pre-release.

`--allow-changes` builds with uncommitted changes. The app then carries no commit stamp, so avoid it for anything you can commit first.

### Replacing a release

`--replace` builds the newest published version again under the same number. Together with `--publish` and `--notes`, it swaps the files and the notes of that release:

```sh
apps/android/scripts/release --replace --publish --notes notes.md
```

People who already have this version have to install the APK over it themselves. Use a new version for anything that should reach everyone.

## Google Play

`build-release-apk --format aab` makes an App Bundle, and `sign-release-aab` signs it.

Set `TMPDIR` to a folder on the same drive as the code, as `release` does (`TMPDIR="$PWD/target"`), or the Kotlin compiler fails on Windows.

Before the first upload, choose the existing key (`release.p12`) for Play App Signing in the Play Console. With a key made by Google, phones that have Ventus from GitHub can't update from Google Play.

`check-release-apk` checks a universal APK made from the bundle with bundletool.

## Still open

| What | Where |
| --- | --- |
| Voice download, which still comes from Ardia's release | `packages/phone/android/src/main/java/com/ardia/talk/TalkVoicePack.kt` |
| Google Drive client ID | `ARDIA_GOOGLE_DRIVE_ANDROID_CLIENT_ID` environment variable |
