# Changelog

## Unreleased

- The sync server no longer needs certificates: `deploy/kit` (compose with the server and an updater, `setup.sh`, `.env`, `README.txt`)
  is built by `tools/make_server_kit.py` and attached to every release. On the server: unpack and run `bash setup.sh`
  (no arguments or questions); the app connects to `http://<public IP>:8084`. The nginx/certbot gateway, `PUBLIC_HOST`,
  `HTTPS_PORT` and the IP/domain modes are gone; an old `.env` is converted and `~/edge-gateway` is removed on the next `setup.sh`.

## 1.6.0

- Cloud sync through your own server (More › Sync › Cloud sync). It reuses the pairing key: rows are encrypted
  on the device (AES-256-GCM), the server only relays them and never sees the content. Works over mobile data too.
- New `:server` module (Ktor + SQLite) and a Docker image `ghcr.io/funnyhell/finance-controller-server`,
  published with every release; `deploy/server` (since replaced by `deploy/kit`) has a compose file with an updater that installs new releases automatically.

## 1.5.0

- Debts & loans as a section of its own (Plan › Debts & loans on the phone, a detail tab on the tablet):
  totals "Owed to me" / "I owe", progress bars, statuses (active, partly repaid, overdue, closed) and highlighting
  of deadlines within 3 days.
- Partial repayments are kept as a history; each can be booked on an account or recorded only in the loan, and
  deleting one rolls back its transaction. Editing or deleting the transaction in the history updates the loan.
- Loans get a contact and an optional currency. A loan in another currency is not booked on accounts and not
  reserved from Safe-to-Spend.
- Reminders 3 days before the deadline and on the day.
- Loans and their repayments sync over Wi-Fi and are included in the Markdown / Obsidian export.
- Database version 7: existing repayments are moved into the new history without data loss.
- Releases: every merge into `main` publishes a signed APK in GitHub Releases.

## 1.4.0

- Debt planner includes credit cards with debt; tap one to set its interest rate and minimum payment
  (5% of the debt is assumed when none is set).
- Loans (Plan › Loans): money I borrowed or lent, who, how much, an optional deadline with a reminder on the
  day, and repayments in parts. Loan money is neither income nor spending. A borrowed sum with a deadline is
  reserved from the daily allowance, shows among the upcoming bills, and "Paid" there records the repayment.

## 1.3.0

- Credit cards: an account type with a credit limit. Enter what the bank shows as available; anything below the
  limit is debt. Purchases on credit are kept with their categories but count as borrowing; paying the card back
  is the spending (group "Debt"). Debt is reserved from the daily allowance.
- Transfers between accounts (quick entry, editor); a transfer to a credit card is its repayment.
- Home: under the entry buttons an arrow and the total on accounts; pull the list down to see every account,
  with "Pay off" for credit card debt. The area below is a lifted panel.
- Account icons: emoji, colour or a picture from the gallery.

## 1.2.0

- Money flow: choose the period (week, month, quarter, year or any dates) and step through it with ‹ ›.
- Money flow: limit the report to one or several accounts.
- Money flow: three views — the flow graph, a table (totals, expenses by category, income by source,
  accounts, days/weeks/months) and charts (income and spending over time, category and source shares).

## 1.1.0

- Several accounts and income sources: add, rename and delete accounts; link each one to card endings and a banking app.
- A recognised bank notification is booked on the account with the matching card digits, else the one linked to that
  banking app, else the default account; the prompt shows which account it chose.
- Separate default accounts for expenses and income; quick entry picks the right one and can be switched with one tap.
- Calendar tab on phones.
- Widget settings moved to the widget itself (long press › Settings on Android 12+); each widget has its own background and opacity.
- Battery: removed the 30-minute background sync job; device search while the app is open runs in short windows
  instead of non-stop beacons and a held multicast lock. Unrestricted background use is no longer needed.
- Notes on charts and reports: pen, eraser, undo and clear; works with a finger, and the S Pen erases while its button is held.

## 1.0.0

- Edit or delete any past record: tap it in the ledger, on Home, in the calendar or in the audit.
- Custom categories for expenses and income (name, type, colour); income records now use categories too.
- Currency picker with common currencies and a custom symbol.
- English and Russian translations; per-app language on Android 13+.
- Bills: confirm the real amount when marking a bill paid and optionally use it as the next estimate.
- Widgets: adaptive layouts down to 2×1, background theme and opacity.
- Bank notifications: more formats recognised, more currencies, diagnostics of unrecognised notifications.
- Debt planner chart explained with a legend and axis labels.
- Fixed: a past expected-income date made the whole balance spendable in one day and added phantom income to the runway.
- Fixed: the sync server read request bodies of any size; messages are now limited to 32 MB.
- Fixed: a monthly bill on the 29th–31st moved to an earlier day for good after a short month; it now returns to its own day.
- Removed the tutoring ledger (existing data is dropped by a database migration).
