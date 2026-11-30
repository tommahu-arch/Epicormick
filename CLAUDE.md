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
| `⋮` | Contextual menu for the current tab, including uBlock Origin on/off |
| Gear | Settings |

- Long-press `+` creates a new root **(proposed)**
- Vertical pill at `left` and `right`; keep clear of system gesture areas and the keyboard **(proposed)**

### Address bar (second island)

Appears when a tab is selected. Top or bottom, set in Settings.

- Search or URL entry
- Search engine: Google or DuckDuckGo, selectable; default set in Settings
- `x` stops a load; the same button refreshes once loaded
- Bookmark the current page

**(proposed)**
- Initial default engine: DuckDuckGo
- Shows domain and connection security; tap for the full URL
- Hides on scroll down, returns on scroll up
- Sits just inward of the pill when both share an edge
- Back and forward via gestures and the `⋮` menu
- Bookmarking opens a speed-dial folder picker

### Tab tree

- Tabs opened from the current tab become its children
- A parent has an arrow to fold/unfold its branch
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

### Speed dial (bookmarks)

Modelled on Vivaldi's Speed Dial: a grid of icons and folders, shown by default in every new tab.

**(proposed)** Drag to arrange; import/export as an HTML bookmarks file.

### Ad blocking

uBlock Origin, enabled or disabled from the contextual menu.

**(proposed)**
- Install the Mozilla-signed add-on from addons.mozilla.org; do not vendor its source
- The menu switch is global; per-site control stays in uBlock's own popup, which the app must display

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
  GeckoView's POM pulls in `com.google.android.gms:play-services-fido` (Google Play Services licence, not on
  this list). Decide whether to keep or exclude it.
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
Releases: `gh release create` on the GitHub repo (name and visibility not yet decided, see below).

- Version lives in `app/build.gradle.kts`: `versionName` (0.0.N) and `versionCode`. `versionCode` only goes up.
- Signing: key `~/.android/epicormick-release.jks`, alias `epicormick`, passwords in the gitignored
  `keystore.properties` at the repo root. Never commit either. Debug and release use this one key, so either
  installs over the other. Back both up offline: losing the key means users cannot update in place.
  Without `keystore.properties`, release is unsigned and debug uses the default debug key.
  Never sign a release with the Android debug key.
- Certificate SHA-256 must be `01:5C:94:CE:5A:8E:41:75:C5:1B:DA:14:A8:81:DF:17:13:18:BF:25:EA:C6:E6:89:D0:DF:63:EE:00:D4:30:05`.
  Check with `apksigner verify --print-certs <apk>`; check package and versions with `aapt2 dump badging`.
- Flow: branch from `main`, bump version, `./gradlew testDebugUnitTest lintDebug assembleRelease`, copy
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

Build step 1 in progress: GeckoView page with pill and address bar (single tab). v0.0.1 debug-tested on the
tablet (2026-11-29): URL and search entry, back/forward, stop/reload, rotation, and back at the first page
closes the app (hand-confirmed by Thomas, along with reload).
The pill's `[n]`, gear and the bookmark button are disabled placeholders; `+` only focuses the address bar.

Fixed after that test and re-checked on the tablet: the address bar reverts to the committed URL after Stop,
the progress bar overlays the page, and `+` selects the whole URL. A plain tap on the address bar places the
cursor so you can type (hand-confirmed); long press selects the whole URL. A manual launch brings the app to
the front (hand-confirmed), so the earlier launch-to-home was an adb artefact.

Testing over adb: guard every `input` call. Check that the resumed activity is `org.epicormick.browser`,
that `dumpsys power` says `mWakefulness=Awake`, and that `dumpsys window` has no `isKeyguardShowing=true`
(the focused window must not be NotificationShade). An unguarded tap once launched another app, and a
guard that only checked the activity let input go to a locked, dozing screen. Never try to unlock the
tablet; ask Thomas to.

Build steps 2 and 3 done in minimal form: tree model with persistence (`:core-tree`, unit tested),
`TabManager`, and a list-style tree panel (select, fold, close, lock, long-press menu, undo bar, drag
grip to move). Checked on the tablet: several tabs, tree panel, favicons, drag onto a node, a tap on the
address bar selects the whole URL. Not yet checked on the tablet: lock, close branch/others, undo bar,
restore after process death. Not built: mind-map drawing, pan/zoom, long-press `+` for a new root.
Favicons: GeckoView has no favicon callback, so `FaviconStore` fetches `https://<host>/favicon.ico`
itself (same host, no cookies, 256 KB cap, cached in cacheDir) after a page loads. Sites that only
declare icons in `<link>` tags show a letter.

## To confirm before first release

- GitHub repository name and visibility
- All items marked **(proposed)**
