# Epicormick

An Android tablet browser with tree-style tabs and a minimal, island-based UI, built on GeckoView (Firefox's engine).

The name comes from epicormic shoots: new growth from dormant buds on a trunk or branch.

Target device: Samsung Galaxy Tab S12 Ultra (arm64-v8a, Android 10 or later). No root, no telemetry, no analytics. See the [privacy policy](PRIVACY.md).

## Features

- **Your own certificate authorities** (off by default): trust the CAs installed in Android, and review a refused certificate against your root.
- **Tree tabs.** A link or selected text opened from a page becomes its child; a typed address, a bookmark or a history entry starts a new branch. Fold and unfold branches, drag to restructure, lock a tab or a branch, close a tab / a branch / all other branches, undo for every close, recently closed tabs. A magnifier at the top of the tree finds tabs by title, address or the text of their page, loaded or not.
- **Islands.** A pill (tab count, new tab, private mode, home, menu) and an address bar with the search engine, uBlock Origin shield, site permissions eye, connection lock, reader view, bookmark, copy-address, share and QR code buttons. Audio and video keep playing with the app out of sight, with media controls in the notifications. Tapping the address shows back, reload and forward under it.
- **Reader view**: the article alone, with text size, theme (auto, light, sepia, dark) and font, using Mozilla's Readability.
- **Site permissions**: location, camera, microphone, autoplay (blocked by default), protected content (DRM) and devices on your network, asked per site and remembered; the eye shows what a site may use (red while it uses the camera, microphone or location). No notifications.
- **Split view.** Two panes, each with its own pill and address bar. Portrait: horizontal separator; landscape: vertical. Drag the separator, double-tap to reset, long-press for close, swap panes and equal sizes.
- **Private tabs** behind a fingerprint or screen lock, kept apart from the normal tabs, with no history.
- **Speed dial, bookmarks and history.** Top-level folders show as titles with icons: the plain folder, a PNG or SVG picture, or an icon from an installed icon pack. Behind them, a faint tree filling the screen, or a picture of your own.
- **Sync and backup** (optional, off by default): bookmarks shared between devices, and each device's settings and
  user agents backed up with restore points, through Google Drive, pCloud or a folder on the device. Encrypted on the device
  with your password. A forgotten password cannot be recovered.
- **Ad blocking** with uBlock Origin (installed from addons.mozilla.org, not bundled).
- **Tracking protection** (Firefox's Enhanced Tracking Protection: off, standard, strict) and a lock panel with the connection, what was blocked and the parsed certificate.
- **Cover your tracks**: clear history, closed tabs, the download list, cookies and site data, cache and site
  permissions; clear one site (the current page's, or any site found with the magnifier) now or whenever the app
  closes; choose which cookies sites may keep.
- **Search engines**: Google (default for normal tabs) and DuckDuckGo (default for private tabs). The icon in the address bar switches engine for the tab.
- **Downloads** that survive a lost connection (resume), keep running with the app out of sight, and can be checked against a published checksum.
- **Page tools** in the menu: find in page (also Ctrl+F), translate this page, save as PDF, print, full-page screenshot, user agent (per tab, or remembered for a site and its subdomains), "Search in new tab" for selected text, downloads.
- **Start page** (bookmarks, the search engine's page or your own) and **passkeys** (partial: see the changelog).
- **Floating keyboards:** Epicormick tells the keyboard where the focused text field is, so that one which steps aside
  (such as [Adripio](https://github.com/tommahu-arch/Adripio)) can keep clear of it.
- **Default browser.** Epicormick handles web links; Settings opens Android's default apps screen to choose any browser.

## Install

Download `Epicormick-<version>.apk` from the Releases page and install it (`adb install -r --user 0 Epicormick-<version>.apk`; `--user 0` avoids One UI's Dual Messenger profile).

### Release signing certificate

SHA-256: `01:5C:94:CE:5A:8E:41:75:C5:1B:DA:14:A8:81:DF:17:13:18:BF:25:EA:C6:E6:89:D0:DF:63:EE:00:D4:30:05`

Verify with `apksigner verify --print-certs Epicormick-<version>.apk`.

## Build

JDK 17, Android SDK with platform 37.2 (`local.properties`).

```
./gradlew testDebugUnitTest assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease                      # signed if keystore.properties exists
```

Modules: `:core-tree` (pure Kotlin tab tree and its rules), `:engine` (GeckoView behind a small interface), `:app` (Compose UI, settings, persistence). See `CLAUDE.md` for the spec and the engineering rules.

## Changelog

### 0.0.37

- **Unrelated pages start a new branch**: a typed address or search, a suggestion, a history entry or a link from
  another app now opens a top-level branch. Links and selected text opened from a page stay its children. A tab made
  with `+` moves to the top level once you load an address or bookmark in it. Installed on the tablet as a debug
  build; not yet tried by hand.

### 0.0.36

- **Floating keyboards can keep clear of the field you type in:** Epicormick tells the keyboard where the focused
  text field is. With [Adripio](https://github.com/tommahu-arch/Adripio) 0.0.16 the floating keyboard moves off it.
  Tried by hand with a debug build; not yet in embedded frames, private tabs or on zoomed pages.

### 0.0.35

- **Install downloaded APKs**: opening an `.apk` in Downloads hands it to Android's installer. You first allow
  Epicormick to install apps (Settings > Downloads); Android still asks you to confirm each installation. Not yet
  tried by hand.

### 0.0.34

- **Swipe the address bar** to change tab: left to right goes to the next tab (a tab's children, then the next
  branch), right to left to the previous one. Not yet tried by hand.
- The tab tree opens at the current tab, unfolding its branch if needed, and draws the levels of a deep tree closer
  together so titles stay readable.
- Links that other apps send with a content type (such as `text/html`) can now be opened in Epicormick.

### 0.0.33

- **Your own certificate authorities** (optional, off by default): Settings > Certificates can make Epicormick trust
  the CAs you installed in Android, and lists them with their SHA-256 fingerprints. The certificate warning page has
  **Review certificate**: it shows the chain the site sent and checks a root CA file of yours against it before you
  install that root. Android does not let an app install a CA, so that last step is done in Android's settings.
  Tried on a Galaxy Tab S12 Ultra with a private root and intermediate.

### 0.0.32

- **Buttons under the address** (back, reload, forward, QR code) have a 1.5 dp outline in the accent colour, so they
  show over dark pages. Not yet tried by hand.

### 0.0.31

- **Clear address button:** always in the address bar, on phone and tablet; it empties the field and keeps the focus.
- **QR code** moved to the buttons under the address (back, reload, forward), on every width.
- **media3** libraries (pulled in by GeckoView) raised from 1.11.1 to 1.11.2. Built, unit tested and lint-checked;
  not yet tried by hand.

### 0.0.30

- **GeckoView 162.0.20261218144139** (Firefox 162.0.2, a point release of the engine in 0.0.29). Built, unit tested and
  lint-checked; installed on the tablet, not yet tried by hand.
- **Bookmarks in the address bar's suggestions:** while you type, matching bookmarks come first, marked with a star;
  a page that is both a bookmark and in the history shows once, as the bookmark. Not yet tried by hand.
- **Software dependencies:** the warning colour is now #DFC187.

### 0.0.29

- **uBlock Origin's "page blocked" screen now shows.** When uBlock blocks a whole page (a click tracker in an email
  link, for one) it cancels the request and moves the tab to its own warning screen. Epicormick ignored that move,
  so the tab stayed blank with nothing said. The screen names the filter and its list and offers Go back, Proceed
  and "Don't warn me again about this site". Seen on the tablet with a La Poste tracking link; Proceed took the tab
  on to the page. Not tried: the "don't warn me again" box and Go back.
- **Downloads keep running in the background on Android 17.** The download service was a data-sync service, which
  Android cuts off after a few hours a day (within seconds on Android 17). It is now a special-use service.
- **Download progress shows speed and time left,** in the downloads list and in the notification. Android 13 and
  later ask once, when a download starts, to allow notifications; a refusal is respected.
- **Checksum to verify while a download runs:** a running download's menu takes the hash from the download page
  (the hash, its line or a whole SHA256SUMS text). When the download ends the row says whether it matches, and warns
  not to use the file when it does not. Not applied to private downloads.
- **Software dependencies (⋮ menu), and a new About page.** The engine check moved here from About, and the libraries
  compiled into the app are checked against Google's Maven, Maven Central and JitPack repositories for a newer
  version, and against osv.dev for known vulnerabilities (only library names and versions are sent; when you open the
  screen if the last check is a day old, or when you press refresh; never in the background). The ⋮ entry shows a
  warning triangle while the engine is old or a library is vulnerable or has an unheld update. About is now a set of
  cards: icon and name, version, GitHub, licences, privacy policy, credits. Tried on the tablet: both screens, the
  check (it found a real vulnerability in the Guava version Epicormick was built with). Not tried: the links, the
  licences dialog.
- **Libraries raised.** Guava (fixes that vulnerability), Compose 1.13.1, activity-compose, core-ktx, ZXing 3.6.0,
  Google Play Services and other AndroidX libraries moved to their newest stable releases. The Kotlin standard
  library moved to 2.5.0 with the compiler. Built, unit tested and lint-checked; the app was exercised only as far as
  the two screens above, so report anything that misbehaves (sync, QR code, downloads, split view, passkeys).
- **Filter chips on Software dependencies:** All, Issues, and one chip per status, with counts.
- The three download changes were built and unit tested but not tried by hand.

### 0.0.28

- **Pages no longer hang when a site asks for a client certificate.** Some sites (carrefour.fr, for one) ask the
  browser for a TLS client certificate, optionally. The engine could not answer, so the tab stayed blank and loading
  for good. Epicormick holds no client certificates and now answers "none", as other browsers without a certificate
  store do. Tried on a phone, not yet on the tablet. A site that requires a certificate should show an error instead
  of waiting; that was not tried.

### 0.0.27

Downloads (0.0.25 and 0.0.26 were test builds, never published). Tried on the tablet with a large ISO: it downloads,
resumes after a lost connection, and the checksum matches.

- **A cut-off download no longer looks finished.** If the connection ends before the size the server promised, the
  download fails with "Incomplete: got X of Y bytes" instead of being saved as a damaged file.
- **Downloads keep running with the app out of sight.** A foreground service keeps the network while a download
  runs, with a progress notification and a Cancel button (private downloads name nothing). One new permission,
  granted without asking: foreground service for data transfer. On Android 13 and later the notification only shows
  once notifications are allowed for the app in Android's settings; the download runs either way.
- **Resume.** A failed or cancelled download shows Resume and goes on from the bytes already kept, if the server gave
  an ETag or Last-Modified (a file that changed on the server starts again). Downloads are written to the app's own
  storage and copied to the download folder when whole, which takes a moment and briefly needs twice the space. The
  kept bytes are never synced or backed up. Private downloads keep nothing to resume.
- **Verify checksum.** In Downloads, the menu of a finished file: paste the hash from the download page (or its line,
  or a whole SHA256SUMS text); MD5, SHA-1, SHA-256 and SHA-512 are told apart by length. The file is read on the
  device and compared.

### 0.0.24

- **Audio and video keep playing in the background.** Android cuts an app off from the network about a minute after
  it leaves the screen, which stalled streams for good. While a page plays, Epicormick now runs a media playback
  service, with a notification to pause and play (private tabs show "Media playing" only). It stays for 10 minutes
  after a pause; closing the app pauses. Two new permissions, both granted without asking: foreground service, and
  foreground service for media playback.
- **QR code** of the page's address, from a button after share, to open it on another device.

Built and unit tested; not yet confirmed by hand: playback with the app out of sight or the screen off, and scanning
the code.

### 0.0.23

- GeckoView updated to Firefox 162.0.1.
- **Error pages**: a page that does not load now says why (no internet, address not found, connection refused, timed
  out, certificate not trusted and so on), with "Try again". Before, nothing was shown.
- **Selected text in web pages** is highlighted in the same shade as in the address bar, and the handles take the
  accent colour, so the selection shows on dark pages. Form controls of pages that pick no colour take it too.
- **Tab tree**: no more fixed height; it grows with the tabs down to the bottom of the screen.
- **New default colours**: accent `#6BA57E`, address bar `#424F52`, private tabs `#75484A`, in light and dark.
  Colours you have chosen stay.

Error pages, selection colours and the taller tab tree were built and unit tested but not yet confirmed by hand.

### 0.0.22

- **Lock icon from Arcticons**: a closed padlock for a secure page, an open red one for a page that is not, instead
  of the emoji.
- **Save the certificate and its chain** from the panel the lock opens, as PEM files in the download folder. For the
  chain, Epicormick connects to the site once more (handshake only, nothing is sent) and Android completes it up to
  its trusted root. Tried on the tablet.

### 0.0.21

- **Search with Google Lens**: long-press a picture to look it up in Google Lens, in a new tab. Google fetches the
  picture from its web address (pictures built into the page cannot be searched). Tried on the tablet.

### 0.0.20

- **New bookmarks backdrop tree**: instead of the faded copy of the icon, a tree that fills the whole area. Its trunk
  rises from the bottom into a rounded crown of irregular, thin branches, some ending in small rings, with a pale
  shoot low on the trunk. Long-press empty space among the bookmarks to switch to a picture of your own or to no
  backdrop, as before.
- **Line icons from Arcticons** (CC BY-SA 4.0) for the uBlock shield, the search engines, bookmark, copy address,
  share, reader view, home and private tabs. The number of blocked requests now sits inside the shield instead of
  a badge over it.
- **Settings > Colours**: light, dark or follow Android; an accent colour; the address bar colour of standard and of
  private tabs (ten swatches or any #RRGGBB); "Restore default colours". Text in a coloured bar stays readable.
- **Fixed**: after Home, the tab kept the name of the page it left, and back and forward could not be reached from
  the address bar. Tabs showing the speed dial are now called "Bookmarks" in the tree.
- **Share to Epicormick**: links shared from other apps open in a new tab (the first link in shared text, else a
  search with the default engine).
- **Long-press on pictures, videos and sounds**: open in a new tab, save, copy the picture itself, copy the
  address, share (the picture itself, or the address). Every item of that menu, links included, has an icon.
- Tried on the tablet: the icons, the Home fix, sharing and the long-press menu. Not yet tried by hand: the backdrop tree's picture and "none"
  choices, most of the colour settings.

### 0.0.19

- **Bookmarks backdrop**: a very faint tree, drawn like the app icon, instead of plain black. Long-press empty space
  among the bookmarks to choose the tree, a PNG or SVG picture of your own (up to 5 MB, darkened so the bookmarks
  stay readable) or no backdrop. Kept on the device: not synced, not in the settings backup.
- Tried by hand: bookmarks open again after a fix during testing (the backdrop's long press took their taps).

### 0.0.18

- **Bookmark ribbon**: top-level folders are titles with icons instead of pills; the open one takes the accent
  colour, with a line under it.
- **Folder icons**: long-press a ribbon folder (the Bookmarks folder too) > Change icon: the plain folder, a PNG or
  SVG picture (up to 1 MB), or an icon from an installed icon pack (Nova/ADW format), with a search. The choice
  syncs; icon pack icons show on devices with the same pack, imported pictures only on the device they were
  imported on. SVG pictures are drawn with AndroidSVG 1.4 (Apache-2.0).
- Not yet tried by hand: all of the above.

### 0.0.17

- **Search inside pages**: the magnifier in the tab tree also finds tabs by the text of their page, under
  "Found in page", with the words around the match. Picking one opens the tab with Find in page on those words.
  Works for tabs that are not loaded: the text of each open tab's page is kept on the device until the tab closes
  (never for private tabs). Settings > Tab search turns it off and deletes the text; Cover your tracks' "Browsing
  history" clears it too. Tabs become searchable once opened with this version.
- **Split view**: long-press the separator for close split view, swap panes and equal sizes.
- The reader view extension (now 1.2) also sends the page text for the search.
- Not yet tried by hand: all of the above.

### 0.0.16

- **Cover your tracks** (menu, classic tabs): clear browsing data for the last hour, 24 hours, 7 days or everything:
  history, recently closed tabs, download list (files stay), cookies and site data, cached files, site permissions.
  The range applies to what the app keeps; the engine clears cookies, cache and permissions for all time.
- **One site's data**: in Cover your tracks and in the lock panel, clear a site's cookies, storage and cache, or
  have them cleared whenever Epicormick closes (also at the next start if the app was swiped away). The magnifier
  finds any site from your history, or takes one you type.
- **Cookies** in Settings: keep cross-site cookies apart (default), block cross-site cookies, or block all cookies.
  Part of the settings backup. The list of sites cleared on exit is not backed up yet.
- **Text size** on web pages: follows Android's font size, or a size of its own in Settings. Pinch zoom works on
  every page, also those that try to forbid it.
- Copy address has a chain-link icon.
- Not yet tried by hand: all of the above.

### 0.0.15

- **Reader view**: a book in the address bar on article pages (on a phone, in the buttons under the address). Text
  size, theme and font are kept. Uses Mozilla's Readability 0.6.0 (Apache-2.0), shipped unchanged.
- **Site permissions**: a card asks when a site wants your location, camera, microphone, protected content (DRM) or
  devices on your network; autoplay is blocked unless allowed for the site. The eye next to the uBlock shield is grey
  and struck through when nothing is allowed, white when something is, red while the camera, microphone or location
  is in use; tap it to change each permission. Menu > Site permissions lists every site, with a search box and the
  defaults. Remembered choices are part of the settings backup. Private tabs forget theirs when closed.
- **Page dialogs and pickers**: alerts, confirmations, sign-in boxes, lists, colour, date and time pickers, file
  upload, leave-page and resend-form confirmations, blocked pop-ups, sharing from a page.
- **Pull to refresh**: pull a page down from its top to reload it; pull the speed dial to sync bookmarks.
- **Address bar**: the reload button is gone. Tapping the address shows back, reload (stop while loading) and forward
  under it; Back and Forward left the menu.
- Icons for every entry of the tab tree's long-press menu.
- Tried by hand: page dialogs, site permissions (cards, remembered blocks, the eye, the manager, DRM on a demo page;
  Netflix still refuses Android browsers), tree menu icons on a tablet; reader view and the new address buttons on a
  phone. Not yet tried: the eye turning red, reader view and the new address buttons on a tablet, permissions in
  private tabs.

### 0.0.14

- Sync and backup through **pCloud**: sign in on pCloud's own page (shown in a private tab that keeps nothing);
  Epicormick gets access to its own folder only and keeps the access token on the device, encrypted. Turning sync off
  forgets it; the access can also be withdrawn in your pCloud account.
- Tried by hand: signing in, a sync and restoring settings through pCloud on a tablet. Not yet tried: a second device
  through pCloud.

### 0.0.13

- A bookmark's address can be edited: long-press it and choose **Edit** (name and address). Tried by hand.

### 0.0.12

- Sync and backup (Settings > Sync, off by default), through Google Drive or a folder on the device: bookmarks are
  merged between devices; settings and user agent rules are saved per device, with up to 30 restore points; the
  password can be changed. Everything is encrypted before it leaves the app (AES-256-GCM, Argon2id).
- Google Drive: the app can only see the files it creates. Signing in uses Google Play Services.
- Smaller bookmark tiles on the speed dial.
- New icon.
- Tried by hand: sync through Google Drive on a tablet and a phone; through a folder, bookmark changes both ways and
  restoring settings from either device; changing the password; passkeys (webauthn.io, Microsoft).
- Not built yet: pCloud, resetting a forgotten password, forgetting a device.

### 0.0.7

- A magnifier above the bookmark folders searches all folders, by name and address.
- On narrow screens (phones, narrow split panes) the address bar has its own row above the pill, and both are thinner.
  Reload, bookmark, copy and share appear under it when the address is tapped.
- Phones ask for the mobile version of sites by default; tablets for the desktop one (Settings > Websites).
- The search engine button shows the engine's own icon, fetched from its site.
- The pill's buttons have no background any more; only the address bar does.
- GeckoView updated to Firefox 162.

### 0.0.6

- Typing in the address bar lists matching pages from the history (searched on the device).
- A Settings tab shows a gear in the tab tree.

### 0.0.5

- The settings gear left the pill; Settings stays in the menu and now opens in its own tab.
- New button in the address bar to copy the page's address.

### 0.0.4

- Microsoft passkey sign-in: on login.microsoft.com only, a request listing more than 20 passkeys
  (more than the engine accepts) is passed on without the list. Tried by hand: sign-in works with
  KeePass2Android.
- Not supported: hardware security keys (FIDO2). Android offers them through Google Play Services, which only
  serves browsers on Google's list.

### 0.0.3

- GeckoView updated to Firefox 161.0.1.
- Passkeys, partial: the app now declares the two Credential Manager permissions a browser needs, so passkey requests
  can reach it (the password manager has to trust Epicormick). Tried by hand: registering and signing in on
  webauthn.io works with KeePass2Android. Signing in at Microsoft does not work yet: its request can list
  more passkeys than the engine accepts (20). On accounts.google.com and
  myaccount.google.com a small built-in extension answers "yes" to "can this device verify you for a passkey?",
  which GeckoView cannot answer in this app. Tried by hand: creating a Google passkey in KeePass2Android and
  signing in with it work.
- New user agent picker: layout (desktop or mobile), browser, system, and the string, editable by hand. A choice
  can be remembered for a site and its subdomains (for example microsoft.com), and a list of remembered sites lets
  you edit or delete them.
- The bookmark folder "Root" is now called "Bookmarks"; existing bookmarks are kept.
- The app now looks for a newer engine: once a day, and when About is opened, it downloads the public GeckoView
  version list from maven.mozilla.org (nothing about you is sent). A newer engine shows a yellow warning in About,
  and the About icon in the menu becomes a warning triangle.
- New setting "Start page": bookmarks (default), the default search engine's page, or a page of your choice. It is
  shown at first start and when the last tab is closed.
- Selected text on a page can be searched in a new tab.
- Not reported as tried by hand at release: the start page setting, "Search in new tab", the folder name, the new
  user agent picker and the engine warning (it can only appear once a newer engine exists; unit tested).

### 0.0.2

- New: **Close all other tabs** in a tab's long-press menu (locked tabs survive; undoable).
- Everything listed as untested in 0.0.1 is still untested by hand.

### 0.0.1 (first release)

First public build. Everything above is in, with these caveats:

- **Hand-tested on the tablet:** URL and search entry, back/forward, reload, rotation, tab tree (select, favicons, drag), launching.
- **Built and unit-tested, but not yet tried on the tablet:** split view, find in page, translate this page, save as PDF, print, screenshot, tracking protection and the certificate panel, search engine switching, opening addresses in new tabs, default browser and link handling (only a link launch over `adb` was checked), the tab filter, the new icon.
- Tab lock, close branch / close others, the undo bar and restore after process death were not re-checked after the later changes.
- Not built yet: mind-map drawing of the tree, pan and zoom, speed dial import/export, per-site tracking-protection exceptions.
- Translation needs Gecko's language models, which are downloaded on first use; it is not known yet whether they work in this embedding.
- The themed (monochrome) launcher icon is not provided; the icon is a plain PNG.

## Licence

MPL-2.0. See `LICENSE`. Dependencies are Apache-2.0, MIT, BSD, ISC or MPL, apart from Google Play Services libraries: FIDO, which GeckoView's POM pulls in, and the authorization library used to sign in to Google Drive.

Some icons come from [Arcticons](https://github.com/Arcticons-team/Arcticons), by the Arcticons team and contributors, under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Icons changed for Epicormick are shared under the same licence.
