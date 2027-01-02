# CLAUDE.md — Epicormick

Epicormick is an Android tablet browser with tree-style tabs and a minimal, island-based UI.
The name comes from epicormic shoots: new growth from dormant buds on a trunk or branch.

Items marked **(proposed)** are defaults not yet confirmed by the owner. Ask before treating
them as settled, and drop the mark once confirmed.

## Decided

- Language: Kotlin
- Web engine: GeckoView
- Private tabs: later, not in the first version
- Distribution: GitHub Releases
- Target device: Samsung Galaxy Tab S12 Ultra, not rooted. No root, nothing that trips Knox.
- Application ID: `org.epicormick.browser` (namespace is the same; debug and release share it)
- minSdk 29 (may be raised if needed), targetSdk 36, compileSdk 37.2 (GeckoView 161 requires it)
- UI: Jetpack Compose. Modules: `:core-tree`, `:engine`, `:app`
- Licence: MPL-2.0, with the MPL header in each source file
- Release flow: same as Kilonova and Adripio (local signed build, `gh release create`; see Releases)

## Product spec

### Pill (main island)

First position is chosen by the user: top-left (default), top, top-right, right,
bottom-right, bottom, bottom-left, left.

| Button | Action |
|---|---|
| `[n]` (n = open tab count) | Expand the tree; select a tab or branch |
| `+` | New child of the current tab |
| `⋮` | Contextual menu for the current tab, including uBlock Origin on/off and Settings (no gear: owner, 2026-12-05) |

- Long-press `+` creates a new root **(proposed)**
- Vertical pill at `left` and `right`; keep clear of system gesture areas and the keyboard **(proposed)**

### Address bar (second island)

Appears when a tab is selected. Top or bottom, set in Settings.

- Search or URL entry
- Search engine: Google or DuckDuckGo, selectable; default set in Settings
- Tapping the address shows back, reload (`x` stops a load) and forward under it, in that order (Thomas, 2026-12-09;
  no reload button in the bar)
- Bookmark the current page
- Swipe along the bar to change tab (Thomas, 2027-01-01): left to right = next, right to left = previous, in tree
  order (a tab, its children, then the next branch; folded branches included, wraps at the ends). Off while the
  address is being edited. In split view it changes the bar's own pane and skips the other pane's tab
- Clear address button (Thomas, 2026-12-26): always shown at the end of the bar, phone and tablet; empties the field and keeps focus

**(proposed)**
- Initial default engine: DuckDuckGo
- Shows domain and connection security; tap for the full URL
- Hides on scroll down, returns on scroll up
- Sits just inward of the pill when both share an edge
- Back and forward via gestures and the popup under the address (removed from `⋮`, Thomas, 2026-12-09)
- Bookmarking opens a speed-dial folder picker

### Tab tree

- Tabs opened from the current tab become its children: links (new tab, background, split, windows the page opens)
  and searching text selected in the page
- What does not come from the page starts a new top-level branch (Thomas, 2027-01-02): a typed address or search,
  a suggestion, a bookmark, a history entry, a link from another app or from About. A blank tab takes it itself; one
  made by `+` or split view is a child until then and moves to the top level (`TabManager.openUnrelated`). "New child"
  in the tree stays a child
- A parent has an arrow to fold/unfold its branch
- Opening the tree scrolls to the current tab and unfolds its branch (Thomas, 2027-01-01)
- The indent per level shrinks in a deep tree so titles keep at least 160 dp (Thomas, 2027-01-01)
- Drag and drop restructures the tree
- Each tab is drawn as a pill linked to others, like a mind map
- Long-press menu: close tab, close branch, lock/unlock, new child
- **Close tab** closes only that node and keeps its children
- **Close branch** works from any level
- Branches can be protected against closing
- "Close all other branches": the current tab and its children become the first top-level branch;
  every other tab closes unless locked
- Closing a single tab moves its children up one level
- Lock applies to one node; "lock branch" is a separate action
- Locked tabs survive any bulk close and move to the nearest remaining ancestor; closing a locked tab
  directly is refused
- Undo for every close (single tab too); one level, ends at the next change of any kind
- Drag and drop moves a tab with its children. Drop on the middle of a row = last child; drop in a gap = reorder, and moving the finger sideways picks the level (from the row below the gap up to a first child of the row above)
- Tabs show their site icon in the tree

**(proposed)**
- Long-press opens the menu; long-press then move starts a drag (today the drag starts from a grip)
- Tree grows horizontally from the pill's side, with pan and zoom

### Tab search inside pages (released in 0.0.17, 2026-12-10; Thomas confirmed it works on the tablet)

Thomas chose (2026-12-10) to keep page text on disk so the search works for unloaded tabs.

- The reader extension's content script (manifest 1.2) sends `document.body.innerText` (100,000 characters at most)
  1.5 s after the page settles and when the page is hidden or left; never from private tabs (checked in the script
  and in `GeckoBrowserTab.onPageText`). Only the top frame.
- `PageTexts` (`:core-tree` `text`, unit tested): last page per tab, whitespace collapsed, phrase search ignoring
  case, snippet with the match. `PageTextStore` keeps it in `files/page-texts.txt`, read and written off the main
  thread; text of closed tabs is dropped as the tree changes (an undone close loses it until the page loads again).
- Tree magnifier: title/address matches as before, then "Found in page" rows (title, snippet, match count) for
  other tabs. Picking one selects the tab and opens Find in page with the words, without the keyboard; the find
  runs again once the page has loaded.
- Settings > Tab search > "Search inside pages" (on by default **(proposed)**); off deletes the file. Cover your
  tracks' "Browsing history" also clears the kept text for the chosen range.

### Colours (Thomas, 2026-12-10; built, not yet tried by hand)

Settings > Colours: an accent and the address bar colour of private tabs (asked by Thomas), with a button that
restores the default colours. Added on inference **(proposed)**: light/dark (follow Android, light, dark; the
system bar icons follow it) and the address bar colour of standard tabs.

