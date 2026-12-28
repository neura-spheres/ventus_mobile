# Building Ventus Mobile

A build has two parts. Cargo compiles the Rust library, `libardia_mobile.so`, and generates the Kotlin code that calls it. Gradle then compiles the app and packs both into an APK. On macOS and Linux, Gradle runs the Rust part for you.

## Requirements

| Tool | Version |
| --- | --- |
| JDK | 17 or newer |
| Android SDK platform | 37 |
| Android NDK | 29.0.14206865 |
| Rust | Installed through rustup. `rust-toolchain.toml` selects the version. |
| Python 3 and Perl | macOS and Linux only, used by the build scripts |

Set `ANDROID_HOME` to your SDK folder. To install the SDK parts from a terminal:

```sh
sdkmanager "platforms;android-37.0" "ndk;29.0.14206865"
```

Allow about 10 GB of free space for a first build.

## Ventus account

Accounts need a file named `cloud.env` in the root of this repository. It is the file Ventus for the desktop is built with, so if you have that project, copy it from there. It has one `NAME=value` per line:

```text
FIREBASE_API_KEY=
FIREBASE_PROJECT_ID=
FIREBASE_AUTH_DOMAIN=
FIREBASE_APP_ID=
CLOUDINARY_CLOUD_NAME=
CLOUDINARY_UPLOAD_PRESET=
REPORTS_FIREBASE_API_KEY=
REPORTS_FIREBASE_PROJECT_ID=
```

Without the file, the app is built without accounts. The two `CLOUDINARY` values are only needed for profile photos. The two `REPORTS` values send reports about AI answers to a separate Firebase project; without them, reports go to the project above. Its Firestore rules must let anyone create a document in `reports`, and nobody read or change one. Git ignores `cloud.env`. Don't commit it.

## macOS and Linux

```sh
cd apps/android
./gradlew :app:assembleDebug -Pardia.core.abis=arm64-v8a
```

Use `x86_64` in place of `arm64-v8a` for an emulator on an Intel or AMD machine. Leave the option out to build both.

The first build compiles every Rust dependency and takes a while. Later builds skip the Rust part unless something in it changed.

## Windows

`scripts/mobile/build-android-core.sh` stops on Windows, so build the Rust library yourself first and tell Gradle to skip that step. Run these commands in Git Bash from the repository root.

Set the paths. Change the NDK version if yours is different. NDK 28.2 also works for debug builds.

```sh
export ANDROID_HOME="$(cygpath -m "$LOCALAPPDATA")/Android/Sdk"
NDK="$ANDROID_HOME/ndk/29.0.14206865/toolchains/llvm/prebuilt/windows-x86_64/bin"
CORE=packages/mobile-core/android/core
```

Build the library for arm64 phones:

```sh
rustup target add aarch64-linux-android

export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$NDK/aarch64-linux-android26-clang.cmd"
export CC_aarch64_linux_android="$NDK/aarch64-linux-android26-clang.cmd"
export CXX_aarch64_linux_android="$NDK/aarch64-linux-android26-clang++.cmd"
export AR_aarch64_linux_android="$NDK/llvm-ar.exe"
export RANLIB_aarch64_linux_android="$NDK/llvm-ranlib.exe"

cargo rustc --locked --profile mobile --target aarch64-linux-android \
  -p ardia-mobile --lib --crate-type cdylib -- \
  -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-soname,libardia_mobile.so

mkdir -p "$CORE/jniLibs/arm64-v8a"
cp target/aarch64-linux-android/mobile/libardia_mobile.so "$CORE/jniLibs/arm64-v8a/"
```

Generate the Kotlin bindings:

```sh
cargo run --locked -p ardia-uniffi-bindgen --bin uniffi-bindgen -- generate \
  --language kotlin --no-format --config packages/mobile-core/android/uniffi.toml \
  --out-dir "$CORE/kotlin" "$CORE/jniLibs/arm64-v8a/libardia_mobile.so"
```

Build the APK:

```sh
cd apps/android
./gradlew :app:assembleDebug -x :ardia-mobile:buildArdiaCore \
  -Pardia.core.abis=arm64-v8a -Pandroid.builder.sdkDownload=false
```

You only need the last step after changing Kotlin code. Repeat all of them after changing Rust code, because Gradle can't tell that the library is out of date when that step is skipped.

## Installing

```sh
adb install -r apps/android/app/build/outputs/apk/debug/app-debug.apk
```

## Tests

Rust, on any system:

```sh
cargo test --workspace --locked
```

Kotlin, on macOS and Linux:

```sh
cd apps/android
./gradlew :app:testDebugUnitTest :engine:testDebugUnitTest :design:testDebugUnitTest :ardia-mobile:testDebugUnitTest
```

Some Kotlin tests run the page scripts through Node, so it has to be on your `PATH`. These tests also load a build of the Rust library for your own machine, which Gradle makes on macOS and Linux.

On Windows, build that library yourself from the repository root and skip both Rust steps:

```sh
cargo rustc -p ardia-mobile --lib --crate-type cdylib
mkdir -p packages/mobile-core/android/core/host
cp target/debug/ardia_mobile.dll packages/mobile-core/android/core/host/

cd apps/android
./gradlew :app:testDebugUnitTest --continue -Pandroid.builder.sdkDownload=false \
  -x :ardia-mobile:buildArdiaCore -x :ardia-mobile:buildArdiaHostCore
```

The `com.ardia.talk` tests fail on Windows, because they flush a folder to disk in a way Windows doesn't allow.

## Build options

| Option | Effect |
| --- | --- |
| `-Pardia.core.abis=<list>` | Processor types to build, separated by commas |
| `-Pardia.core.prebuilt=true` | Checks that the Rust library is up to date and never compiles it |
| `-PardiaBuildRoot=<folder>` | Writes Gradle output to another folder |
| `-PardiaPhononDir=<folder>` | Includes the voice engine for Talk to Me |

## Talk to Me

Talk to Me reads answers aloud with a voice that runs on the phone. Its engine is a separate library that is left out by default. To include it, build it on Linux with NDK 27.1.12297006 and pass the folder it prints to Gradle:

```sh
scripts/phonon/build-phonon-android --abi arm64-v8a --print-dir
```

## Common problems

**"building the Android core needs macOS or Linux"**: you are on Windows and Gradle ran the Rust step. Follow the Windows section and keep `-x :ardia-mobile:buildArdiaCore` in the command.

**Kotlin fails with an error in `relativeTo`**: the source and the Gradle output are on different drives. Don't point `ardiaBuildRoot` at another drive on Windows.

**"no Android NDK at ..."**: install the version from the table above, or set `ANDROID_NDK_HOME` to the one you have.
