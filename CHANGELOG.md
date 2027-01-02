# Changelog

Changes that matter to people who use or build Ventus Mobile. Dates are written as `YYYY-MM-DD`.

## 1.0.4 - 2027-01-02

- Ventus now uses Brave’s adblock-rust engine to filter network requests. Restored tabs wait for local blocking rules before loading the page.
- Close All Tabs now releases Incognito pages too. Closing or archiving a tab while it restores prevents it from reopening in the background.
- Clearing history with history sync off no longer queues deletions for other devices. Deleting one visit preserves other pages visited in the same millisecond.
- Synced deletions now reach older visits beyond the first 1,000 entries. Older desktop versions ignore the new markers for individual visits and URLs.
- Tab sync now tracks duplicate tabs. Open All reports how many tabs actually opened.
- Delete All Downloads clears lists longer than 500 records. Downloaded files stay on the device.
- Archive now offers Try Again when a page fails to load and keeps the tabs already shown.
- Fixed the Rust header test and the default sync test command for this checkout.

## 1.0.3 - 2026-12-30

- Tap the palette at the top left to customize Home. Use the top-right button to switch to Incognito and back.
- Incognito Home has a solid dark gray background and hides the wallpaper, recent history, bookmarks and reading list. Private searches also hide regular page suggestions and address completions.

## 1.0.2 - 2026-12-30

- The search field now shows a magnifying glass in regular tabs and the Incognito icon only in private tabs. Tapping the icon no longer switches browsing modes.

- Fixed ads that open in a new tab. The blocker now uses the popup rules in its filter lists, which it used to skip. A tab that turns out to be an ad closes by itself, also after a redirect, and the ad stays out of History and Archive.
- Fixed pull to refresh starting while you scroll a website. Chats, embedded pages, maps, sliders and slow pages now keep the drag, and a website that turns pull to refresh off is respected.
- Added support for the rules that stop a website from opening ad windows at all (`no-window-open-if` in uBlock filters).
- Fixed history following into another account. When you sign in with a different account, what was visited before stays on this phone and is not uploaded. What the new account deleted elsewhere does not remove it either.

## 1.0.1 - 2026-12-28

- Changed the AI on the phone to run only while you ask for a summary or an answer. It no longer checks, downloads or loads anything when Ventus opens, except to finish a Gemma 4 download you started, and leaves the memory soon after it finishes.
- Changed Tabs to open faster and move more smoothly, most of all on older phones.
- Added a new motion for the Tabs button. The page shrinks into its card while the other cards fly up from below.
- Changed the address bar to feel like a drop of liquid. It stretches after your finger to the left, the right and up, and wobbles back when you let go.
- Changed swiping the address bar up to bring the page along. It shrinks into its place among your tabs while you pull, and returns if you let go early.
- Changed the practice run to teach that swipe for opening tabs. Swiping in from the edge and holding still works too.
- Added a choice to open the home screen in a new tab, when Ventus opens, or both. Both are off at first, in Settings, Home Screen.
- Added the device to the pages in History. Pages from your computer or another phone show its name.
- Removed pinching in on a page to sum it up, so that pinching only zooms. Summarize Page in the page menu stays.

## 1.0.0 - 2026-12-26

A fresh start for GitHub and Google Play. Version numbers begin again here. An earlier version has to be removed first, because its number is higher.

- Added a practice run through the gestures after setup. You learn going back, opening tabs, closing a tab, switching tabs and short versions of pages by doing them. Skip it any time, and find it again in Settings, General, Learn the Gestures.
- Added Gemma 4 as a second AI that runs on the phone. It writes better answers than Qwen3 and is for phones with 8 GB of memory. Download it (2.5 GB) and choose between the two in Settings, AI.
- Added a recommendation in Settings, AI: Ventus checks the phone's memory, free storage and processor, and marks the model that suits it.
- Added an offer to set up AI the first time you use Browse for Me or a page summary without one. It goes straight to the AI settings, and Ventus picks up what you asked for when you come back.
- Fixed signing in with Google or ChatGPT staying on the browser page after you chose an account. Ventus now opens again by itself.
- Fixed the frosted background of an open menu staying the old way round when you turn the phone.

# Early versions

## 1.0.5 - 2026-12-26

- Added a free AI that works without an account or a key. It runs on the phone and answers in Browse for Me and in page summaries. Ventus downloads it once on Wi-Fi (343 MB). Remove it any time in Settings, AI.
- Changed page summaries to be on from the start. Pinch in on a page, or choose Summarize Page in the page menu.
- Changed Use AI in Settings to turn off every AI, also the one on the phone.
- Added Delete Account in Settings, Account. It removes the account, everything synced to it and the profile photo. Bookmarks and history on the phone stay.
- Added Report to answers from Browse for Me and to page summaries. The report says nothing about who sent it.
- Added the privacy policy and the terms to About and to creating an account.
- Removed updating from inside the app, with its settings, notifications and permissions. Later versions come from Google Play.

## 1.0.4 - 2026-12-26

