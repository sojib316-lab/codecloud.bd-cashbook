# CodeCloud.BD Cashbook

Premium navy/gold cashbook app — Cash In / Cash Out, multiple books, net balance,
search, reports, CSV backup restore/export, and optional online sync with your own server.

## Android app
Kotlin + Jetpack Compose, offline-first (Room). Android 8.0+.

- Multiple books, entries with amount/date/time/remark/category/payment mode/contact
- Edit/delete entries, running balance, search, category & monthly reports
- CSV import/export in the common cashbook backup format
  (`Date,Time,Remark,Entry by,Mode,Cash In,Cash Out,Balance`)
- Optional sync: set your server URL + token in Settings
  (default placeholder: `https://your-server.example/cashbook`)

Build: GitHub Actions workflow `build-apk.yml` (place it at `.github/workflows/build-apk.yml`)
or locally `./gradlew :app:assembleDebug`.

## Self-hosted server + web (optional)
`server/` contains a PHP/MySQL sync API and `web/index.html` a single-file web version.

1. Create a MySQL database and import `server/schema.sql`.
2. Copy `server/api.php`, `server/.htaccess` and `web/index.html` into a `cashbook/` folder on your hosting.
3. Copy `server/cashbook-config.example.php` one level **above** that folder as `cashbook-config.php`,
   fill in DB credentials and `token_hash` = SHA-256 of a long random token you choose.
4. In the app/web, enter your server URL (e.g. `https://your-server.example/cashbook`) and the plain token.

Sync is last-write-wins by `updated_at` with tombstones for deletes. Keep your token secret —
anyone with it can read/write your cashbook.

Made With Love By: Sojib Khan

## Accounts
Register with email + password, verify the 6-digit code sent by email, then log in.
First setup needs internet; afterwards the app works fully offline (Room) and
syncs automatically when the connection returns. Each account's books/entries
are isolated server-side by user. Existing installs: run
`server/migration-accounts.sql` once, set `mail_from` in the config, deploy new `api.php`.
