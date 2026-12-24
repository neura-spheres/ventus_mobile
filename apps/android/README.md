# Android app

This is the Gradle project for Ventus Mobile. Open this folder in Android Studio. For setup and build commands, see [docs/BUILDING.md](../../docs/BUILDING.md).

## Modules

| Module | Folder | Contents |
| --- | --- | --- |
| `:app` | `app` | Interface, settings, account, sync, widgets and tiles |
| `:engine` | `engine` | WebViews, downloads, blocking, passwords and media |
| `:design` | `design` | Theme, icons and shared controls |
| `:ardia-mobile` | `../../packages/mobile-core/android` | The Rust library and its Kotlin bindings |

Much of the code in `:app`, `:engine` and `:design` is copied from `packages/phone` during the build. Edit it there. If you add a file, also add it to the list in the module's `build.gradle.kts`.

## Tests

Tests for `:app` code are in `app/src/test`. Tests for shared code are in `packages/phone/android/src/test`, and `packages/phone/android/test-modules.json` decides which module runs each one. A test that isn't listed there is never compiled.

To run a single class:

```sh
./gradlew :engine:testDebugUnitTest --tests '*LoginStoreTest'
```

Robolectric runs offline with the Android images named in `build.gradle.kts`. If a test needs another Android version, add its image to that list.

## Behavior to preserve

**Address field.** The app must not change the text while someone is typing. Text that didn't come from the keyboard restarts its connection, and letters get lost. Completions are drawn after the typed text and only become part of it when the user accepts them.

**Unloading tabs.** A page that is using the camera or microphone, or playing sound, is never unloaded to save memory. WebView doesn't report when a page stops recording, so a page that was given access counts as recording until it is closed or navigates away.

**Shared links.** Copying or sharing a link removes known tracking parameters. If the Rust library can't be loaded, the link is shared unchanged.

**Links that control the app.** A `ventus://` link runs directly only when it is signed with the key stored on the phone. Any other `ventus://` link does no more than open the search field, so a web page can't control the browser.

**Sync keys.** The app asks for the recovery phrase again only when the key is missing or damaged. A key that can't be read for the moment is retried.

## Optional configuration

Ventus accounts need `cloud.env` in the root of the repository. See [docs/BUILDING.md](../../docs/BUILDING.md#ventus-account).

Google Drive sync needs an OAuth client ID for Android, registered with the app's package name and signing certificate. Set it in `ARDIA_RUST_GOOGLE_DRIVE_ANDROID_CLIENT_ID` for development builds and `ARDIA_GOOGLE_DRIVE_ANDROID_CLIENT_ID` for release builds.

Release builds are covered in [docs/RELEASING.md](../../docs/RELEASING.md).
