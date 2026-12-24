# Ventus Mobile

Ventus Mobile is the Android version of [Ventus](https://github.com/neura-spheres/Ventus), the browser made by Neuraspheres. It is a native app: the interface is written in Kotlin with Jetpack Compose, pages load in Android System WebView, and tabs, history and search run in a shared Rust library. Sign in with your Ventus account and your bookmarks, history, settings and open tabs follow you between devices.

The project is in early development. There is no public release yet, so for now you build it yourself.

## Features

Browsing

- Open tabs shown as a deck of cards, with search, tab groups and an optional archive for tabs you stopped using
- Incognito tabs
- Bookmarks, reading list, history and downloads
- Address bar search with a choice of engines, `!bang` shortcuts and your own site searches
- Reader view, page translation, find in page and dark mode for sites that lack one
- Picture in Picture and background media controls

Ventus account

- The same account as Ventus on the desktop
- Syncs bookmarks and their folders, history, your profile, and the settings both apps share
- Saves your open tabs, so you can pick them up on another device
- A switch for each kind of data. Incognito tabs are never saved.

Blocking

- Ads, trackers and cookie banners blocked from the start, each with its own switch
- Nine filter lists on by default, and more to choose from
- Your own filter rules, per-site exceptions, and a tool for hiding page elements you don't want to see

Android

- Home screen search widget, Quick Settings tiles and share sheet support
- Themes, alternative app icons and layouts for larger screens
- Android 10 and later

Assistant features

- Browse for Me searches the web and writes an answer from the pages it read
- Pinch to Summarize gives a short summary of the open page
- Both use Gemini Nano on phones that have it, or your own ChatGPT Plus or Pro plan

## Project status

The browser builds and its Rust tests pass. These parts are not finished:

- Ventus on the desktop doesn't save or show open tabs yet. Phones and tablets share theirs already.
- Passwords are not part of the Ventus account. Filling them in still needs the older folder sync, which works with Ardia for Mac.
- The app looks for updates only in release builds, and there is no release to find yet.

## Building

You need JDK 17 or newer, the Android SDK with platform 37, an Android NDK, and Rust through rustup. On macOS or Linux:

```sh
git clone https://github.com/neura-spheres/ventus_mobile.git
cd ventus_mobile/apps/android
./gradlew :app:assembleDebug -Pardia.core.abis=arm64-v8a
```

The APK is written to `apps/android/app/build/outputs/apk/debug/`.

Sign-in needs a small settings file that is not in the repository. Without it the app builds and works, but has no accounts. [docs/BUILDING.md](docs/BUILDING.md#ventus-account) says where it goes.

Windows needs a few more steps, because the script that builds the Rust library only runs on macOS and Linux. They are in the same guide, along with emulator builds, tests and common errors.

## Repository layout

```text
apps/android/           The app, and the Gradle project to open in Android Studio
packages/phone/         Kotlin sources, resources and page scripts compiled into the app
packages/mobile-core/   Gradle module that builds and loads the Rust library
packages/core-rs/       Rust: encryption, sync vault and bookmark import
packages/core/          Search shortcuts and domain data built into the Rust library
packages/sync/          Fixtures and reference code for the sync tests
crates/                 Rust: tabs, history, address bar, filter rules, themes and sync
scripts/                Build scripts for the native libraries
docs/                   Building, architecture and releases
```

[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) explains how these fit together. Many modules, packages and build options still start with `ardia`, the name of the project this code comes from.

## Privacy

Tabs, history, bookmarks and settings are stored on the phone. If you sign in to a Ventus account, the kinds of data you leave switched on are also saved to the Ventus database, where only your account is meant to reach them. They are encrypted on the way there but, unlike in folder sync, not end to end. Android backup is turned off for the app, so they are not copied to your Google account.

Some features send data to other companies when you use them:

- Search suggestions send what you type in the address bar to a search service. You can turn them off.
- Translating a page opens it through Google Translate.
- Browse for Me searches with DuckDuckGo.
- Gemini Nano runs on the phone. If you connect a ChatGPT plan instead, your question and the text of the pages are sent straight to OpenAI.

Ventus does not send usage reports.

## Contributing

Bug reports and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) before you start, and report security problems the way [SECURITY.md](SECURITY.md) describes.

## License

Ventus Mobile is released under the GNU General Public License v3.0. See [LICENSE](LICENSE).

It is based on the Android app from [Ardia](https://github.com/ardia-browser/ardia), whose source is under the [Apache License 2.0](LICENSE.Apache-2.0). [NOTICE](NOTICE) has the full credits. The Ventus name and logo belong to Neuraspheres and are not covered by these licenses.
