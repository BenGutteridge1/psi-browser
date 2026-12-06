# Psi

A private, good-looking browser for Android, built on Firefox's engine (GeckoView).

Psi keeps normal browsing quick and clean, and keeps private browsing properly separate: private tabs live in their own space, locked with your fingerprint, and go through Tor.

## Features

**Browsing**
- Firefox's engine with strict tracking protection, Global Privacy Control, and encrypted DNS for normal tabs.
- A floating or docked toolbar that shrinks as you scroll; swipe the bar to switch tabs, or past either end for a new one.
- Compact, Regular and Large sizes that scale the whole interface.
- Themes, with an icon that follows your phone's themed icons.
- Tab overview with drag to reorder, pull down to reload, find in page and reader view.
- Opens links in the apps that own them (asks first by default).
- Answers cookie banners for you: essential cookies only (default), accept all, or leave them to you.
- Can open straight to the keyboard when you open Psi.

**Private tabs**
- A separate space with its own cookies and storage, sealed and locked with your fingerprint or PIN.
- Routed through Tor, through Tor with a Snowflake bridge, or with encrypted DNS only.
- Sign-ins can be remembered until you burn them, or cleared at every lock.
- The fire button deletes every private tab and its data at once.
- Kept out of screenshots and the app switcher unless you allow them.

**Video**
- Psi's own player controls on page videos, with fullscreen gestures, chapters and quality switching.
- Picture in picture, playback with the screen off, and lock-screen controls with artwork.
- Turn the phone sideways to go fullscreen.

**Helpers**
- Translate a selection with your own DeepL key, or a whole page on the phone (Firefox's translation engine).
- Downloads, site permissions and a site shield that shows what your network can see.
- QR code scanner (on the phone, no Google services).
- Firefox extensions from addons.mozilla.org, including Bitwarden.
- Works with password apps through Android autofill: fill and save logins and use passkeys with the Bitwarden app, with its fingerprint unlock.
- Send to Mac: pair once with Phi+ on your Mac and send tabs either way over your Wi-Fi, with no account and nothing leaving your network.

## Install

Download the APK from [Releases](../../releases) and open it on your phone. You may need to allow installs from your browser or file manager.

- Android 10 or newer, 64-bit ARM (`arm64-v8a`) phones.
- Releases are signed with this certificate (SHA-256):
  `3F:A2:6F:E7:7B:CA:4B:BD:13:90:EF:81:5A:6F:B8:1A:B5:70:F3:EA:30:4E:BD:F6:AA:F1:03:D5:40:49:54:C3`

## Build

You need JDK 17 and the Android SDK (platform 36).

```bash
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/`. Without a release key, the build is signed with your local debug key. To sign with your own key, put a `keystore.properties` file in `~/.psi-signing/` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. It's read from outside the project, so it never ends up in the repo.

Psi adds a small `windows` extension API to GeckoView at build time (`engine-patch/`), because Firefox extensions such as Bitwarden need it to find the current tab.

## Known limits

- The Bitwarden extension can't use its own biometric unlock on Android (it needs Bitwarden's desktop app). Use the Bitwarden app through autofill for fingerprint unlock.
- In the Bitwarden extension, "Unlock account" and "New login" in its in-page menu open inside Psi's Bitwarden sheet.
- Google locks SafeSearch in some countries for anyone it can't age-check, so signed-out private tabs may see it locked.
- Page translation downloads its language models from Mozilla the first time; Psi asks before doing that in a private tab.

## Licence

Psi is released under the [Mozilla Public License 2.0](LICENSE). It includes work by others under their own licences; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
