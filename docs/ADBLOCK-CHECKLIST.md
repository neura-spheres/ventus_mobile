# Android ad blocker verification

Track evidence for each build. An unchecked item needs further testing.

## What changed

AndroidBlocking passes BraveCompiler into FilterLists. Ventus handles downloads,
conditional directives, hosts files, rule budgets, trusted scriptlets and CSS.
The Rust bridge validates network rules in batches. Each installed set has one
Brave engine per nonempty category, including personal rules. A bit mask
selects active categories without recompiling on a settings change. The
shared Kotlin matcher remains available for startup seeds and non-native callers.
Once Brave is installed, only the native path matches network rules.

ContentBlocker checks site and private overrides before sending the URL,
page, inferred resource type and method to the local library. WebView handles
allowed requests normally. Blocks return 403 or a fixed local replacement
for supported subresources. The app never fetches a rewritten URL on behalf
of WebView. Cache files stay in the app cache directory and contain rules,
not browsing activity. Rebuilds publish under a short write lock and release
the retired native handle after current readers finish.

Each engine remembers up to 128 static GET decisions in memory. The key
includes the full resource URL, source origin, type and enabled categories.
Private tabs skip the cache entirely. URLs with query strings, fragments or
credentials are excluded, as are non-static requests. Site exemptions are
checked first. Changing lists or personal filters replaces the entire cache.

The first page waits asynchronously for local preparation while blocking
is enabled. The app checks the switch every second during that wait. It can
proceed when loading succeeds, fails with fallback rules, or protection is
switched off. Downloads happen separately. A slow local build can delay the
first page. Test that startup with a restored tab never bypasses personal
rules, including when loading takes longer than ten seconds.

This integration is limited to requests Android WebView exposes. Resource
types are inferred, redirect chains are not fully observable, and this does
not add service worker or WebSocket interception. CSP injection and parameter
rewrites are skipped. Only the bundled inert resources are available for
redirects. Ventus still controls cosmetic filtering and scriptlet permissions.

## Engine and integration

- [x] Pin [Brave v0.14.0](https://github.com/brave/adblock-rust/tree/v0.14.0), verify revision c69c8156 and include the license notice.
- [x] Exercise network blocks, first and third party rules, exceptions, important rules, badfilter, resource types, methods and popups.
- [x] Check category switches, custom filters, per-site exceptions and private overrides.
- [x] Check inactive conditional branches, hosts syntax, list budgets, cache reloads and corrupt cache recovery.
- [x] Check replacement resources, MIME types and redirect-only rules without a block.
- [x] Preserve cosmetic rules, scriptlet trust boundaries, consent controls and element hiding.
- [x] Exercise concurrent matching, list refresh and failed replacement builds.
- [x] Run the Kotlin and Rust bridge on the host against real filter lists and record timing.

## Browser and release

- [x] Build both Android ABIs and regenerate Kotlin bindings.
- [x] Run Android unit tests and Rust tests.
- [x] Test WebView blocking, normal page loading and per-site controls on an emulator.
- [x] Exercise private browsing, a user-opened popup, video, a login form, a download, embedded pages and an empty shopping bag.
- [ ] Verify authenticated sessions and real checkout flows with authorized test accounts.
- [ ] Compare cold and warm startup, p95/p99 request time, peak and steady memory, page loading and battery against 1.0.3 on low-end ARM64 phones.
- [ ] Validate a signed release build and upgrade path before publishing.

## Verification results

- The Android engine and app debug suites passed 1,660 tests with 10 skipped. The mobile Rust library passed 80 with one ignored benchmark. Both ARM64 and x86_64 libraries built. Only x86_64 ran in the emulator.
- The Windows host replay used 11 subscriptions with 209,388 accepted lines including cosmetic rules. Each run alternated 2,500 expected blocks with 2,500 expected allows across two URL patterns. All matched expectations. This checks the bridge and cannot predict breakage on arbitrary sites.
- The same host suite also exercised the retained Kotlin path with 208,290 accepted lines. Preparation including fixture writes took 2,110 ms cold and 543 ms on reload with Brave versus 3,275 ms and 858 ms with Kotlin. Warm request times in microseconds (median, p95, p99) were 178, 325, 434 with Brave and 8, 21, 147 with Kotlin. These URLs vary on every request, so this measures cache misses. The native bridge adds measurable overhead. These host numbers vary under load and do not establish phone performance.
- On the local WebView page, disabling protection allowed all three scripts and revealed the hidden element. Re-enabling restored blocking, replacement and element hiding. Two cold restores after the launch gate fix sent only the page, normal script and favicon to the server.
- During earlier startup checks Android reported input timeouts in Ventus and System UI. No new timeout appeared during the two final cold restores. The cause remains unconfirmed. Check cold launch responsiveness on a physical phone before release.

## Phone test build

The minified test package uses the Android debug signing identity and the
separate application ID `com.neuraspheres.ventus.debug`. Its version stays
at 1.0.3. It can replace an earlier debug installation signed with the same
key. Both APKs passed signature and 16 KB alignment checks. The universal
APK was installed on the emulator. The ARM64-only APK needs a phone check.

The Android 36 emulator exposed two CPU cores and raised its RAM allocation
from 2 GB to 3 GB. The software-rendered emulator exited during an early
media test. The following results used host graphics. No new app timeout
or crash was logged during the final run.

- The local test page requested 60 ordinary scripts, two ad probes, an iframe,
  a simulated login POST with a cookie and cart redirect, and a short silent
  MP4. Each measured navigation loaded all 60 ordinary scripts. The custom
  ad rule blocked its target and the cosmetic rule hid the test element.
  A separate first-party request to `/ads/ads.js` was allowed. A filename
  alone does not guarantee a matching subscription rule.
- On the final build, the first six navigations after startup ranged from
  1,581 to 13,353 ms. The warmed comparison used six loads with blocking
  enabled, twelve disabled, then six enabled. Median load event times were
  723.5 ms enabled and 765 ms disabled. Means were 845.6 and 798.1 ms.
  The app process reported about 153 MiB PSS after these loads, excluding
  separate renderer processes. These short runs cannot establish zero overhead.
- The file download matched the served text, and a tapped link opened the
  expected popup. The private tab loaded the local fixture, played video,
  opened IKEA's US shopping bag and navigated to the login form. A public
  MDN flower video rendered and advanced. No credentials or orders were submitted.

## Repeat the checks

1. Run `cargo test --locked -p ardia-mobile --lib` from the workspace root.
2. Build the host library and Android libraries with the project's normal Android build. From `apps/android`, run the Gradle tasks `:engine:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug`.
3. For the optional replay, set `VENTUS_FILTER_FIXTURES` to an absolute directory containing subscription text files named after the catalog IDs, such as `easylist.txt`. Use `--rerun-tasks` if Gradle cached the test. The test never downloads subscriptions. Check the XML output for `BraveCompilerTest` to see counts, cache reuse and timings.
4. For the WebView check, serve a local page with three same-origin scripts. Set personal rules `/fixture-block.js$script` and `/fixture-replace.js$script,redirect=noop.js`. Verify the server receives only the normal script, the replacement fires its load event without executing the original code, and the blocked script never executes. Disable protection for that site, reload and verify all three requests reach the server. Re-enable and repeat.
5. On a physical phone repeat with fresh data, upgraded data and offline startup. Check the blocked count, individual toggles, per-site overrides, private isolation, navigation, embedded media and login. Collect page load timing, memory and battery data before enabling a rollout.
