# Ventus Mobile

Ventus Mobile is the Android version of [Ventus](https://github.com/neura-spheres/Ventus), the browser made by Neuraspheres. It is a native app: the interface is written in Kotlin with Jetpack Compose, pages load in Android System WebView, and tabs, history and search run in a shared Rust library. Sign in with your Ventus account and your bookmarks, history, settings and open tabs follow you between devices.

## Install

Download the APK from the [releases page](https://github.com/neura-spheres/ventus_mobile/releases) and open it on your phone. You need Android 10 or later and a 64-bit ARM phone. Ventus is also coming to Google Play, which will keep it up to date.

If you have a version from before the fresh start at 1.0.0 on December 26, 2026, remove it first. Sign in and sync before you do, or your bookmarks and history on the phone are lost.

## Features

Browsing

- Open tabs shown as a deck of cards, with search, tab groups and an optional archive for tabs you stopped using
- Incognito tabs
- Bookmarks, reading list, history and downloads
- Address bar search with a choice of engines, `!bang` shortcuts and your own site searches
- A home screen with a photo, clock, recent pages and bookmarks. Choose the wallpaper and what it shows
- The address bar at the bottom or the top
- Reader view, page translation, find in page and dark mode for sites that lack one
- Picture in Picture and background media controls

Ventus account

- The same account as Ventus on the desktop
- Syncs bookmarks and their folders, history, your profile, and the settings both apps share
- Shows the tabs open on your other devices, so you can pick them up there
- Changes arrive within seconds while both devices are open
- A switch for each kind of data. Incognito tabs are never saved.
- Syncs passwords if you set it up, locked with a passphrase that never leaves your devices

Blocking

- Ads, trackers and cookie banners blocked from the start, each with its own switch
- Nine filter lists on by default, and more to choose from
- Your own filter rules, per-site exceptions, and a tool for hiding page elements you don't want to see

Android

- Home screen search widget, Quick Settings tiles and share sheet support
- A glass look that shows the page through bars, menus and sheets, with sliders for opacity and blur
- Themes, alternative app icons and layouts for larger screens
- Android 10 and later

AI search

- Type a question and choose Browse for Me. Ventus searches the web, reads the best pages and writes one results page with pictures, sections and its sources
- Summarize Page in the page menu gives a short summary of the open page
- Works from the start with a free AI that runs on the phone: Gemini Nano where the phone has it, Qwen3 everywhere else. Qwen3 is downloaded once (343 MB), the first time you ask for something on Wi-Fi, and needs about 4 GB of memory. On phones with 8 GB you can choose Gemma 4 instead (2.5 GB), which writes better answers. The AI only runs while it writes, and leaves the memory soon after
- For better answers, connect your own ChatGPT plan, an OpenAI, Claude, Gemini or OpenRouter key, or Ollama on your computer
- Without either, Browse for Me quotes the closest lines from each page. One switch turns all AI off

Foldables

- Sites can lay themselves out around the fold, through the [Device Posture API](https://www.w3.org/TR/device-posture/)

## Project status

The browser builds and its Rust tests pass. These parts are not finished:

- Filling in passwords needs a recent Android System WebView. On older ones you can still copy them from Settings.
- Talk to Me, which reads answers aloud, is left out of the released app for now.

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

Tabs, history, bookmarks and settings are stored on the phone. If you sign in to a Ventus account, the kinds of data you leave switched on are also saved to the Ventus database, where only your account is meant to reach them. They are encrypted on the way there but not end to end. Passwords are the exception: they sync only after you choose a passphrase, and are locked with it on your device, so the database can't read them. If you forget it, nobody can recover it. Delete Account in the app's account settings removes the account and everything saved in it. Android backup is turned off for the app, so they are not copied to your Google account.

Some features send data to other companies when you use them:

- Search suggestions send what you type in the address bar to a search service. You can turn them off.
- Translating a page opens it through Google Translate.
- Browse for Me searches with Bing, or DuckDuckGo when that is your search engine or Bing has no answer. It then opens the pages it reads, like a visit would.
- The nature photos on the home screen are downloaded from Unsplash. Only the photo is asked for. Your own picture or a color downloads nothing.
- AI search and summaries send your question and the text of the pages straight from the phone to the provider you connected. Keys are stored encrypted on the phone and are not synced. In Incognito, Ventus asks before it uses a provider. The built-in AI runs on the phone and sends nothing. Its models, Qwen3 and Gemma 4, are each downloaded once from Hugging Face.
- Reporting an AI answer sends us the answer, what you searched for or the page's title, and your reason. It doesn't say who you are.

Ventus does not send usage reports.

## Contributing

Bug reports and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) before you start, and report security problems the way [SECURITY.md](SECURITY.md) describes.

## License

Ventus Mobile is released under the GNU General Public License v3.0. See [LICENSE](LICENSE).

It is based on the Android app from [Ardia](https://github.com/ardia-browser/ardia), whose source is under the [Apache License 2.0](LICENSE.Apache-2.0). [NOTICE](NOTICE) has the full credits. The Ventus name and logo belong to Neuraspheres and are not covered by these licenses.
