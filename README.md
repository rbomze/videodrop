# VideoDrop

Send a video link from your phone or browser to your Android TV, and it opens in the right streaming app: SmartTube, ZDF, ARD, arte, Disney+, Prime Video, or any other app you add.

```
 ┌───────────────────────┐
 │ Phone: share a link   │──┐
 │  VideoDropper         │  │   HTTP(S) POST            ┌───────────────────┐     ┌──────────────────┐
 └───────────────────────┘  ├─────────────────────────▶ │  TV: VideoDrop    │────▶│ SmartTube, ZDF,  │
 ┌───────────────────────┐  │   on your local network   │  picks the app by │     │ ARD, arte,       │
 │ Firefox / LibreWolf   │──┘                           │  the link         │     │ Disney+, …       │
 │ Chrome / Chromium     │                              └───────────────────┘     └──────────────────┘
 └───────────────────────┘
```

Everything stays on your own network. There is no cloud service and no account.

VideoDrop is the enhanced successor of [S-Tube Drop](https://github.com/rbomze/stubedrop), which only opened YouTube links in SmartTube. It keeps that idea and extends it to any streaming app on the TV; the old repository stays as it was.

## What's in this repository

| Folder | What it is | Version |
|---|---|---|
| [`android_drop/`](android_drop) | **VideoDrop**: runs on the TV, receives links and opens each one in the matching app (`com.rbomze.videodrop`) | 0.3 |
| [`android_dropper/`](android_dropper) | **VideoDropper**: Android phone app; share a link to it and it goes to the TV (`com.rbomze.videodropper`) | 0.3 |
| [`firefox_extension/`](firefox_extension) | **VideoDropper** for Firefox / LibreWolf: a toolbar button that sends the current page | 0.15 |
| [`chrome_extension/`](chrome_extension) | The same for Chrome, Chromium, Brave and Edge (Manifest V3) | 0.14 |

You need VideoDrop on the TV plus at least one dropper. Any other client works too (see [Protocol](#protocol)), for example the [HTTP Shortcuts](https://http-shortcuts.rmy.ch/) app or `curl`.

## Features

- **Any app, one list.** The apps VideoDrop can open are defined in a JSON file, [`services.json`](#services): a name, the app's package ids, and the link patterns it handles. A link is matched against the services in order and handed to the first match.
- **Auto-detects the installed app.** A service may list several package ids (for example the F-Droid and Play Store builds of SmartTube). The first one installed on the TV is used, with no manual setting.
- **Privacy: tracking parameters are removed.** Before a link is matched or opened, parameters such as `utm_*`, `fbclid`, `si` and `sharesource` are stripped from it (the list is `stripParams` in `services.json`).
- **Optional rewrite rules per service.** A service can change the link before the app gets it: add an autoplay flag, or turn it into the internal link its app expects. The built-in arte service uses this to start playing right away.
- **Two tabs on the TV.** *Config* holds the settings, the TV's address and the latest drops. *Services* lists every service with its status (installed / not found); select one to see its package and the links it opens. Inside the details the tab reads "◀ Services" and has the focus, so one press (or the remote's Back key) returns to the list.
- **Droppers are not picky.** They only pull the link out of whatever text an app shares ("I thought you might like … https://…") and send it. The TV decides what to do with it.
- **A remote control on the phone.** VideoDropper has a **Remote** tab: what is playing (app, title), a progress bar you can drag to seek, play/pause, stop, previous/next, ±10 seconds, the TV's volume (also with the phone's volume buttons) and a button to send the link from the clipboard. It talks to the TV over a WebSocket on the same port and is connected only while the tab is in front. Progress and seeking need the **Notification access** permission on the TV; the buttons and the volume work without it. What a button does is up to the playing app.
- **Skins for the remote.** The look of the Remote tab is a *skin*, chosen in the **Config** tab under *Remote skin*: **Classic** (round keys on a dark body) and **Retro (LED)**, an 80s remote with red glowing seven-segment digits, an LED progress bar, a scrolling title, neon-outlined keys and a flashlight key. A skin is one small class (`RemoteSkin`) that draws from what the TV reported (`RemoteModel`) and presses keys through `RemoteActions`, so adding another is a single file plus one line in the list.
- **POST only for links.** The link is the request body (no URL-escaping) and the password is the `X-Token` header, so neither ever appears in a URL.
- **HTTP and HTTPS on one port.** The TLS certificate is generated on the TV when the app first runs; its private key never leaves the device.
- **Brute-force protection:** 3 wrong passwords within 60 seconds silently block that IP address for 4 minutes.
- **Connection limits:** at most 24 open connections (8 per IP address), 10 seconds to complete a request, and four remote sessions.
- **Privacy:** VideoDrop keeps the latest drops in memory only, and shows only the domain of each link (`www.zdf.de/...`), never the path or query. Nothing is written to disk, and it is cleared when the app stops.
- **Extensions only act on known sites.** The toolbar button and the right-click entry work on the sites of the built-in services (YouTube, ZDF, ARD, arte, Disney+, Netflix, Prime Video); everywhere else the button is grey. A setting in the extension's preferences, **Enable on all websites**, switches that off. The site list is in `common.js` (`SITES`) and has to be kept in step with `services.json`.
- **Test link:** sending `testurl` instead of a link checks the connection, password and certificate without opening anything.

## Installation

### From a release

Download the files from the latest release of this repository:

| File | Install on |
|---|---|
| `video_drop.apk` | the TV |
| `video_dropper.apk` | your phone |

- **Phone:** download `video_dropper.apk` on the phone and open it. Android asks once to allow installing apps from this source (your browser or file manager); allow it.
- **TV:** Android TV has no easy way to open a downloaded file, so pick one of these:
  - `adb install -r video_drop.apk` from your computer (see [Installing over adb](#installing-over-adb)).
  - Copy the file to a USB stick and open it with a file manager app on the TV.
  - Use a sideloading app on the TV, such as *Downloader*.
- **Firefox / LibreWolf:** install the extension from Mozilla: <https://addons.mozilla.org/en-US/firefox/addon/s-tube-drop/> (the listing still carries its old name, *S-Tube Drop*).
- **Chrome / Chromium / Brave / Edge:** the extension is not in the Chrome Web Store. Load it as an unpacked extension: open `chrome://extensions`, switch on **Developer mode**, click **Load unpacked** and pick the `chrome_extension` folder (from a clone of this repository, or unzipped from a zip attached to the release). It stays installed across restarts.
- **Optional check:** compare the file's SHA-256 (`shasum -a 256 video_drop.apk`) with the checksums in the release notes.

The APKs are signed with a personal key and are not on Google Play. A build you make yourself is signed with your own key, so it cannot be installed over a release build (or the other way round) without uninstalling first.

This app has a new package id. If you used the earlier *S-Tube Drop* apps (`com.stubedrop`, `com.stubedrop.sender`), they stay installed next to it; uninstall them when you no longer need them. The new apps start with their own settings and a new certificate, so enter the address and password again and trust the certificate once.

### Building it yourself

See [Building from source](#building-from-source) below. It needs JDK 21, Gradle and the Android SDK, and takes a few minutes.

## Setup

### 1. VideoDrop on the TV

1. Install `video_drop.apk` on the TV (see [Installation](#installation)).
2. Open **VideoDrop** on the TV. Set a port and a password, and select **Save & (re)start**, or press Enter on the on-screen keyboard after typing one: the new value is then applied and the server restarts by itself.
3. Two buttons to the right of **Stop** show the permissions VideoDrop asks for. Each is orange with a black cross until it is granted, then grey with a green tick; pressing one opens Android's settings screen for it.
   - **Grant background permission** (then **✔ Background**): allow **Display over other apps**. Android needs this to let a background app open other apps.
   - **Grant notification permission for remote** (then **✔ Remote**): allow **Notification access**. The phone's remote control needs this to show what is playing and to seek (VideoDrop never reads notifications). If your TV hides that screen, or its switches can't be reached with the TV remote's arrow keys, enable it from a computer: `adb shell cmd notification allow_listener com.rbomze.videodrop/com.rbomze.videodrop.MediaListenerService`.
4. Open the **Services** tab: each service shows whether its app is installed or not found.
5. Give the TV a fixed IP address in your router, or the droppers stop working when it changes.

The **Config** tab shows the TV's address, the certificate fingerprint and the latest drops. If your router's DNS has a name for the TV, it is shown under the address (for example `sonytv.lan:8765`); you can enter that name instead of the IP in the droppers. The certificate trust in the VideoDropper app is kept per address, so after switching between the IP and the name you confirm the fingerprint once more.

### 2a. Phone: VideoDropper

1. Install `video_dropper.apk` on the phone. The easy way: on the TV's **Config** tab, scan the left QR code (the one with the phone icon). It opens the download of the newest VideoDropper (`https://github.com/rbomze/videodrop/releases/latest/download/video_dropper.apk`).
2. Set it up, either:
   - **with the QR code (easiest):** on the TV, open the **Config** tab: the right QR code (the one with the wrench icon) is the setup code. Scan it with the phone's camera (or any QR scanner) and open the link. VideoDropper asks **Set up this TV?**; tap **Set up**. This fills in the address (the router's name for the TV if it has one, otherwise the IP), the port and the password, and trusts exactly the TV's certificate (its fingerprint is in the code), so there is nothing to type or compare; or
   - **by hand:** open VideoDropper, enter the TV's **IP address**, **port** and **password** (leave **HTTPS** on), tap **Trust certificate…**, compare the fingerprint with the one shown on the TV, and confirm. This is needed once for each address.
3. Tap **Test connection**; it should say *Connected*.
4. In any app (Disney+, ZDF, ARD, a browser, …) tap **Share** and choose **VideoDropper**. The video opens on the TV. There are two share targets: **VideoDropper** sends the link silently (a short message on the phone), **VD+Remote** does the same and, once the TV has accepted the link, brings the app to the front on the Remote tab so you can control what you just sent.
5. VideoDropper opens on its **Remote** tab once the TV is set up (on **Config** until then). Use it to pause, seek, skip and change the volume of whatever is playing; the phone's volume buttons control the TV's volume while the tab is open. Leaving the app disconnects the remote.

The QR code contains the password, so show it only to people you trust. It is a link of the form `videodrop://setup?h=<host>&p=<port>&t=<password>&f=<certificate fingerprint>`. The fingerprint comes from the TV's own screen, so VideoDropper accepts only that certificate and refuses any other one. Any app or web page can open such a link, so VideoDropper saves nothing until you confirm. The browser extensions have no QR setup.

### 2b. Browser: Firefox / LibreWolf extension

1. Install the extension (see [Installation](#installation)). It needs Firefox 140 or newer (142 on Android); LibreWolf follows Firefox.
2. Open its **Preferences** (in `about:addons`) and enter the TV's IP address, port and password. HTTPS is on by default.
3. Click **Trust certificate…**, accept the browser's certificate warning once, come back and click **Test connection**.
4. Open a video page and click the toolbar button, or right-click a link and choose **Send to TV**. This works on the sites VideoDrop knows; to use it on any other site, switch on **Enable on all websites** in the preferences.

### 2c. Browser: Chrome / Chromium / Brave / Edge extension

1. Load the `chrome_extension` folder (see [Installation](#installation)) and pin the droplet from the puzzle-piece **Extensions** menu so the button is always visible.
2. Open the extension's **Preferences** (right-click the button → *Options*) and enter the TV's IP address, port and password. HTTPS is on by default.
3. Click **Trust certificate…**. The browser shows a *Your connection is not private* page: click **Advanced**, then **Proceed to … (unsafe)**. Come back and click **Test connection**.
4. Open a video page and click the toolbar button. This works on the sites VideoDrop knows; to use it on any other site, switch on **Enable on all websites** in the preferences.

Chrome remembers your *Proceed* decision only for a limited time. If sending later fails with a certificate message, repeat step 3.

### 2d. Anything else

Use HTTP Shortcuts, a script, or `curl`: see the protocol below.

## Services

`services.json` lists the apps VideoDrop knows. It is bundled in the app: [`android_drop/app/src/main/assets/services.json`](android_drop/app/src/main/assets/services.json). It covers SmartTube, ZDF Mediathek, ARD Mediathek, arte, Disney+, Prime Video and Netflix. There is no way to change it on the TV; to add or fix a service, send a pull request that edits this file (see below), and install the new build of VideoDrop.

```json
{
  "stripParams": ["utm_*", "fbclid", "gclid", "si", "sharesource", "ref", "referrer"],
  "services": [
    {
      "name": "SmartTube",
      "apps": ["app.smarttube.fdroid", "com.teamsmart.videomanager.tv"],
      "patterns": ["https?://(www\\.|m\\.|music\\.)?(youtube\\.com|youtu\\.be)/.*"]
    },
    {
      "name": "arte",
      "apps": ["tv.arte.plus7"],
      "patterns": ["https?://www\\.arte\\.tv/.*"],
      "rewrite": [
        { "match": "(https?://www\\.arte\\.tv/[^?#]*)(?:[?#].*)?", "to": "$1?action=play" }
      ]
    }
  ]
}
```

| Field | Meaning |
|---|---|
| `stripParams` | Top level. Query parameters removed from **every** link first (before matching and rewriting), for privacy. Names are case-insensitive; a trailing `*` matches any ending (`utm_*`). Everything else in the link is left as it is |
| `name` | The name shown in the tab and in messages |
| `apps` | Package ids to try, in order. The first one that is installed (and can open the link) is used |
| `patterns` | Java regular expressions. A link belongs to the service if it matches one of them **completely** (case-insensitive). Services are checked in file order |
| `extras` | Optional text extras added to the intent that opens the app, e.g. `{"source": "30"}`. Some apps only read the link when an extra like this is present (Netflix does) |
| `rewrite` | Optional list of rules, applied in order to the cleaned link. If `match` matches the whole link, the link is replaced by `to` (`$1`, `$2` … are the groups of `match`); a rule that doesn't match does nothing. Use it for an autoplay flag, a start time, or an app's internal link |

Notes:

- **Contributing a service.** Add an entry to `services.json`, test the link as shown below, and describe in the pull request which app and which kinds of link you checked.
- **Finding what an app needs.** If an app opens its home page instead of the link, compare with a working launch, as for Netflix: `adb shell am start -a android.intent.action.VIEW -d <link> -e <key> <value> -n <package>/<activity>`, and look for the extra that makes the difference. For apps that publish a media session, `adb shell dumpsys media_session` shows whether playback started.
- **Autoplay and start time.** These depend on the app. arte plays a video right away when its link carries `?action=play` (found in the app and tested on a TV). Time indexes: YouTube links keep their `t=` parameter (it is not stripped), which SmartTube may honour; this has not been tested. For other apps a rule can pass along whatever parameter the app understands, once someone has found out which.
- **Anchor patterns on the host.** `https?://www\\.zdf\\.de/.*` is safe; a pattern like `.*zdf\\.de.*` would also accept `https://evil.example/?zdf.de`. Only links that match a pattern are ever opened.
- **Finding the package id and testing a link** (with adb connected to the TV):

  ```sh
  adb shell pm list packages | grep -i zdf
  adb shell cmd package resolve-activity --brief -a android.intent.action.VIEW \
      -p com.zdf.android.mediathek -d 'https://www.zdf.de/play/serien/x/y-100'
  ```

  If this prints an activity, the app accepts that kind of link. *No activity found* means it doesn't (or needs a rewrite).
- **An app can be installed but not ready.** An app archived by Google Play is only a small stub with no link handling. VideoDrop then answers *cannot open this link*; open the app once from the launcher to restore it.
- **What has been checked.** On a Sony Bravia TV, Android resolves links of the shapes below to the matching app: ZDF (`zdf.de/play/…`, `/video/…`, `/shows/…`), ARD (`ardmediathek.de/video/…`), arte (`arte.tv/<lang>/videos/…`), Disney+ (`disneyplus.com/browse/entity-…`) and Prime Video (`watch.amazon.<tld>/detail?gti=…`, `app.primevideo.com/…`). Whether the app then plays that exact title is up to the app. Tried on the same TV: ZDF, ARD, arte, Netflix and Prime Video start playing; Disney+ only opens the title's page (no autoplay). Disney+ has `/play/<id>` links, but they need a media id that Disney+ share links (`/browse/entity-…`) don't contain: with the entity id the app answers *The requested media is not available (Error Code 41)*, and query parameters like `?autoplay=true` or `?action=play` change nothing. Disney+ ignores a link that is sent while it is open on its home screen; restarting the app for every link fixes that, but shows its splash screen each time, so VideoDrop does not do it. Open a link when Disney+ is closed or on another page. Netflix only reads a link when the launch intent carries the extra `source=30` (without it, it opens its home page), and it plays `/watch/<id>` links, so its entry has an `extras` setting and a rule that turns `/title/<id>` into `/watch/<id>`. A profile has to be chosen in Netflix first: after a cold start it asks which profile to use and drops the link. Prime Video: a share link (`app.primevideo.com/detail?gti=…`) only opens the title page, but the same `gti` on `/watch` plays, so its entry has a rule that turns `/detail?gti=…` into `/watch?gti=…` and drops the other parameters. Prime Video asks which profile to use on every start; the title opens or plays once one is chosen, and the film begins with Prime's own ads. `?autoplay=1` and `?autoPlay=1` on the detail link did nothing. Ordinary Prime Video web links (`www.amazon.de/dp/…`) are not accepted by the TV app, so they are not in the built-in list.

## Protocol

VideoDrop answers on one port, for both `http://` and `https://`. The only request that opens something is a `POST`: the link is the body, the password is the `X-Token` header.

```sh
curl -k -X POST https://TV-IP:8765/ \
     -H 'X-Token: changeme' \
     -H 'Content-Type: text/plain' \
     --data 'https://www.zdf.de/play/serien/die-rosenheim-cops-104/unterstuetzung-fuer-grasegger-100'
```

The body is the bare link, in UTF-8, up to 4096 bytes. No escaping is needed.

**Responses**

| Status | Body | Meaning |
|---|---|---|
| `200` | `ok <service>` | The link was handed to that service's app |
| `200` | `ok` | The `testurl` check succeeded (nothing was opened) |
| `403` | `bad password` | Wrong password (counts towards the block) |
| `404` | `unsupported link` | No service matches the link (does not count towards the block) |
| `422` | `cannot open this link: <service>` | The app is installed but doesn't handle this link |
| `503` | `not installed: <service>` | None of the service's apps is installed |
| `500` | `launch failed: <service>` | Android refused to start the app; check the overlay permission |
| `405` | `method not allowed` | Any method other than `POST`, `GET` or `OPTIONS` |

A `GET` never opens anything: it returns a short static page, so that a browser can open the TV's address once and accept the certificate. `OPTIONS` is answered for browser extensions (CORS).

### Remote control (WebSocket)

The same port also speaks WebSocket (over `https://` or `http://`), with the same password. Open it with a normal WebSocket handshake: `GET /` with `Upgrade: websocket`, `Connection: Upgrade`, `Sec-WebSocket-Key`, `Sec-WebSocket-Version: 13` and the password in the **`X-Token` header** (a wrong password gets `403` and counts towards the block; at most four sessions at once, otherwise `503`). Messages are JSON text; each command gets one answer. The TV sends a hello first (`{"type":"hello","app":"VideoDrop","protocol":1}`) and pings after 20 s of silence, so a client has to answer pings (any WebSocket library does) or it is dropped after about 40 s. Messages are limited to 16 KB.

| Command | What it does | Answer |
|---|---|---|
| `{"cmd":"play"}`, `pause`, `toggle`, `stop`, `next`, `prev`, `ff`, `rew` | Sends that media key to the app that is playing | `{"type":"ack","cmd":"…"}` |
| `{"cmd":"volume","delta":1}` | Volume up (or `-1` down), up to 10 steps | `{"type":"volume","level":n,"max":100,"muted":false,"fixed":false}` |
| `{"cmd":"volume","set":40}` | Volume to 40 percent | the same `volume` answer |
| `{"cmd":"mute"}` | Toggles mute | the same `volume` answer |
| `{"cmd":"state"}` | The current volume | the same `volume` answer |
| `{"cmd":"playback"}` | What is playing now | `{"type":"playback","access":true,"active":true,"app":"ARTE","title":"…","subtitle":"…","state":"playing","pos":123000,"dur":3003680,"canSeek":true}` (times in ms; with `access:false` or `active:false` the other fields are missing) |
| `{"cmd":"seek","pos":120000}` | Seeks to 2:00 | the `playback` answer |
| `{"cmd":"skip","delta":-10000}` | Seeks relative to now (here 10 s back) | the `playback` answer |
| `{"cmd":"ping"}` | Keep-alive | `{"type":"pong"}` |

While a session is open, the TV also **pushes** the `volume` message whenever the volume changes (also when it is changed with the TV's own remote), and the `playback` message whenever something changes (play/pause, title, a seek or other jump of the position). While it plays the TV sends nothing: a client runs the clock itself, from the `pos` of the last message, and needs no further updates to draw a progress bar. `state` is `playing`, `paused`, `buffering`, `stopped` or `other`. Position, title and seeking come from the playing app's media session and need **Notification access** for VideoDrop (see below); without it the hello carries `"access":false` and the media keys and the volume still work.

What a media key does is up to the playing app: for example arte jumps about 15 s forward on `ff` and treats `stop` like `pause`, and `next` does nothing there. While muted, `level` is the level from before the mute (Android itself reports 0 then). `fixed` is true when the TV's volume is fixed (for example with an external amplifier), then the volume commands have no effect.

`-k` is needed because the certificate is self-signed. Use plain `http://` to skip TLS entirely, at the cost of sending the password in clear text on your network.

## Security notes

- The password is a shared secret, not user accounts. Change `changeme`.
- Use HTTPS if anyone else is on your network. The certificate is self-signed, so trust is established by comparing its SHA-256 fingerprint once: the Android app pins it, and the extensions rely on the browser's certificate exception.
- VideoDrop only opens links that match a pattern in `services.json`, and only in the apps listed there. It never opens arbitrary addresses or files.
- If you reinstall VideoDrop after clearing its data, it makes a new certificate. The droppers will warn that the certificate changed; trust it again.
- Do not expose the port to the internet.

## Building from source

Requirements: **JDK 21** (newer JDKs are too new for this Gradle version), **Gradle 8.14** and the Android SDK (compile SDK 35). The repository has no Gradle wrapper.

Both apps are signed with the same keystore, which is deliberately not in the repository. Create your own:

```sh
keytool -genkeypair -v -keystore android_drop/videodrop.jks -alias videodrop \
        -keyalg RSA -keysize 2048 -validity 10000
```

Then create `android_drop/keystore.properties` and `android_dropper/keystore.properties` (both are git-ignored):

```properties
storeFile=videodrop.jks                      # in android_dropper: ../android_drop/videodrop.jks
storePassword=…
keyAlias=videodrop
keyPassword=…
```

Point each app at the Android SDK with `local.properties` (`sdk.dir=/path/to/Android/sdk`), then build:

```sh
cd android_drop && gradle assembleRelease      # app/build/outputs/apk/release/video_drop.apk
cd ../android_dropper && gradle assembleRelease  # ... /release/video_dropper.apk
```

Keep the keystore safe: an app can only be updated in place if it is signed with the same key.

### Installing over adb

```sh
adb connect TV-IP:PORT          # wireless debugging; the port changes, check the TV's developer options
adb install -r video_drop.apk   # the file from the release; for your own build use
                                # android_drop/app/build/outputs/apk/release/video_drop.apk
```

On the TV, wireless debugging is under Settings → Device Preferences → About → tap *Build* seven times, then Developer options → Wireless debugging. The menu names differ between TV makers.

## Installing the extension from source

The extension is plain JavaScript: there is nothing to build, only to package.

```sh
cd firefox_extension && zip -r ../videodropper-firefox.xpi . -x '.*'
```

Release Firefox and LibreWolf only keep extensions that Mozilla has signed:

- **Try it:** open `about:debugging#/runtime/this-firefox` → **Load Temporary Add-on…** and pick `firefox_extension/manifest.json`. It disappears when the browser restarts.
- **Keep it:** sign it as an *unlisted* add-on on [addons.mozilla.org](https://addons.mozilla.org/developers/) (free, automated), download the signed `.xpi` and install it from `about:addons` → gear icon → **Install Add-on From File…**. Raise `version` in `manifest.json` for every new upload.

## Installing the Chrome extension from source

There is nothing to build. Use **Load unpacked** on the `chrome_extension` folder (see [Installation](#installation)), or pack it for sharing:

```sh
cd chrome_extension && zip -r ../videodropper-chrome.zip . -x '.*'
```

The Chrome Web Store needs a developer account (one-time fee) and a review. The Chrome version has no right-click entry on links: Chrome does not apply your certificate exception to a service worker's own requests, and the right-click path would have needed one.

## Troubleshooting

| Symptom | Likely cause |
|---|---|
| Dropper or extension says *not reachable* | The TV is off, VideoDrop isn't running (open it once after an update), the IP or port is wrong, or the phone is on a different network |
| *The TV rejected the password* | The password differs from the one in VideoDrop. After 3 attempts that IP is blocked for 4 minutes |
| *Certificate not trusted yet* / *changed* | Tap **Trust certificate…** again. This is needed once per address, and again if the TV's certificate was regenerated |
| *The TV has no app for this link* | No service in `services.json` matches the link. Add one by pull request (see [Services](#services)) |
| *… is not installed on the TV* | None of the service's package ids is installed. Install the app, or add its package id to the service |
| *… on the TV cannot open this link* | The app is installed but doesn't handle that kind of link, or it is an archived stub (open it once from the launcher). Test with `cmd package resolve-activity` as shown under [Services](#services) |
| The TV answers `ok`, but nothing opens | The **Display over other apps** permission is missing |
| The extension's button is grey | The page isn't on the list of known sites, or isn't a web page (for example the new-tab page). Switch on **Enable on all websites** in the preferences to allow every site |
| Chrome: no button in the toolbar | Pin it from the puzzle-piece **Extensions** menu |
| Chrome: *not reachable* although the TV is on | The *Proceed* decision for the certificate expired: open Preferences, click **Trust certificate…** again |

## Project layout

```
android_drop/       Java, no AndroidX: foreground service, raw HTTP server, TLS via SSLEngine,
                    services.json (app/src/main/assets), Config and Services tabs
android_dropper/    Java, no AndroidX: share target, settings screen, certificate pinning
firefox_extension/  Manifest V3: background event page, popup, preferences page
chrome_extension/   The same for Chrome: background service worker
```

Both Android apps build their screens in code and have no dependencies beyond the Android SDK.

## Licence

VideoDrop is free software, licensed under the **GNU General Public License, version 3 or (at your option) any later version** (`GPL-3.0-or-later`). The full text is in [`LICENSE`](LICENSE).

Copyright (C) 2026 rbomze

You may use, study, change and share it, including selling copies, as long as everyone who gets a copy, changed or not, also gets the source code and the same rights under the same licence. There is no warranty.
