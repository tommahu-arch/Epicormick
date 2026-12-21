# Epicormick privacy policy

Last updated: 21 December 2026

Epicormick is an open source web browser for Android. Its developer runs no server for it and **receives no data
about you or your use of the app**. Epicormick contains no advertising, analytics, telemetry or crash reporting of
its own.

## What stays on your device

Open tabs, history, bookmarks, the list of downloads, settings, remembered user agents, cached site icons, and the
cookies and site data that websites store. Android's cloud backup is turned off for the app. Uninstalling it removes
this data, but not files you saved or a sync folder you chose.

Private tabs keep no history, and their tabs, cookies and cache are not saved. A bookmark you save from a private
tab is an ordinary bookmark.

## Who the app contacts

A browser talks to the network. Epicormick does so in these cases:

- **Websites you visit**, which receive what any browser sends them, including your IP address. After a page loads,
  the app asks that site for its icon, without cookies (not for private tabs).
- **Your search engine** (Google or DuckDuckGo) when you submit a search, and to fetch its icon. Suggestions in the
  address bar come from your own history and are not sent anywhere.
- **Mozilla**: to check once a day whether a newer engine has been published (`maven.mozilla.org`); to install and
  update the uBlock Origin extension if you use it (`addons.mozilla.org`); and to download translation models when
  you translate a page. The browser engine, GeckoView, may also contact Mozilla and its partners for its own
  functions, such as security and blocking lists.
- **Library repositories and osv.dev**: when you open Software dependencies (if the last check is a day old) or press its refresh button, Epicormick asks
  Google's Maven repository, Maven Central and JitPack for the newest version of each library it is built from, and
  osv.dev for known vulnerabilities in them. Only the names and versions of those libraries are sent: the same list
  for every user, nothing about you. Nothing is asked in the background.
- **Your password manager or Android's credential service** when a website asks for a passkey.

These services have their own privacy policies.

## Sync and backup (optional, off by default)

Sync is available from version 0.0.12. Until you turn it on, nothing is created or sent.

When you turn it on, Epicormick stores these in a place you choose (a folder on your device, or your own cloud
account):

- your bookmarks;
- for each device: its name and type, its settings (except the download folder), and your remembered user agents,
  which name the sites they apply to. Up to 30 earlier versions are kept so you can restore them.

History, open tabs and private tabs are never stored there.

Everything listed above is **encrypted on your device before it is written** (AES-256-GCM, with a key protected by
your password through Argon2id). The storage provider can see that the files exist, their random names, sizes and
times, but not their content. Neither the developer nor the provider has your password; if you lose it, the stored
copy cannot be recovered.

To delete the stored data, turn sync off and delete the `Epicormick` folder.

### Google Drive

If you choose Google Drive, you sign in through Google. Epicormick asks only for permission to manage **the files it
creates** (`drive.file`); it cannot see the rest of your Drive. It uses that access solely to store and retrieve the
encrypted files described above. The access is used on your device only: nothing from your Google account is sent to
the developer or to anyone else, used for advertising, or read by a person. You can withdraw the access at any time
in your Google account's settings.

Epicormick's use of information received from Google APIs adheres to the
[Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy),
including the Limited Use requirements.

### pCloud

Available from version 0.0.14. If you choose pCloud, you sign in on pCloud's own page, shown in a private tab that
keeps nothing afterwards. Epicormick is given access to its own folder only, and uses it solely to store and
retrieve the encrypted files described above. It does not read or keep your pCloud password: pCloud gives it an access token,
which stays on your device, encrypted with a key held by Android, and is used only with pCloud's servers. Turning
sync off deletes the token from the device; you can also withdraw the access in your pCloud account's settings.

## Changes and contact

Changes to this policy are made in this file; its history is public. Questions:
<https://github.com/tommahu-arch/Epicormick/issues>