- Each colour: Default, ten swatches (`AppColors`, the icon's greens first), or Custom… (#RRGGBB). Stored as
  `#RRGGBB`; null means the app's default, the same in light and dark (Thomas, 2026-12-15): accent `#6BA57E`,
  standard bar `#424F52`, private bar `#75484A`.
- Text and icons on a chosen colour turn near-black or near-white, whichever has the higher WCAG contrast
  (`AppColors.wantsDarkContent`, unit tested); in a coloured address bar this replaces onSurface.
- "Restore default colours" resets the accent and both bars; light/dark stays.
- Backed up with settings and restored on any device **(proposed)**.
- One accent for both light and dark **(proposed)**: a pale accent reads poorly on the light theme.

Selected text in web pages (Thomas, 2026-12-15: the highlight was hard to see on dark pages, and should look like
the address bar's; built, not yet confirmed): the accent at 40 % over the standard bar colour as one opaque colour
(`AppColors.selection`, unit tested; `#527164` by default), with near-white or near-black text, set through the Gecko
prefs `ui.highlight` and `ui.highlighttext` (`GeckoPreferenceController`, experimental API: check after engine
updates). The teardrop handles are Gecko's images filled with `AccentColor`, so `ui.accentcolor` is set to the accent (this also
colours page form controls that pick no colour). Do not change the address bar.

Error pages (Thomas, 2026-12-15: no warning without internet; built, not yet tried): `onLoadError` answers with a
`data:` page (`ErrorPage`, engine module) naming the failure, with "Try again". "No internet" is told from an unknown
address by asking Android for a network. The bar keeps the failed address; failed loads are not recorded in history.
No way past a certificate error **(proposed)**.

Background audio and video (Thomas, 2026-12-16: build it; built, not yet confirmed): Android blocks a background app's
network after about a minute (seen in `dumpsys netpolicy`, `APP_BACKGROUND`), which stalled streams for good.
`MediaPlaybackService` (foreground, `mediaPlayback`) runs while a page plays, with a media notification (play,
pause) fed by GeckoView's media session (`GeckoMedia`; `MediaTracker` and `mediaLines` unit tested). It stays 10
minutes after a pause **(proposed)**; closing the app or swiping it away pauses. Private tabs show "Media playing"
only. No audio focus handling, headphone-unplug pause or seek controls **(proposed: later if wanted)**.

QR code (Thomas, 2026-12-16; built, not yet tried): a button in the popup under the address, after forward on a wide bar and after share on a narrow one (moved there in 0.0.31, Thomas, 2026-12-26; our own glyph, `QrGlyph`; Thomas found
Arcticons `qr.svg` barely recognisable at 24 dp) shows the page address as a QR code, black on white, in a dialog (`QrCode.kt`, ZXing core 3.5.4, Apache-2.0; unit tested by decoding).

### Own certificate authorities (Thomas, 2026-12-27; released in 0.0.33; seen working on the tablet)

GeckoView has no public way to add a CA to the browser itself. The one opening is `setEnterpriseRootsEnabled`, which
trusts the CAs the user installed in Android (`AndroidCAStore`, aliases `user:`). Gecko treats every one of them as
a trusted root, intermediates included, and an app cannot install one (Android 11+: Settings only).

- Settings > Certificates: "Trust CAs installed on this device", **off by default** (Thomas); the installed CAs, root
  or intermediate, with SHA-256; a button to Android's security settings.
- The certificate warning page has "Review certificate": the chain the site sent, then a root CA file picked by the
  user, accepted only if it is a root and the chain checks out against it with the site's own intermediates
  (`CertificateAuthorities.kt`, unit tested). The user ticks that the fingerprint matches, the root is saved to
  Downloads as `.crt`, and Android's settings open. There is no way past the warning and no per-site exception.
- The warning page's link holds a random token, so a web page cannot open the review.
- Epicormick stores only the switch. It is not backed up or synced **(proposed)**.
- Android has no SHA-3 signatures, and Thomas's root is signed RSA-SHA3-512 (seen 2026-12-28: it was refused as
  "intermediate"). The self-signature is now checked with Bouncy Castle. Gecko has no SHA-3 either (`pkixder.cpp`), so
  it only works where nothing below the root is signed with SHA-3; the router page then loads (seen 2026-12-28).

### Speed dial (bookmarks)

Modelled on Vivaldi's Speed Dial: a grid of icons and folders, shown by default in every new tab.

**(proposed)** Drag to arrange; import/export as an HTML bookmarks file.

