# Contributing

Thanks for helping with Ventus Mobile. Small fixes can go straight to a pull request. For anything larger, open an issue first so we can agree on the approach before you spend time on it.

## Setting up

Follow [docs/BUILDING.md](docs/BUILDING.md) until you have a debug build running on a phone or emulator. [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) shows where things are. Open `apps/android` in Android Studio, not the repository root.

## Making changes

- Keep a pull request to one subject.
- Follow the patterns in the code around your change.
- Put rules about tabs, history and search in Rust, and interface code in Kotlin. The Ventus account is Kotlin too, with its merge rules in `CloudMerge.kt`.
- Before you change a format in `CloudMerge.kt`, make sure Ventus on the desktop can read it.
- Edit shared Kotlin in `packages/phone`, not the copies in Gradle's build folders.
- Add a test when you fix a bug or change how something behaves.
- Keep `Cargo.lock` changes limited to the dependency you meant to change.
- Leave the names that start with `ardia` alone unless renaming is the point of the pull request.

Don't commit signing keys, API keys, `cloud.env`, `local.properties`, build output, or databases that contain real browsing data.

## Before you open a pull request

For Rust changes:

```sh
cargo fmt --all
cargo clippy --workspace --all-targets --locked
cargo test --workspace --locked
```

For Kotlin changes, build the app and run the unit tests listed in the building guide. If you can't run them on your system, say so in the pull request.

Then try the change on a device. Check light and dark themes when you touch the interface, and incognito when you touch anything that stores data.

## Pull requests

Describe what changed, why, and how you tested it, including the phone and Android version. Add screenshots or a short recording for visible changes. Update the documentation if your change makes it wrong.

By contributing, you agree that your work is released under the license of this project.
