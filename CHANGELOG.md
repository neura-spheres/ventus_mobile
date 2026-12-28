# Changelog

Changes that matter to people who use or build Ventus Mobile. Dates are written as `YYYY-MM-DD`.

## Unreleased

- Fixed ads that open in a new tab. The blocker now uses the popup rules in its filter lists, which it used to skip. A tab that turns out to be an ad closes by itself, also after a redirect, and leaves nothing in History or Archive.
- Added support for the rules that stop a website from opening ad windows at all (`no-window-open-if` in uBlock filters).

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
