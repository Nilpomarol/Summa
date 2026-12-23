# Data Contract

## Authority

The SQL files are the field-level authority:

- `shared/schema/schema.sql` — fresh-install schema;
- `shared/migrations/` — ordered forward migrations;
- `shared/queries/` — canonical finance views/queries;
- `shared/golden/` — focused procedural finance cases.

The current schema version is `24`.

The Kotlin `:core` module consumes the contract through SQLDelight and is shared by the Android and desktop apps; its tests check the contract and the golden vectors.

## Core integrity

- Money is integer euro cents; ledger amounts are positive and type/related fields determine meaning.
- Movement `date` is a local calendar date; `*_at` fields are UTC instants.
- Transfers use different source/destination accounts.
- Split lines are absolute non-negative amounts and reconcile with their split total. Every split belongs to a movement.
- An expense has one movement identity whoever paid it. `payer_person_id` is NULL when the owner paid from `account_id`. An expense another person paid names that person, has no account, never recurs, and carries a split whose owner line is what the owner owes the payer. Who paid is read only from `payer_person_id`, never from a split's shape: an owner line of 0 can also mean the owner paid entirely for someone else.
- Normal absence uses `archived_at IS NULL`; finance data is normally soft-deleted.
- Database constraints are the final structural-integrity boundary; app validation should provide clearer Catalan feedback before they are hit.

## Canonical finance truth

These meanings are derived and must not be persisted or independently recomputed in app code:

- account flow and physical balance;
- account value / owner patrimonial share;
- actual income and expense;
- person debt/balance;
- trip actual expense;
- savings-goal progress and account allocation.

`v_movement_summary` is a read projection for the current ledger UI, not a reason to force every future platform or presentation concern into one universal model.

## Monthly plan history

`budget_versions` keeps what the monthly plan had each month: one row per monthly budget (the monthly total or a monthly category limit) and the month (`YYYY-MM`, the owner's calendar) its values apply from. A row with a NULL limit means the budget left the plan that month. `budgets` stays the plan in force now, and every write to a monthly budget writes the current month's version with it. A month's plan is each budget's latest version from that month or earlier. Months before the first plan may inherit its limits, but never a later saving target. Yearly limits and trip budgets keep no versions.

A monthly total and its versions can carry a nonnegative `saving_target_cents`. The positive spending limit plus this target is the income baseline accepted for planning. A null target means manual entry. Expense templates may carry positive `expected_refund_cents` for the owner. Migration 024 leaves all three fields null. Both settings travel with their parent records in same-version sync. Older backups acquire these fields on migration.

Planning groups signed `v_actual_expense` rows by the original expense, using its date, category, flags and template link. Each included net amount is a paid commitment, periodic payment or ordinary expense. Excluded amounts are counted once. Realised saving is `v_actual_income` less all actual expense. Only the plan applies estimates. Account projections use starting balances plus `v_account_flow` through today, then later recorded flows on their own dates and outstanding scheduled cash amounts through today plus 14 days. The payer account bears the full cost.

## Shared accounts

- `v_account_balance` is the physical account balance.
- `v_account_value` is the app owner's patrimonial share.
- Expense/income splits describe economic allocation independently from account ownership.
- Shared-account contributions/withdrawals move member money into/out of the account without becoming income, expense, settlement, or debt.
- Crossing between personal and shared ownership uses those explicit contribution/withdrawal semantics; same-ownership account movement may remain a transfer.
- Shared-account ownership percentages are stated proportions, not inferred per-member capital accounts.

## Savings goals

- Goals reserve existing money and do not create ledger flow.
- `dedicated_account` progress follows that account's canonical value.
- `allocations` progress comes from dated planning allocations.
- Over-allocation is a warning; impossible negative reservation states remain invalid.

## Golden rules

Keep golden vectors only for rules where exact behaviour matters across implementations, such as:

- split rounding;
- recurring advancement/rescaling;
- duplicate detection;
- refund actuals;
- debt balance/consumption;
- account-flow edge cases;
- goal progress.

When intentionally changing one of these rules, update the focused expected case together with the implementation. Do not weaken tests merely to make code pass.

## Changing the contract

For a genuine schema/canonical-finance change:

1. Update `schema.sql` for fresh installs.
2. Add a forward migration and bump `meta.schema_version`; do not rewrite shipped migrations.
3. Update only the affected canonical SQL and focused golden cases.
4. Update the Kotlin bindings. The `:core` build generates its SQLDelight inputs from `shared/`: migrations and non-view queries (exposed under their camelCased file name) are discovered automatically; a new `v_*.sql` view must be added to the dependency-ordered `sharedViewFiles` list in `android/core/build.gradle.kts`.
5. Update the affected mappings and tests.
6. Update this document only if a durable meaning changed.

Do not turn ordinary Android UI/repository work into a shared-contract change.

## Verification

Kotlin, when affected:

```powershell
.\gradlew.bat :core:test :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
```

## Planned investment semantics

Investment valuation is future product work. When implemented, market value must stay separate from ledger cash flow and actual income/expense. Details belong in [backlog.md](backlog.md), not in the current schema contract until the feature is implemented.
