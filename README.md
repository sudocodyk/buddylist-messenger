# Buddy List

A nostalgic early-2000s desktop-messenger look (Windows 2000 / XP Luna / Danger-OS blue themes) for Android, working as a front end for **your own [BlueBubbles](https://bluebubbles.app) server** — so you chat with your real iMessage contacts.

> **Unofficial fan recreation.** Not affiliated with, endorsed by, or connected to AOL, Yahoo, Apple, or the BlueBubbles project. All artwork (icon, buddy figure, door, smileys) and all sounds are original and drawn/synthesized in this repo. No AOL/AIM logos, names or audio are used.

## Features
- Sign On window (server URL + password, "Save password", "Auto-login", optional "Trust self-signed certificate"). The password is stored with EncryptedSharedPreferences.
- Buddy List: collapsible groups (Buddies, Family, Co-Workers, your own), Recent Buddies, Chat Rooms (iMessage group chats), Offline. iMessage has no presence, so *Online* = they texted you in the last 30 min and *Away* = within 6 h (both adjustable in Setup).
- Per-buddy local "screen names", long-press to move buddies between groups.
- IM windows with tabs: red/blue names, optional timestamps, font / size / color / bold / italic / underline (local display only — buddies receive plain text), 16 drawn smileys, links, inline image thumbnails, "[File: name]" links, tapbacks / edits / unsends as grey notice lines, "is typing...".
- Away messages (`%n`, `%d`, `%t`) are **display-only**: nothing is ever auto-replied.
- Original door-open / door-close / IM-in / IM-out sounds (`tools/make_sounds.py`), sign-on/off alerts, optional notifications.
- Keyboard-first: Enter sends, Shift+Enter newline, Esc/Back closes, Ctrl+Tab switches tabs, arrows/Enter in the buddy list.

## Setup
1. **Run a BlueBubbles server on a Mac** that is signed into iMessage: follow <https://docs.bluebubbles.app/server/>. Grant the permissions it asks for (Full Disk Access, Accessibility). Enable the Private API if you want typing indicators/edits to work well (optional).
2. **Find the server URL.** In the BlueBubbles server app, the *Connection* screen shows the address: a LAN address (`http://192.168.x.x:1234`) or a proxy URL (ngrok / Cloudflare / Dynamic DNS). Proxy URLs can change when the server restarts — paste the new one here.
3. **Find the password.** It's the *Server Password* you set in the same BlueBubbles server settings.
4. Install the APK (see Releases), open **Buddy List**, enter the URL and password, and press **Sign On**.

## Build
```
gradle assembleDebug testDebugUnitTest
```
Kotlin + Jetpack Compose, OkHttp, socket.io-client, minSdk 26 / targetSdk 35. CI (`.github/workflows/build-apk.yml`) builds a debug APK on each push to `main` and publishes it as `BuddyList-debug.apk` on the `latest` release. The debug keystore in the repo is a throwaway public key so updates install over older builds.

Status: the BlueBubbles API shapes were checked against the server source, but the app has not yet been run against a live server.

## Credits
- [BlueBubbles](https://github.com/BlueBubblesApp) server API.
- Fonts: **Liberation Sans / Serif / Mono** (SIL Open Font License 1.1, copyright Red Hat / Google) — see `third_party/liberation/COPYRIGHT`.
- Libraries: AndroidX / Jetpack Compose, OkHttp, socket.io-client-java, Coil.
