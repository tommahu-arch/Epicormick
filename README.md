# Epicormick

An Android tablet browser with tree-style tabs and a minimal, island-based UI, built on GeckoView (Firefox's engine).

The name comes from epicormic shoots: new growth from dormant buds on a trunk or branch.

Target device: Samsung Galaxy Tab S12 Ultra (arm64-v8a, Android 10 or later). No root, no telemetry, no analytics.

## Features

- **Tree tabs.** A tab opened from another becomes its child. Fold and unfold branches, drag to restructure, lock a tab or a branch, close a tab / a branch / all other branches, undo for every close, recently closed tabs. A magnifier at the top of the tree filters tabs by title or address.
- **Islands.** A pill (tab count, new tab, private mode, home, menu, settings) and an address bar with the search engine, uBlock Origin shield, connection lock, bookmark and share buttons.
- **Split view.** Two panes, each with its own pill and address bar. Portrait: horizontal separator; landscape: vertical. Drag the separator, double-tap to reset.
- **Private tabs** behind a fingerprint or screen lock, kept apart from the normal tabs, with no history.
- **Speed dial, bookmarks and history.**
- **Ad blocking** with uBlock Origin (installed from addons.mozilla.org, not bundled).
- **Tracking protection** (Firefox's Enhanced Tracking Protection: off, standard, strict) and a lock panel with the connection, what was blocked and the parsed certificate.
- **Search engines**: Google (default for normal tabs) and DuckDuckGo (default for private tabs). The icon in the address bar switches engine for the tab.
- **Page tools** in the menu: find in page (also Ctrl+F), translate this page, save as PDF, print, full-page screenshot, user agent (per tab or per site), downloads.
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

MPL-2.0. See `LICENSE`. Dependencies are Apache-2.0, MIT, BSD, ISC or MPL, apart from the Google Play Services FIDO library that GeckoView's POM pulls in.