Ribbon (Thomas, 2026-12-10; released in 0.0.18, not yet tried by hand): top-level folders are
titles with icons, no pill; the open one takes the accent colour with a line of that colour under it. Long-press >
"Change icon…" (also on the Bookmarks folder, whose menu has only that): plain folder, a PNG or SVG file
(AndroidSVG 1.4, Apache-2.0; 1 MB at most; stored in `files/folder-icons/<sha256>.png|svg`), or an icon of an
installed icon pack (apps with `org.adw.launcher.THEMES` or `com.novalauncher.THEME`, declared in `<queries>`;
icons listed from the pack's `drawable.xml`, else `appfilter.xml`). The key (`FolderIcon`, `:core-tree`) syncs, the
picture does not (Thomas): pack icons show where the same pack is installed, imported pictures only on their
device; elsewhere the plain folder. Custom icons keep their own colours (only the plain folder takes the accent).

Backdrop (Thomas, 2026-12-10; released in 0.0.19, Thomas confirmed it works on the tablet): behind the speed dial, a
grown tree (since `feature/circuit-backdrop`; 0.0.19 had a faded copy of the icon, which Thomas found gross; he then
asked for a tree filling the whole area, trunk from the bottom, elliptic crown, organic rather than geometric).
`art/backdrop_tree.py` grows it (space colonization, fixed seed) and writes `BackdropTreeData.kt` (generated: one
string constant, a large array literal exceeds the JVM method size) plus previews. Own drawing; Thomas pointed at
stock circuit-tree pictures as inspiration, none copied. Stretched to the whole area; layer alpha 0.26 on dark,
0.38 on light. Long-press on empty grid space: tree, a PNG or SVG picture (5 MB at most, cropped to fill, 55 % scrim of
the background colour; only the one in use is kept in `files/backdrop/`), or none. Saved on the device only, not
synced or backed up **(proposed)**.
Never put `detectTapGestures` on a parent of the speed dial entries: it consumes the touches and the entries stop
reacting to taps (happened 2026-12-10). The grid watches with `awaitLongPressOrCancellation` and consumes nothing.

### Ad blocking

uBlock Origin, enabled or disabled from the contextual menu.

**(proposed)**
- Install the Mozilla-signed add-on from addons.mozilla.org; do not vendor its source
- The menu switch is global; per-site control stays in uBlock's own popup, which the app must display
- A page uBlock blocks (strict blocking) shows uBlock's own "page blocked" screen (Go back, Proceed, "don't warn me
  again about this site"), so there is no button of ours to trust a site. uBlock cancels the request and calls
  `tabs.update` to move the tab to its `document-blocked.html`; GeckoView hands that to the app through a per-session
  `WebExtension.SessionTabDelegate`, set in `GeckoAdBlocker.hook`. Without it the tab stops blank with no error and
  no `onLoadError`, `onContentBlocked` or location change (seen 2026-12-21). Only web addresses and the extension's own
  pages are loaded; anything else is refused.

### Cover your tracks (released in 0.0.16, 2026-12-09; not yet tried by hand)

Clear browsing data plus per-site cookie and data controls, public GeckoView API only (Thomas, 2026-12-09: no
extension for per-site cookie blocking or cookie listing; GeckoView 162 has neither).

- ⋮ > "Cover your tracks…" (classic tabs only): the current site's controls, then "Clear browsing data" with a
  range (last hour, 24 hours, 7 days, everything) and checkboxes: history, recently closed tabs, download list
  (files stay), cookies and site data, cache (also the favicon cache), site permissions (defaults stay). The
  range applies only to what the app keeps; `StorageController` clears cookies, cache and permissions for all
  time, and the dialog says so. The last choice is remembered and is not backed up.
- Per site (in that dialog and in the lock panel): "Clear this site's data" (confirmation, then reload) and
  "Clear when Epicormick closes". A site is the guessed base domain (`SiteData.siteOf`, no public suffix list);
  the engine is asked to clear the base domain and the exact host, so shared hosting names (`*.github.io`) clear
  wider than one blog.
- Site search (Thomas, 2026-12-09): a magnifier in the dialog's site section finds sites in the history and the
  clear-on-exit list (`SiteData.searchSites`, prefix matches first, recency kept) or takes a typed site; the
  picked site gets the same two controls. Only visited sites are listed (no API says which sites hold data).
  Viewing cookies or stored data would need a built-in extension: not built.
- Clear on exit: when the activity finishes (Exit, back from the last tab). A flag stays set while the app is in
  use, so a swipe-away or kill is cleared at the next start, before the tabs are restored.
- Settings > Cookies and site data: cookie policy (cross-site cookies kept apart, the default; block cross-site;
  block all), applied to classic and private tabs and backed up with settings; the clear-on-exit list (add/remove).
- Rules in `:core-tree` `privacy` (`SiteData`, `ClearOnExitSites`, `ClearRange`, `ClearChoice`), app side in
  `TrackCleaner` (unit tested) and `CoverTracks.kt`.

**(proposed)**
- Default range "Everything"; default boxes: history, closed tabs, cookies, cache
- The clear-on-exit list is not in the settings backup yet
- Clearing does not reload or close open tabs (only "Clear this site's data" reloads the current tab)

## Sync spec (decided 2026-12-08; released in 0.0.12 with a local folder and Google Drive)

Bookmark sync and configuration backup between devices.

- Opt-in setting, **off by default**. While off: no cloud service is contacted and no files are created.
- Providers for now: **Google Drive** and **pCloud**. Others may follow, so keep a small provider interface
  (list, read, write, delete, make folder).
- Backup is automatic once enabled.
- Encrypted from the first version. Password only: **no passkeys**.

### Cloud layout

```
Epicormick/
  <key file>              salt, Argon2id parameters, wrapped data key
  Bookmarks/<device-id>   each device writes only its own file
  Devices/<device-id>     one file: that device's name, type, settings, user agent rules
```

Device ids are random. Each device reads every bookmark file, merges, and writes the result to its own file, so
no two devices write the same bookmark data.

### Merge

- Each bookmark and folder carries a last-changed time; deletions are recorded so removed items do not return.
- Both sides changed the same item (rename, move): the latest change wins.
- The merge lives in `:core-tree` with unit tests, written before any provider.

### Encryption

- AES-256-GCM for every file. A random data key encrypts them.
- **Argon2id** turns the password into the key that wraps the data key, so changing the password does not
  re-encrypt the files. Library: Bouncy Castle (MIT-style licence); pin the version.
- The password is typed once per device; the data key is then kept protected by the Android Keystore.
- Device names and settings are inside the encrypted data.
- A forgotten password means the cloud copy cannot be recovered. Setup must say so and suggest saving it in a
  password manager. A device already set up can reset sync with a new password.
- Never upload cloud credentials, private tabs or anything from them.

**(proposed)**
- Scope: bookmarks are synced; settings and user agent rules are backed up. No tabs, no history.
- Sync when the app opens and shortly after a change.
- Restoring settings is manual (pick the device to copy from). The download folder is left out; desktop/mobile
  sites is restored only between devices of the same type.
- First sync: merge entries with the same address in the same folder.
- A "forget this device" action, once another device has merged its bookmarks.
- A format version in every file; an older app must not overwrite newer data.
- Argon2id parameters: 64 MiB, 3 iterations, parallelism 1 (check speed on the phone).
- Build order: merge rules; a local folder as a test provider; first cloud provider; settings backup and
  restore; second provider.

### Built (`:core-tree`, package `sync`, unit tested)

- `SyncState`: records changes by comparing `BookmarkTree` with the last state (the bookmark file is unchanged).
  `record`, `merge`, `joinedWith` (first sync), `toTree`, `serialize`/`parse` (format 1).
- Merge rules chosen while building: an edit later than a deletion brings the item back; what is added to a folder
  deleted elsewhere moves to Bookmarks; folders moved into each other: the older move goes to Bookmarks; only a
  real rearrangement counts as an order change.
- `SyncCrypto`: key file and data files; Bouncy Castle 1.87 (adds about 6 MB to the APK while shrinking is off).
- For the app layer: **never `record` a tree that failed to load** (`BookmarkManager` falls back to an empty one,
  which would delete everything on every device); keep the state in app storage; seal each file under its path in
  the cloud layout; wrap the data key with the Android Keystore.

- App layer (`:app`): `SyncManager` (unit tested), `LocalFolderProvider` (system folder picker, test provider),
  `AndroidSyncVault`, Settings > Sync (`SyncSettings`). Syncs at app start and 3 s after a bookmark change. If the
  bookmark file did not load, the sync state is dropped so nothing is deleted elsewhere. New passwords need 10
  characters **(proposed)**. Bookmarks saved from a private tab are ordinary bookmarks and are synced.
- 0.0.8 test build (not published) on tablet and phone. Thomas confirmed 2026-12-09: sync works from the tablet to
  the phone (folder `.epicormick` copied across). And back (2026-12-09): an addition, a deletion and a move made on the phone all arrived on the tablet. The password dialog now names the picked
  folder (added after a wrong pick; not yet seen on a device).
- Settings and user agent backup (`DeviceBackup`, format 2; `AppBackupSource`), design by Thomas: each device has a
  "latest" entry, updated automatically, and up to 30 snapshots, made by "Sync now" (not if nothing changed since the newest) and before every restore, always (a
  restore without a saved restore point changes nothing). Settings > Sync > "Restore settings": pick a device (this
  one included), then a snapshot. A restore replaces settings and user agent rules; never the download folder; from
  another device, desktop sites only between the same type and the private tabs' lock is never switched off; own
  snapshots restore exactly. Bookmarks are not in snapshots. 0.0.10 test build: Thomas confirmed restoring the
  tablet's own snapshots works; and (2026-12-09) restoring the phone's settings on the tablet works.
- Change password (Settings > Sync, needs the current one): rewrites the key file only, so the data key stays and
  devices already set up carry on. Thomas confirmed it works on the tablet (0.0.11).
- Google Drive (0.0.12): `DriveProvider` (Drive API v3 over `HttpURLConnection`, own small JSON reader; `:core-tree`,
  tested against a fake Drive), `GoogleDrive` (Play Services authorization, `play-services-auth` 22.0.0). Turning
  sync on asks: Google Drive or a local folder. Turning it off does not withdraw Google's grant. Thomas confirmed it works on
  tablet and phone (2026-12-09). Passkeys still work with the library added
  (webauthn.io and Microsoft, Thomas, 2026-12-09).
- pCloud (0.0.14 test build): `PCloudProvider` (HTTP JSON API, `Authorization: Bearer`; `:core-tree`, tested against a
  fake pCloud), `PCloudAuth` (implicit grant, no client secret in the app), `PCloudSignIn` (private engine tab in a
  dialog; the engine's new `BrowserTab.onLoadRequest` stops the redirect `https://localhost/epicormick-pcloud`).
  The token (does not expire, per pCloud) is sealed with the Keystore in `AndroidSyncVault.pcloud`; turning sync off
  forgets it. Token only goes to `api.pcloud.com`/`eapi.pcloud.com` (from the redirect's `hostname`); downloads via
  `getfilelink` to `*.pcloud.com` without the token. Files live under an `Epicormick` folder made in the token's root
  (for an app-folder token, where that root is was not documented: check on a device).
  Seen on the tablet (2026-12-09, screenshot): sign-in, then "Folder: pCloud / Epicormick", "Last synced just now", and
  a settings restore. Not yet checked: where the folder sits in the pCloud account, a second device.
- Not built: reset of a forgotten password, forget a device.

### Open: how to reach the providers (check before building)

- pCloud: WebDAV (`ewebdav.pcloud.com` EU, `webdav.pcloud.com` US) or its own API. WebDAV needs no app
  registration, but a February 2026 report says it failed, with and without 2FA: test an account first.
  **(proposed)** because accounts may use 2FA, prefer the API with OAuth
  (the app keeps a token, not the account password), if app registration (docs.pcloud.com/my_apps) works.
  App `Epicormick` approved 2026-12-09 (own folder only): Client ID `jcHHObQBX8p` (public). The client secret is not
  used by the app (implicit grant) and must never be committed. Its settings list the redirect URI
  `https://localhost/epicormick-pcloud` and allow the implicit grant (done 2026-12-09).
- Google Drive: no WebDAV, so the Drive API. **Decided (2026-12-09): sign-in through Google Play Services**
  (authorization API), allowed for this only. Browser sign-in was rejected: custom URI schemes are off by default
  for Android clients and Google calls them unsupported. Needs Thomas's Google Cloud project with an Android OAuth
  client (package name and certificate SHA-1), set to "In production" (testing tokens expire after 7 days). No Play
  Store publication involved. **(proposed)** scope `drive.file` (a visible `Epicormick` folder).
  Cloud project `epicormick` (2026-12-09): Drive API enabled; Android client
  `459591397030-5f6ji1bmc4o2s3h6n1668u0bfio11n2g.apps.googleusercontent.com` (public; sign-in matches by package and
  certificate, so the code may not need it). Privacy policy: `PRIVACY.md` on `main`; keep it true when building sync.
  Publishing status: In production (confirmed by Thomas).

## Architecture

- Modules:
  - `:core-tree` — pure Kotlin/JVM, no Android or Gecko imports. Tree model and all close/lock/move rules.
  - `:engine` — GeckoView sessions behind a small interface
  - `:app` — Compose UI, settings, persistence
- Tree node: id, parent id, sibling order, collapsed, locked. Keep "opened from" separate from tree position.
- Persist the tree so it survives process death
- Unload sessions of idle tabs while keeping their node

## Licence

Project code is MPL-2.0 (decided). The rest of this section is **(proposed)**.

- Dependencies: Apache-2.0, MIT, BSD, ISC or MPL only. Ask before adding anything else.
  Exception decided by Thomas (2026-12-09): the Google Play Services library needed for the Drive sync sign-in.
  GeckoView's POM pulls in `com.google.android.gms:play-services-fido` (Google Play Services licence, not on
  this list). Decide whether to keep or exclude it.
  Exception decided by Thomas (2026-12-10): icons from Arcticons (github.com/Arcticons-team/Arcticons), CC BY-SA 4.0.
  Icons only, never its app code (GPL-3.0). Keep the credit in About (`AboutScreen.kt`) and the README; an icon we
  change, or a drawing built from one, is CC BY-SA 4.0 and must say so. Prefer generic symbols: brand-logo icons
  carry the brand's trademark, which the licence does not cover.
- Candy browser (sk2andy/candy-browser) is UI inspiration only. Its first-party code is
  PolyForm Noncommercial: **do not copy code or assets from it.**

## Build order

1. GeckoView page with pill and address bar
2. Tree model with persistence and unit tests
3. Tree view: select, fold, close, lock
4. Speed dial
5. uBlock Origin
6. Drag and drop, settings polish

## Engineering rules

- Write unit tests for every tree rule before wiring it to the UI. Cover: close tab, close branch
  at depth, locked descendants, close others, cycle prevention on move, restore from disk.
- Pin exact versions. Check the current GeckoView release on maven.mozilla.org; do not rely on memory.
- Treat a new Firefox release as a security update: bump GeckoView promptly, then test on the tablet.
- Use only public GeckoView APIs. Do not declare classes in `org.mozilla.geckoview`.
- Commit `gradle/verification-metadata.xml` for dependency checksum verification.
- No telemetry or analytics.
- Request only the Android permissions a shipped feature needs.
- Never claim something works without having built or tested it; say what was not verified.

## Releases (GitHub)

Same flow as Kilonova and Adripio: build and sign locally, test by hand on the tablet, then publish.
Releases: `gh release create` on the GitHub repo (public repo `tommahu-arch/Epicormick`).

- Version lives in `app/build.gradle.kts`: `versionName` (0.0.N) and `versionCode`. `versionCode` only goes up.
- Signing: key `~/.android/epicormick-release.jks`, alias `epicormick`, passwords in the gitignored
  `keystore.properties` at the repo root. Never commit either. Debug and release use this one key, so either
  installs over the other. Back both up offline: losing the key means users cannot update in place.
  Without `keystore.properties`, release is unsigned and debug uses the default debug key.
  Never sign a release with the Android debug key.
- Certificate SHA-256 must be `01:5C:94:CE:5A:8E:41:75:C5:1B:DA:14:A8:81:DF:17:13:18:BF:25:EA:C6:E6:89:D0:DF:63:EE:00:D4:30:05`.
  Check with `apksigner verify --print-certs <apk>`; check package and versions with `aapt2 dump badging`.
- Flow: branch from `main`, bump version, `./gradlew testDebugUnitTest :core-tree:test lintDebug assembleRelease` (`testDebugUnitTest` alone skips `:core-tree`), copy
  `app/build/outputs/apk/release/app-release.apk` to `~/Epicormick-<version>.apk`, install with
  `adb install -r --user 0 ...`, let Thomas test by hand.
- Publish only on Thomas's go-ahead: merge into `main` (`--no-ff`), annotated tag `v<version>`,
  `git push origin main v<version>`, then `gh release create v<version> ~/Epicormick-<version>.apk
  --title "Epicormick <version>" --notes ...`. Put the certificate fingerprint in the README.
- Ask before pushing a tag or publishing a release.
- Build `arm64-v8a` only (abiFilters in `app/build.gradle.kts`).
- No CI workflow for now: releases are built locally. Add one only if asked; pin actions by full commit SHA.

## Build (Arch Linux)

JDK 17, Android SDK at `~/android/sdk` (`local.properties`) with platform 37.2.
`./gradlew assembleDebug` -> `app/build/outputs/apk/debug/app-debug.apk`; `./gradlew testDebugUnitTest`.
After changing dependencies, regenerate checksums:
`./gradlew --write-verification-metadata sha256 testDebugUnitTest assembleDebug assembleRelease lintDebug`.
Install with `adb install -r --user 0 <apk>` (`--user 0` avoids One UI's Dual Messenger profile).

## Status

**v0.0.1 published (2026-11-30)**: https://github.com/tommahu-arch/Epicormick/releases/tag/v0.0.1 (public repo
`tommahu-arch/Epicormick`, `main` + annotated tag `v0.0.1`, signed APK attached, certificate checked). It went out
before a full hand test on the tablet, at Thomas's request; the README changelog lists what was and was not tried.
The release APK is installed on the tablet (replaces the debug build in place: same package and key).

Built beyond the original build order (all in `:app` unless noted):
- Tab tree (`:core-tree`, unit tested) with persistence, `TabManager`, tree panel (select, fold, close, lock,
  long-press menu, undo bar, drag grip, recently closed tabs, magnifier filter by title/address). Not built:
  mind-map drawing, pan/zoom, long-press `+` for a new root.
- Private tabs (ghost button, fingerprint/screen lock, own space, nothing persisted), speed dial, bookmarks,
  history, downloads, user agent (per tab and per site), extensions dialog, uBlock Origin (installed from AMO).
- Split view: `TabManager.split` (first/second tab, ratio, focus = `selectedId`), `BrowserPane` per pane with its
  own pill and address bar, `SplitLayout` with draggable separator (portrait: horizontal, landscape: vertical,
  follows device rotation). Rules unit tested (`TabManagerTest`). One back handler asks the focused pane.
  Long-press the separator (2026-12-10, Thomas): menu with close split view, swap panes (`TabManager.swapSplit`,
  sizes and focus stay), equal sizes. After a long press, dragging does not resize until the next touch. Swapping
  shows no page views for one frame: GeckoView throws "Display already acquired" if a new view attaches a page
  another view still holds. Thomas confirmed on the tablet (0.0.17, 2026-12-10): the menu, swap panes (no crash)
  and resizing all work.
- Menu (⋮): find in page (also Ctrl+F, taken in `MainActivity.dispatchKeyEvent`), translate (GeckoView
  `SessionTranslation`, from/to dialog), save as PDF (`page-YYYYMMDD_HHmmss-domain.pdf`), print (PDF through
  Android's print dialog), screenshot (`captureFullPage`, `capture-YYYYMMDD_hhmmss-domain.png`), split view.
- Tracking protection: Settings off/standard/strict (default standard), applied from `MainActivity`; the lock in
  the address bar opens a panel with connection, blocked counts by category and the parsed certificate.
- Search: engine badge in the address bar switches the engine for that tab (not saved); Settings has a default for
  standard tabs (Google) and one for private tabs (DuckDuckGo). Address bar input opens in a new child tab when
  a page is showing (searches included), and replaces the tab only on the home screen.
- Links from other apps: `http`/`https` intent filter, `singleTask`; opens in the blank tab if on the home
  screen, else a new top-level classic tab (private tabs are hidden first). Settings > Default browser shows the
  current default and opens Android's default apps screen (an app cannot set it itself).
- Icon: `art/icon_app.png`, drawn by `art/make_icon.py` on Kilonova's frame (1024 px, rounded square 28..996,
  14 px outline) in the Dematerialis palette; shipped as PNG mipmaps (no adaptive/themed icon). Since 0.0.12 a
  circuit-trace tree with a 10 px outline and a low pale (epicormic) shoot, Thomas's idea; own drawing, not traced
  from the reference picture. The first adaptive icon is in `art/icon-backup-v1/`.
- Favicons: GeckoView has no favicon callback, so `FaviconStore` fetches `https://<host>/favicon.ico` itself
  (same host, no cookies, 256 KB cap, cached in cacheDir) after a page loads. Sites that only declare icons in
  `<link>` tags show a letter.

Checked by hand on the tablet: URL and search entry, back/forward, stop/reload, rotation, back at the first page
closes the app, favicons, tree panel, drag onto a node, address bar tap/selection, launch. A link launched over
`adb` brought the app to the front (what it opened was not looked at).
**Not yet tried by hand** (built, unit-tested where there are rules): split view (touch-to-focus on the page is the
riskiest part; fit of the full pill in a half pane), find, translate (models may not work in this embedding),
PDF, print, screenshot (long pages), tracking panel and counters, engine switching, new-tab-on-submit, link
handling from other apps, tab filter, the new icon, lock / close branch / close others / undo bar / restore after
process death (not re-checked since the later changes).

**v0.0.3 published (2026-12-05)**: GeckoView 161.0.20261130185826 (Firefox 161.0.1);
`EngineUpdateChecker` reads GeckoView's `maven-metadata.xml` (daily from `MainActivity.onStart`, and when About
opens), with the 42-day age rule as fallback; Settings > Start page (`startPageUrl`, used by `TabManager.homeUrl`;
`+` and Home still show the speed dial); "Search in new tab" in the text selection menu (`SearchSelectionDelegate`,
subclass of GeckoView's `BasicSelectionActionDelegate`); the bookmark root folder is named "Bookmarks"; new user
agent picker; passkeys (below). Published on Thomas's go-ahead. Hand tested: passkeys on webauthn.io and Google.
Not reported as tried: start page, selection search, folder name, user agent picker, About warning.

**v0.0.4 published (2026-12-05)**: option B for Microsoft passkeys (below), on Thomas's go-ahead. Hand tested:
Microsoft sign-in with KeePass2Android; security keys do not work.

User agent picker (2026-12-05): `UaChoice.Preset(desktop, browser, system)` or `Custom`; strings built in
`UserAgents`; remembered rules cover subdomains, most specific wins (`SiteUserAgents`); old saved keys still read.
No public-suffix list: `normalizeSite` refuses only single labels and endings like `co.uk`.

Passkeys (from the tablet log, 2026-12-05):
- `CREDENTIAL_MANAGER_SET_ORIGIN` and `CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS` (both normal) are declared.
  Without the second, GeckoView crashes the app on any passkey sign-in.
- The password manager must trust Epicormick: KeePass2Android asks "Unknown browser: Trust browser" (also in its
  Trusted browsers setting). Google Password Manager rejects it (not on its privileged list).
- Hand tested by Thomas with KeePass2Android: register and authenticate on webauthn.io; create and use a Google
  passkey with the default user agent.
- Built-in extension `engine/src/main/assets/passkey-fix` (manifest 1.2, Android 14+, also private tabs) makes
  `isUserVerifyingPlatformAuthenticatorAvailable` answer true on accounts.google.com and myaccount.google.com only.
  GeckoView answers it through the Play Services FIDO privileged API, which refuses our certificate; Google then
  says "a passkey can't be created on this device". Do not widen the list without asking; bump the manifest
  version on any change.
- Microsoft sign-in fails: `login.microsoft.com/consumers/fido/get` calls `credentials.get` with more
  `allowCredentials` (22 seen, all unique, ids of 16 and 32 bytes, no transports) than Gecko's limit of 20
  (`kWebAuthnMaxAllowedCredentials`, Mozilla bug 1730434), so it rejects with `SecurityError` before reaching
  Android. The availability answer is not the cause there.
- "Option B", since 0.0.4 (manifest 1.3, `passkey-list.js`): on login.microsoft.com only, when the
  list has more than 20 entries, the request is passed on without it. Hand tested by Thomas: sign-in works.

- Hardware security keys do not work in Epicormick (confirmed 2026-12-05, Token2 over USB, webauthn.io): they are
  offered by Google Play Services' `RemoteService` provider ("passkey on another device"), which rejects our
  certificate (`Invalid calling package`), so the entry never appears; Chrome offers it. Only Google's privileged
  browser list would change that. Security keys without
  a discoverable credential cannot work that way.
- Agreed next (option B works): a per-site "Passkey fixes" setting with two switches (say passkeys are
  available; remove long lists), editable like the remembered user agents, Google and Microsoft preset. That needs
  the extension to have access to all sites while running only on listed ones. If B fails, remove it.
- Keep `play-services-fido` until decided.

Decisions by Thomas (2026-12-05, after 0.0.4): no Google privileged-browser request for now (not mature enough, not
essential); no Mozilla bug report about the 20-credential limit. Hand tested since: start page, "Search in new tab",
the "Bookmarks" folder name and the user agent picker work. The per-site "Passkey fixes" setting is under review.

**v0.0.5 published (2026-12-05)**, on Thomas's go-ahead: no gear in the pill; Settings opens in its own child tab
(`SETTINGS_URL`, `TabManager.openSettings/closeSettings`, drawn by the app, never loaded by the engine; leaving it
closes it with no undo); copy-address button beside share. Hand tested since: start page, copy address and the
settings tab work.

**v0.0.6 published (2026-12-06)**, on Thomas's go-ahead: gear icon for a settings tab in the tree; address suggestions from history
(`History.suggest`, `AddressSuggestions`, under the address bar; Go still submits what was typed; icons only from
the cache, so typing sends nothing). Hand test results not reported.

**v0.0.7 published (2026-12-08)**, on Thomas's go-ahead: GeckoView 162.0.20261204170453; magnifier above the
speed dial ribbon (`BookmarkTree.search`); panes under `COMPACT_WIDTH` (700 dp: phones, narrow split) put the address
bar on its own row above the pill; there, reload/stop, bookmark, copy and share are in `AddressActions`, a popup shown
while the address has focus and nothing is typed (asked for by Thomas). `desktopSite` defaults to true only when
`smallestScreenWidthDp >= 600`. Narrow panes also have thinner bars (40 dp buttons, 2 dp margins). Pill without a background, only the address bar keeps one (Thomas). Search engine
badge shows the engine's own favicon, fetched at run time (logos are not shipped). The same APK was installed on the tablet and on Thomas's phone (SM-S918B, used for
the narrow layout; the spec's target device is still the tablet). Hand test results not reported.

Known gaps and ideas: no per-site tracking-protection exception (no API found in GeckoView 161); translate
target is always the device language; the themed (monochrome) icon is gone; lint still reports warnings (old
target API, KTX hints), no errors.

Testing over adb: guard every `input` call. Check that the resumed activity is `org.epicormick.browser`,
that `dumpsys power` says `mWakefulness=Awake`, and that `dumpsys window` has no `isKeyguardShowing=true`
(the focused window must not be NotificationShade). An unguarded tap once launched another app, and a
guard that only checked the activity let input go to a locked, dozing screen. Never try to unlock the
tablet; ask Thomas to.

**v0.0.12 published (2026-12-09)**, on Thomas's go-ahead (0.0.8 to 0.0.11 were test builds, never published): sync
and backup (local folder, Google Drive), smaller speed dial tiles, circuit-tree icon. Passkeys retested by Thomas after release: webauthn.io and Microsoft work.

**v0.0.13 published (2026-12-09)**, on Thomas's go-ahead: long-press a bookmark > Edit changes its name and address
(`BookmarkManager.edit`, `bookmarkAddress`). Thomas confirmed it works.

**v0.0.14 published (2026-12-09)**, on Thomas's go-ahead: pCloud sync (see Sync spec). Seen working on the tablet
(sign-in, sync, restore); a second device through pCloud not yet tried.

**v0.0.15 published (2026-12-09)**, on Thomas's go-ahead: pull to refresh; page dialogs and pickers
(`PagePrompts`); site permissions (Thomas's design: `SitePermissions` in `:core-tree`, `GeckoPermissions`,
`SitePermissionStore`, eye grey/white/red beside the shield, request card, manager under the user agent item, autoplay
blocked by default, no notifications, backed up with settings); tree menu icons; reader view (built-in extension
`engine/src/main/assets/reader`, Readability 0.6.0 unchanged, content script talks over `connectNative`, which needs
`nativeMessagingFromContent`; bump its manifest version on any change); the reader book replaces reload in the bar;
back/reload/forward in `AddressActions` on every width (on a phone also reader, bookmark, copy, share).
Seen working: dialogs, permissions and DRM (bitmovin demo; Netflix refuses, error 1044) on the tablet; reader and
address popup on the phone. Not seen: red eye, reader/popup on the tablet, private-tab permissions.
Test on the phone (`R3CW40FNQCL`), not on Thomas's tablet, unless he asks (2026-12-09).

**v0.0.16 published (2026-12-09)**, on Thomas's go-ahead, before any hand test: Cover your tracks (clear browsing
data, per-site clear and clear on exit, site search, cookie policy), web page text size (follow Android or a size of
its own) and pinch zoom on every page, chain-link icon for copy address. Thomas decided (2026-12-09) not to show
cookie counts or data sizes.

**v0.0.17 published (2026-12-10)**, on Thomas's go-ahead, before any hand test: tab search inside pages (page text
kept on disk per open tab, reader extension 1.2), split view separator menu (close, swap panes, equal sizes).
Thomas confirmed on the tablet (2026-12-10): everything in it works.

**v0.0.18 published (2026-12-10)**, on Thomas's go-ahead, before any hand test: bookmark ribbon as titles with icons
(accent colour and underline for the open folder), folder icons from PNG/SVG files and installed icon packs.

**v0.0.19 published (2026-12-10)**, on Thomas's go-ahead: bookmarks backdrop (faint icon tree, or a PNG/SVG picture,
or none, by long press on empty space). Thomas confirmed it works on the tablet, after a fix: the first build's
long-press detector took the bookmarks' taps.

