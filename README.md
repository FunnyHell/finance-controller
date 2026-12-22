# Finance Controller

Offline-first personal finance planner for Android, written in Kotlin and Jetpack Compose.
It answers one question every day: how much can I spend today without missing a bill.
Phone and tablet layouts, S Pen annotations, home-screen widgets and Wi-Fi sync between your own devices.
No account, no server, no analytics. [Русская версия](README.ru.md) · [Privacy](PRIVACY.md) · [Changes](CHANGELOG.md)

## Features

- **Safe to spend today**: a daily allowance that reserves upcoming bills and lasts until the next income.
- **Quick entry** with an arithmetic keypad, from the app, a widget, the Quick Settings tile or a bank notification.
- **Editable history**: tap any record in the ledger, on Home, in the calendar or in the audit to change or delete it.
- **Custom categories** for expenses and income, with colours and types (living, fixed, debt, savings, income).
- **Bills and income**: recurring payments with "paid" tracking; the real amount can differ from the planned one.
- **30-day runway** with cash-gap warnings, a monthly calendar (phone and tablet), a debt payoff planner (avalanche or snowball).
- **Money flow** for any period and any set of accounts, as a Sankey graph, a table or charts; a monthly audit with Markdown export.
- **Bank notifications** are parsed on the device to suggest records in one tap.
- **Several accounts**: cards, cash, savings and credit cards with icons or pictures; transfers between them;
  notifications land on the right card by its last digits or banking app. Pull Home down to see every balance.
- **Loans**: who owes whom, how much and by when, with a reminder on the day; repayments in parts.
- **Credit cards**: debt below the limit is reserved from the daily allowance; purchases on credit are borrowing,
  paying the card back is the spending.
- **Widgets** with their own light, dark or system background and opacity (long press a widget › Settings).
- **Notes** over the money flow and the audit, with a finger or the S Pen (hold the pen button to erase).
- English and Russian; any currency symbol.

## Install

Download the APK from [Releases](../../releases) and open it on the phone. Android 10 or newer is required.
Updates install over the previous version as long as they come from the same release channel.

Google Play Protect may warn about an app from an unknown developer: tap **More details → Install anyway**.
On Android 13+ the notification access switch for a sideloaded app is greyed out until you allow it in
**Settings › Apps › Finance Controller › ⋮ › Allow restricted settings**.

## Build

```
./gradlew :core:domain:test :app:assembleDebug
```

