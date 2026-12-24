# Where this code comes from

The Android part of [Ardia](https://github.com/ardia-browser/ardia), taken on 2026-12-24 from commit
`6bc8a25eda1fac4fbcde52f9c6d86b63b2da31c9`. Paths are the same as upstream, so a later version can be compared file by file.

| Folder | What it is |
| --- | --- |
| `apps/android` | The app: Kotlin, Compose, system WebView |
| `packages/phone` | Kotlin, resources and page scripts the app compiles in |
| `packages/mobile-core/android` | Gradle module that builds and loads the Rust core |
| `crates`, `packages/core-rs` | The Rust core: tabs, history, search, sync, blocking |
| `packages/core`, `packages/sync` | Data files the core embeds, and fixtures for the tests |
| `scripts` | Builds the Rust core and the optional Talk to Me voice library |
| `apps/iphone` | Two Swift files that Android tests compare page scripts with. Not an app |

Changed from upstream: `Cargo.toml`, `Cargo.lock`, `packages/core-rs/Cargo.toml` and `.gitattributes` (desktop entries
removed). Left out: the desktop, iPhone, website and Chromium engine code, CI, and tests that only cover those.

Ardia's own source is Apache-2.0. Keep `LICENSE`, `LICENSE.Apache-2.0`, `NOTICE` and `third_party`.