**v0.0.20 published (2026-12-11)**, on Thomas's go-ahead: backdrop tree filling the speed dial, Arcticons line icons
(shield with the blocked count inside, engines, bookmark, copy address, share, reader, home, private tabs; earlier
designs in `art/*-backup-v1`), Settings > Colours, Home fix (tabs on the speed dial are named "Bookmarks"; back and
forward in the address popup there), share to Epicormick (`ACTION_SEND` text), long-press menu for pictures, videos
and sounds with icons. Tried by Thomas on the tablet: the icons, the Home fix, sharing, the long-press menu, a bar
colour and the accent. Not yet tried by hand: the backdrop's picture and "none" choices, the rest of Colours.

**v0.0.21 published (2026-12-11)**, on Thomas's go-ahead: "Search with Google Lens" in a picture's long-press menu
(`lensUrl`: `lens.google.com/uploadbyurl` with the picture's web address, in a new child tab; greyed out for data:
and blob: pictures). Tried by Thomas on the tablet.

**v0.0.22 published (2026-12-11)**, on Thomas's go-ahead: Arcticons lock in the address bar (open and in the error
colour when not secure; the emoji before is in `art/lock-backup-v1`); the site panel saves the certificate
(`CertificateInfo.pem`) and its chain as PEM through `Downloader.saveGenerated`. GeckoView exposes only the site's
certificate, so `fetchCertificateChain` makes its own TLS handshake, always refused once the server's certificates
are recorded (nothing is sent), and Android completes them to a trusted root. Tried by Thomas on the tablet.