The APK lands in `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions runs the unit tests and the debug
build on every push to `dev`, `feat/**`, `fix/**` and on pull requests. Every push to `main` additionally builds a
signed release APK and publishes it in **GitHub Releases** (tag `v<version>-<build>`); take the newest APK there.

Requirements: JDK 17, Android SDK 35.

## Modules

| Module | Contents |
| --- | --- |
| `:core:domain` | Pure Kotlin. Models, repository contracts, Safe-to-Spend, runway, debt simulator, HLC, bank notification parser, Sankey graph and layout math, Markdown export. Unit tested. |
| `:core:database` | Room entities, DAOs and migrations, SQLCipher encryption, passphrase wrapped by an Android KeyStore key, localized first-run data. |
| `:core:data` | Repository implementations, HLC stamping of every write, last-writer-wins sync store. |
| `:core:network` | LAN sync: Wi-Fi socket binding, NSD and UDP discovery, embedded Ktor server, AES-256-GCM envelopes, WorkManager job. |
| `:core:designsystem` | One UI theme, squircle surfaces, haptics, MVI base class, S Pen annotation layer, shared strings (`values`, `values-ru`). |
| `:feature:transactions` | Quick entry sheet with arithmetic keypad, ledger, transaction editor, shared forms and labels. |
| `:feature:sankey` | Canvas Sankey diagram with pan, zoom, selection and hover tooltips. |
| `:feature:planning` | Home, bills, income, debt planner, calendar, audit, categories, settings and sync UI. |
| `:feature:widgets` | Glance widgets, Quick Settings tile, floating quick-entry activity, bank notification listener. |
| `:app` | Adaptive shell: bottom bar on compact windows, navigation rail and master-detail on wide ones. |

## How the numbers are computed

- **Safe to spend**: `(liquid balance − obligations due before the next income) / days until the next income`.
  It is recomputed from the live balance, so unspent money rolls over and overspending lowers the following days.
- **Runway**: `B(d) = B(d−1) + Income(d) − Committed(d)` for 30 days. A day below the safety buffer is a cash gap.
  Unpaid bills stay due until marked paid; a past income date is never projected again, the schedule simply
  continues with its next occurrence.
- **Debt planner**: avalanche or snowball with a constant monthly budget; the slider adds extra principal and
  shows months and interest saved against the baseline.

## Sync

Phone and tablet sync directly over the local Wi-Fi network. Nothing is sent to a server.

1. On one device open **More → Show code**, on the other **More → Scan code**. This shares a 256-bit key once.
2. While the app is open, devices find each other (`_finance_sync._tcp` over mDNS, UDP broadcast as a fallback)
   and exchange row deltas. Searching runs in 20-second windows (on opening, after a change, on **Sync now**);
   in between only the registered mDNS service and the TCP server stay up. Nothing syncs in the background,
   so the app does not need unrestricted battery use.

Rows carry a Hybrid Logical Clock timestamp; the newer write wins, deletions are kept as tombstones.
All sync sockets are bound to the physical Wi-Fi network, so an active VPN does not capture the traffic.
The embedded server listens on the Wi-Fi interface address only.

The delta cursors assume two devices. With three or more, rows relayed through a third device can be skipped
until both sides are paired again (re-pairing resets the cursors and triggers a full exchange).

## Translations

UI strings live in `core/designsystem/src/main/res/values/strings.xml` (English) and `values-ru` (Russian);
first-run account and category names are in `core/database/src/main/res`. To add a language, copy both files into
`values-xx`, translate them and add the locale to `app/src/main/res/xml/locales_config.xml`.
On Android 13+ the language can be changed per app in **More › Language**.

## Permissions

- Notification access (optional): lets the on-device parser read bank notifications. The package allow-list is in
  `BankNotificationListener.BANK_PACKAGES`; the regex templates are in `BankNotificationParser`.
- Camera: only for scanning the pairing QR code.

## Signing

Builds are signed with one fixed key, and the version code follows the CI run number, so a newer APK
installs over the old one without uninstalling.

- CI: repository secrets `KEYSTORE_BASE64` (the keystore, base64), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`
  (the older `SIGNING_*` names are still accepted). Without them the release job stops instead of publishing an APK
  that could not be updated.
- Local builds: `~/.android-keys/finance-controller-release.properties` with `storeFile`, `storePassword`,
  `keyAlias`, `keyPassword` (or the same environment variables as CI). Without a key the build falls back to the
  debug key.

Keep the key safe and out of git (`*.jks` and `*.keystore` are ignored): an app signed with a different key cannot be
updated and must be uninstalled first.

## Cloud sync (optional)

Besides Wi-Fi sync, devices can sync through your own server. Rows are encrypted on the device with the pairing key; the server only relays them (last-writer-wins by HLC).

```bash
# on the server (Linux, Docker is installed if missing): the kit from the GitHub Release
tar xzf finance-controller-server-kit-<tag>.tar.gz && cd finance-controller-server
bash setup.sh            # no arguments, no questions; prints http://<public IP>:8084 and the port to forward
```

The kit (`deploy/kit`, built by `python3 tools/make_server_kit.py`) needs no sources: it runs the published image plus an updater that pulls new releases every 5 minutes. Running `setup.sh` again is safe, data stays in `data/`; an `.env` from the HTTPS era is converted and the old `~/edge-gateway` is removed. Forward TCP port 8084 on the router; port 80 is not used.

In the app: More › Sync › Cloud sync, enter `http://<public IP>:8084`, pair devices first. The connection is plain http without certificates (owner's decision): rows stay encrypted on the device, but the vault id (the server's "password") travels unencrypted.
The image is `ghcr.io/funnyhell/finance-controller-server`; every release also attaches `finance-controller-server-<tag>.tar.gz` (`docker load < …`).
