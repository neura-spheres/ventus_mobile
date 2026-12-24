# Rust library for Android

This Gradle module gives the app access to the Rust code in `crates/ardia-mobile`. The app includes it as `:ardia-mobile`.

## Generated files

The build writes these to `core/`. They are not committed.

| File | Contents |
| --- | --- |
| `core/jniLibs/<abi>/libardia_mobile.so` | The compiled library for each processor type |
| `core/kotlin/com/ardia/mobile/ardia_mobile.kt` | The Kotlin API that UniFFI generates from it |
| `core/host/` | A copy for your own machine, used by unit tests |

## Building

Gradle runs `scripts/mobile/build-android-core.sh` before it compiles the module. The script compares a hash of the Rust sources and does nothing if they haven't changed. You can also run it from the repository root, on macOS or Linux:

```sh
scripts/mobile/build-android-core.sh          # arm64-v8a, x86_64 and the Kotlin API
scripts/mobile/build-android-core.sh --host   # also the library for unit tests
scripts/mobile/build-android-core.sh --check  # fails if the output is out of date
```

For Windows, see [docs/BUILDING.md](../../../docs/BUILDING.md#windows).

The NDK version, Android API levels and default processor types are set in `core.properties`. Gradle and the script both read that file.

## Using the API

- `Core.close` and `EventStream.close` in Rust are named `shutdown()` and `stop()` in Kotlin, because UniFFI already adds a `close()` that frees the object.
- `EventStream.asFlow()` in the `kit` package turns events from Rust into a Kotlin flow.
- Text can be passed as it is. The bindings replace broken Unicode, which would otherwise cause an exception.
