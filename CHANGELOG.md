# Changelog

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