**v0.0.23 published (2026-12-16)**, on Thomas's go-ahead: GeckoView 162.0.1; error pages for failed loads; web page
selection and handles in the accent colour; tab tree as tall as the screen; new default colours. Not yet confirmed by
hand: error pages (including "Try again" and Back), selection colours, the tree height. Open: audio or video streams
sometimes stall and do not resume (Thomas, 2026-12-15; not reproduced; the app has no media session or background
playback service).

**v0.0.24 published (2026-12-16)**, on Thomas's go-ahead: background audio and video (media playback service), QR
code of the address. Not yet confirmed by hand: playback out of sight and with the screen off, scanning the code.

**0.0.25 (test build, not published; tried by Thomas on the tablet 2026-12-17: a CachyOS ISO downloaded, SHA-256
matched)**: downloads fail when the stream ends before `Content-Length` (not checked when `Content-Encoding` is set);
`DownloadService` (foreground, `dataSync`; `specialUse` since 0.0.29) keeps the network while a download runs, with a progress notification and
Cancel (`downloadLines` unit tested; private downloads name nothing). Not checked: that it survives the screen off for
minutes, the notification without the notification permission. Exit does not cancel downloads **(proposed)**.

**0.0.26 (test build; Thomas confirmed resume works on the tablet, 2026-12-17)**: resume. Downloads are written to `files/partial/<id>.part`
(`PartialStore`, app-private; Thomas, 2026-12-17: never sync or back up this folder, and a remote download target such
as pCloud only ever gets the finished file, written once, so no append to remote storage) and copied to the download
folder when whole (costs one extra copy and briefly twice the space). A failed or cancelled download with a validator
(strong ETag, else Last-Modified; none if the body is encoded) keeps its bytes and shows "Resume": a `fetch` with
`Range: bytes=N-` and `If-Range` (through Gecko, so cookies carry over); 206 appends, 200 starts over, 416 starts a new
entry, a part from the wrong place drops the bytes. Private downloads keep nothing. Orphan partial files are swept at
start. The downloads list file is format 2 (adds the validator; format 1 still reads).