- Redesigned Tabs as a stack of cards. Cards tuck behind each other with depth and shadow, follow your finger as you scroll, and open and close from the page itself. The grid is still a choice under Settings, Tabs.
- Added a gesture to open Tabs: swipe in from the edge and hold for a moment. The page shrinks into a card and the phone ticks when it switches. Let go to open Tabs, or slide back to the edge to stay. A quick swipe still goes back.
- Added Open Home when you hold the + button in Tabs. While tabs are open, the home screen shows a Tabs button where Archive was.
- Added download progress. A small pill shows the file, how much is done and the time left, then shrinks into a ring on the menu button. It offers Open when it finishes and Try Again when it fails.
- Added a download notification with progress, Cancel and Try Again. Downloads keep going when you leave the app.
- Fixed menus opening away from their button. They now open right beside it.
- Rebuilt how the address bar shrinks. It follows your finger as you scroll, in both directions, and settles open or small when you let go. Before, it waited and then played a fixed animation.
- Fixed the address bar staying large on websites that scroll in an area inside the page.
- Fixed cancelled downloads coming back as failed after a restart.
- Changed history sync to keep the device a page was visited on, so Ventus on your computer can filter your history by device.

## 1.0.3 - 2026-12-25

- Added installing websites as apps. A site that supports it shows a small prompt above the address bar for a few seconds. Close it and it stays away for months. Install App is also in the page menu.
- Installed websites open in their own window without the address bar and have their own place in the recent apps list. A slim bar with the address appears when a link leaves the site.
- Fixed the back swipe in Settings, History, Bookmarks and Archive. The page always slides out to the right, whichever edge you swipe from.

## 1.0.2 - 2026-12-25

- Rebuilt account sync. A change on one device now shows on the others within seconds while both are open, instead of every five minutes. It needs the matching version of Ventus on your computer.
- Added password sync, off until you set it up. Your passwords are locked with a passphrase only you know before they leave the device. If the passphrase changes elsewhere, the phone keeps what it has, still locked, until you enter the new one. Passwords in Settings can fill them in, offer to save new ones, copy them and delete them.
- Added the tabs open on your computer to Other Devices.
- Fixed bookmarks missing on the phone: ones saved without `https://`, and ones inside folders, which the home screen and search panel left out.
- Fixed history from other devices stopping after 150 pages. Up to 1,000 now sync.
- Changed the home screen a new install starts with: a desert road photo, a bold clock, the date and a greeting, without the search box. Anyone who changed theirs keeps it.
- Added Google Sans as the font of the app. The phone's own font is a choice under Settings, Appearance.
- Rebuilt pull to refresh. The page slides down like a card on its own color, a ring fills up, and a tick tells when to let go.
- Fixed the bookmark button in the page menu. It fills in when the page is bookmarked, and another press removes the bookmark.
- Fixed the bookmarks in the search panel showing the website through them.
- Removed Air Traffic Control and Sync With Mac.

## 1.0.1 - 2026-12-25

- Redesigned the home screen with a wallpaper, clock, date, greeting and search box, all on clear glass. Recent History and Bookmarks stay where they were.
- Added Settings, Home Screen. Pick a new nature photo every day, one of 20 photos, your own picture or a color, choose a clock style, and turn each part on or off.
- Added a choice to keep the address bar at the top, under Settings, Appearance. It shrinks to a thin strip when you scroll. Bottom is still the default.
- Added a question before anything is deleted. Single deletes can skip it. Deleting everything always asks.
- Added Delete All to History and Downloads.
- Fixed the keyboard closing right after it opened on some sites, such as Google's AI search.
- Fixed the address bar riding on top of the keyboard while typing in a page.
- Fixed the floating bar covering a site's own bottom bar, such as the one on X. The site's bar now sits above it.
- Rebuilt the movement in and out of settings pages. Pages slide in, and follow your finger as a rounded card when you swipe back.
- Fixed settings losing what you had typed when a phone turns or unfolds.
- Changed every AI feature, such as Tidy Tabs and Summarize Page, to the Ventus AI icon.

## 1.0.0 - 2026-12-24

The first public release.

- Added AI search. Browse for Me is a row in the address bar's list that answers with a full results page: pictures, sections, tables, sources and related searches.
- Added AI providers under Settings, AI: ChatGPT plans, OpenAI, Claude, Gemini, OpenRouter, Ollama and compatible services. Keys stay encrypted on the phone.
- Added the Device Posture API, so sites can adapt to a phone that is folded partway. Style sheets from another site that doesn't share them are left alone.
- Added updates inside the app. New versions download in the background, and Ventus asks before it restarts. Beta versions are optional.
- Rebuilt the bar as three floating pieces of glass: tabs, address and new tab. They shrink into one small capsule when you scroll down.
- Added the Glass style to bars, menus and sheets, with settings for opacity and blur. The bar turns light or dark to suit the page behind it.
- Replaced the icons with the set Ventus uses on the desktop, and restyled the switches and sliders.
- Changed the default colors to neutral surfaces with a blue accent. A color you pick tints buttons and links, not the glass.
- Fixed slow, uneven movement when the address bar opened and the keyboard came up.
- Started the Android app from Ardia's open-source code, without its desktop, iPhone and website parts.
- Reduced the Rust workspace to the crates the Android app uses.
- Wrote the documentation for Ventus Mobile.
- Gave the app the Ventus name, logo, colors and links. It installs as a new app, next to earlier test builds.
- Added the Ventus account. Bookmarks, history, settings and your profile sync with Ventus on the desktop, and open tabs sync between phones and tablets.
- Redesigned settings, menus, the library and the first-run screens.
- Added a color backdrop to the tab view and start page, and bookmark tiles to the start page and search.
- Turned off usage reporting.
