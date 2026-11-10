# Finance Controller

Offline-first personal finance planner for Android, written in Kotlin and Jetpack Compose.
Built for two devices: a Galaxy A52 (compact, one-handed) and a Galaxy Tab S6 Lite (master-detail, S Pen).

## Build

```
./gradlew :core:domain:test :app:assembleDebug
```

The APK lands in `app/build/outputs/apk/debug/app-debug.apk`. Every push to `main` runs the same
commands in GitHub Actions and uploads the APK as the `app-debug` artifact.

Requirements: JDK 17, Android SDK 35.

## Modules

| Module | Contents |
| --- | --- |
| `:core:domain` | Pure Kotlin. Models, repository contracts, Safe-to-Spend, runway, debt simulator, HLC, bank notification parser, Sankey graph and layout math, Markdown export. Unit tested. |
| `:core:database` | Room entities and DAOs, SQLCipher encryption, passphrase wrapped by an Android KeyStore key. |
| `:core:data` | Repository implementations, HLC stamping of every write, last-writer-wins sync store. |
| `:core:network` | LAN sync: Wi-Fi socket binding, NSD and UDP discovery, embedded Ktor server, AES-256-GCM envelopes, WorkManager job. |
| `:core:designsystem` | One UI theme, squircle surfaces, haptics, MVI base class, S Pen annotation layer. |
| `:feature:transactions` | Quick entry sheet with arithmetic keypad, ledger. |
| `:feature:sankey` | Canvas Sankey diagram with pan, zoom, selection and hover tooltips. |
| `:feature:planning` | Home, bills, income, tutoring ledger, debt planner, calendar, audit, settings and sync UI. |
| `:feature:widgets` | Glance widgets, Quick Settings tile, floating quick-entry activity, bank notification listener. |
| `:app` | Adaptive shell: bottom bar on compact windows, navigation rail and master-detail on wide ones. |

## How the numbers are computed

- **Safe to spend**: `(liquid balance − obligations due before the next income) / days until the next income`.
  It is recomputed from the live balance, so unspent money rolls over and overspending lowers the following days.
- **Runway**: `B(d) = B(d−1) + Income(d) − Committed(d)` for 30 days. A day below the safety buffer is a cash gap.
  A student with one prepaid lesson left adds an anticipated renewal deposit to the projection.
- **Debt planner**: avalanche or snowball with a constant monthly budget; the slider adds extra principal and
  shows months and interest saved against the baseline.

## Sync

Phone and tablet sync directly over the local Wi-Fi network. Nothing is sent to a server.

1. On one device open **More → Show code**, on the other **More → Scan code**. This shares a 256-bit key once.
2. While the app is open, devices find each other (`_finance_sync._tcp` over mDNS, UDP broadcast as a fallback)
   and exchange row deltas. A background job repeats this every 30 minutes on unmetered networks.

Rows carry a Hybrid Logical Clock timestamp; the newer write wins, deletions are kept as tombstones.
All sync sockets are bound to the physical Wi-Fi network, so an active VPN does not capture the traffic.
The embedded server listens on the Wi-Fi interface address only.

The delta cursors assume two devices. With three or more, rows relayed through a third device can be skipped
until both sides are paired again (re-pairing resets the cursors and triggers a full exchange).

## Permissions

- Notification access (optional): lets the on-device parser read bank notifications. The package allow-list is in
  `BankNotificationListener.BANK_PACKAGES`; the regex templates are in `BankNotificationParser`.
- Camera: only for scanning the pairing QR code.

## Installing and updating

Builds are signed with one fixed key, and the version code follows the CI run number, so a newer APK
installs over the old one without uninstalling. Use the `app-release` artifact.

One-time setup: add the repository secrets `SIGNING_KEYSTORE_BASE64` (the keystore, base64),
`SIGNING_STORE_PASSWORD` and `SIGNING_KEY_PASSWORD`. Locally, set the same names plus `SIGNING_KEYSTORE`
(path) to sign a build. Without them the build falls back to the debug key. Keep the key safe: an app
signed with a different key cannot be updated and must be uninstalled first.