**v0.0.27 published (2026-12-17)**, on Thomas's go-ahead (0.0.25 and 0.0.26 were test builds); Thomas confirmed verify checksum works on the tablet: Downloads > a finished file's menu > "Verify checksum…" (`ChecksumDialog`,
`Checksums` in `:core-tree`, unit tested). The user pastes the hash, its line or a whole SHA256SUMS text (the line
naming the file is used; several hashes with no match for the name are refused); MD5, SHA-1, SHA-256 and SHA-512 by
length; the file is read on the device and compared; MD5 and SHA-1 carry a note that they only catch damage. No
automatic fetch of a sums file next to the URL **(proposed: later if wanted)**.

**v0.0.28 published (2026-12-19)**, on Thomas's go-ahead, tried on the phone only: pages hung when a server asks for a TLS client
certificate (Thomas, 2026-12-19: tabs stuck blank; seen on `carrefour.fr/services/cartes-cadeaux/solde`, which
requests one optionally). Gecko asks the app to choose a certificate through a prompt GeckoView has no public API
for (`GeckoPrompts` leaves client certificates unhandled); the prompt dies in `ClientAuthDialogService.sys.mjs`
("can't access property alias") and the handshake never ends. The engine now sets the Gecko pref
`security.default_personal_cert` to "Select Automatically" at start (`GeckoBrowserEngine`, experimental preference API:
check after engine updates). The browser holds no client certificates, so the answer is always "none". Checked on the
phone (log: page loads, no certificate prompt, no `ClientAuthDialogService` error). Not checked: the tablet; a site that
requires a certificate (should show a TLS error instead of hanging); whether the Socket Thread seen at 100 % CPU in
the first freeze (3 min of CPU, all other threads idle) comes back: it may be a separate Gecko bug. Not built: client
certificate import and a chooser dialog **(proposed: only if wanted)**.

