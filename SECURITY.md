# Security

Please don't describe a vulnerability in a public issue.

## Reporting

If the Security tab of this repository shows a "Report a vulnerability" button, use it. Otherwise, open an issue that asks for a private contact and leave out the details. A maintainer will reply with a way to send them.

Include in your report:

- What the problem is and what an attacker could do with it
- Steps to reproduce it, or a page that triggers it
- The commit or app version, the phone, and the versions of Android and Android System WebView

Give us a reasonable amount of time to release a fix before you publish anything.

## Supported versions

Fixes go to the `main` branch and into a new release. Only the latest release gets them, and Ventus offers it as an update.

## What to look at

These areas handle untrusted input or private data:

- Scripts the app adds to web pages, and the messages they send back
- Links and files received from other apps
- Site permissions for camera, microphone and location
- Downloads and in-app updates
- Ventus account sign-in, and what is saved to the account
- Saved passwords, sync keys and the recovery phrase
- Anything that could leave traces of an incognito tab

Web pages are rendered by Android System WebView, which Google updates separately. Report a flaw in the rendering engine itself to the [Chromium project](https://www.chromium.org/Home/chromium-security/reporting-security-bugs/).