**v0.0.30 published (2026-12-22)**, on Thomas's go-ahead, before any hand test: GeckoView 162.0.20261218144139 (Thomas:
upgrade); bookmarks in the address bar's suggestions with a star (`BookmarkTree.suggest`, `AddressSuggestion`); warning
colour #DFC187. Not yet confirmed by hand; the experimental Gecko prefs (`ui.highlight`, `ui.accentcolor`,
`security.default_personal_cert`) and the `SessionTabDelegate` are worth a look after the update.

**v0.0.29 published (2026-12-21)**, on Thomas's go-ahead, before a full hand test of the library upgrades (Kotlin 2.5.0, Compose 1.13.1, Play Services):
- uBlock Origin's page-blocked screen (Thomas, 2026-12-21: a La Poste click-tracker link, `t.notif-colissimo-laposte.info`,
  a genuine domain of La Poste's, opened a blank tab with no warning). The cause was the missing tab delegate (see Ad
  blocking). Seen on the tablet over adb: the screen names the filter (`||t.notif-colissimo-laposte.info^`, Peter Lowe's
  list) and Proceed loads the page, redirects included. Not tried: "Don't warn me again", Go back, a blocked page in a
  private tab or in split view. A generic "load stopped, no reason" error page was built and dropped: a tracking-protection
  guess it was based on was wrong, and it risked firing on downloads. The address bar shows the long `moz-extension://`
  address while the screen is up (not changed).
- Software dependencies and About (Thomas, 2026-12-21, after Matriarch's Software dependencies screen and About page, which
  were used as a reference only: Matriarch is GPL-3.0, so everything here is new Compose code). ⋮ > "Software
  dependencies" (above About; the warning triangle moved there from About) shows the engine (GeckoView age and Mozilla's
  newest release, `EngineUpdateChecker` unchanged) and every library of the build. `generate<Variant>DependencyList`
  (`app/build.gradle.kts`) writes `assets/dependencies.json` from the variant's runtime classpath (GeckoView, BOMs and
  Guava's empty placeholder left out); `dependencyNotes`, `dependencyPins` (versions held back on purpose, none yet) and
  `dependencyFinals` (quiet for 3 years but complete) in that file go into it. `:core-tree` `deps` (`VersionComparator`,
  `DependencyResult.status`, `DependencyLookup`, `DependencyFiles`; unit tested) and `:app` `DependencyChecker` /
  `DependencyChecks` (`HttpURLConnection`, fake-tested) look libraries up: newest stable version in
  `maven-metadata.xml` (Google, Maven Central, JitPack), a `<relocation>` in a direct library's newest POM, and OSV
  `querybatch` plus `vulns/<id>`. Status: vulnerable > obsolete (moved, or nothing for 3 years) > update > held back >
  unknown > complete > up to date. The answer is kept in `files/dependency_check.json`; a check runs when the screen
  opens and the last one is a day old, or on refresh, never in the background (`PRIVACY.md` says so). If every lookup
  fails the old answer stays; if only OSV fails the screen says so instead of showing "none". Seen on the tablet:
  Guava 33.3.1-android was vulnerable (GHSA-xxph-c9ww-hj94, confirmed against OSV) and many AndroidX libraries were
  behind because Gradle picks the lowest version a library asks for. Done the same day (Thomas: ok): the `constraints`
  block at the top of `dependencies` in `app/build.gradle.kts` raises 33 transitive libraries to their newest stable
  release (Guava 33.8.0-android, kotlinx-serialization 1.13.0, play-services, AndroidX), the catalog moves the Compose
  BOM to 2026.12.00 (Compose 1.13.1), activity-compose 1.13.1, core-ktx 1.20.0 and ZXing 3.6.0; the Kotlin compiler
  and standard library moved to 2.5.0 (Thomas: go ahead; it built, passed the unit tests and lint, and was installed
  on the tablet), and the empty `kotlin-stdlib-jdk7` and `-jdk8` shells are excluded in `app/build.gradle.kts`
  (`configurations.configureEach`; their classes have been in kotlin-stdlib since Kotlin 1.8); `dependencyPins` is empty
  again; `androidx.arch.core` and `androidx.interpolator` are marked complete in `dependencyFinals` (nothing published for 3
  years: Thomas agreed). Rerun the screen after each dependency change and raise what it lists; constraints are
  needed only while a library pulls an older version. `gradle/verification-metadata.xml` was regenerated.
  A saved check made for another build counts as due (the app was updated), so the first open after an update checks. `play-services-fido` and `play-services-auth` carry a note about the licence list. About is
  Filter chips above the list (`StatusFilter`: All, Issues, then one chip per status present, with counts; several can
  be picked, none picked shows all; "Issues" is vulnerable, obsolete, update, held back, unknown, not checked; Thomas,
  2026-12-21). Tried on the tablet: the chips and one filter; "Issues" has no library to show yet.
  now cards (icon and name, version, GitHub, licences dialog, privacy policy, Software dependencies, credits); links open
  in a new tab. Not tried by hand: the links and the licences dialog.
- `DownloadService` is a `specialUse` foreground service (manifest `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`, permission
  `FOREGROUND_SERVICE_SPECIAL_USE`): `dataSync` is cut off by Android after a few hours a day, within seconds on
  Android 17. `POST_NOTIFICATIONS` is asked once, when a download starts (a refusal is respected).
- Speed and time left (`SpeedMeter`, `formatSpeed`, `formatTimeLeft` in `TransferText.kt`) in the downloads list and
  the notification. A running download's menu has "Checksum to verify…" (`ExpectedChecksum`, `ExpectedChecksumDialog`,
  `Downloader.expectChecksum`); the digest is computed while the file is written and the row shows
  `ChecksumVerdict.Matches` or `Differs` when it ends. The downloads list format is unchanged in name; check that an
  older file still reads. Not tried by hand: any of these download changes. Unit tests pass (`testDebugUnitTest`,
  `:core-tree:test`); lint and the release build were not run.

**v0.0.31 published (2026-12-26)**, on Thomas's go-ahead, before a hand test: clear address button in the bar, QR code moved to the popup under the address (all
widths), media3 1.11.2 (constraints in `app/build.gradle.kts`; GeckoView pulls 1.11.1). Not yet tried by hand.

**v0.0.32 published (2026-12-26)**, on Thomas's go-ahead: the buttons under the address have a 1.5 dp accent outline (Thomas): over a dark page
they could not be seen. Not yet tried by hand.

**v0.0.33 published (2026-12-28)**, on Thomas's go-ahead: own certificate authorities (see the product spec). Seen on
the tablet in the debug build: the Review dialog, the root accepted, and the site loading with the switch on. Not
tried: a CA installed while the app is running without a restart (not reported), a private tab, the release build.

**v0.0.34 published (2027-01-01)**, on Thomas's go-ahead, debug build seen on the phone only in part: swipe on the address bar between tabs, tree opens at the current tab with a
shrinking indent, second link filter for links sent with a MIME type (Dealabs sends `text/html`; checked on the phone
with `cmd package query-activities`).

**v0.0.36 published (2027-01-01)**, on Thomas's go-ahead: the built-in extension `assets/field-position` tells a
floating keyboard where the focused text field is (`GeckoFieldPosition`, sent as editor bounds by `PullGeckoView`).
Tried by hand with a debug build; the release APK was not installed. Not tried: frames, private tabs, zoomed pages.

**v0.0.35 published (2027-01-01)**, on Thomas's go-ahead, before a hand test: install downloaded APKs (Thomas): `REQUEST_INSTALL_PACKAGES`; a file named
`.apk` is opened from Downloads with the package type whatever the server sent; Settings > Downloads shows whether
Android allows Epicormick to install apps and opens that page.

**v0.0.37 published (2027-01-02)**, on Thomas's go-ahead, before a hand test: what does not come from the page starts
a new branch (see Tab tree). The debug build was installed on the tablet; the release APK was not installed.
`./gradlew testDebugUnitTest` fails dependency verification for `:engine` (no checksum for
`guava-parent-33.3.1-android.pom`; `:engine` has no tests): regenerate the checksums.

## To confirm

- All items marked **(proposed)**
