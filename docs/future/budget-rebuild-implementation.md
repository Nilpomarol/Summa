# Budget rebuild implementation plan

Working directory: C:\Personal\Gestor-finances-V7
Baseline: desktop at adfee2f, schema 23. This is a plan for a new implementation session.

## Start here

Read [AGENTS.md](../../AGENTS.md) and check the current branch, working tree and schema version. Read [the proposal](budget-rebuild.md) for owner context. This plan incorporates the review and supersedes the proposal where they differ. Recheck paths and work already done before editing. Coordinate overlapping edits with Claude and preserve unrelated work. Stay in this checkout. Do not commit, push or create branches unless requested. Use isolated synthetic fixtures only. Never open the owner's database in %APPDATA%\Summa or run against real phone data.

Implement in order, starting with shared logic. Keep both apps compiling at each step. Switch the pages and notification rules together once the new model works. Avoid permanent parallel calculators or feature flags. If a session ends mid-task, report completed slices, remaining work and test results.

The owner should be able to answer three questions quickly. How much can I spend this week? Which payment might leave an account short? What should I adjust next month? Use resource-backed Catalan throughout both apps. Keep technical work in English.

## 1. Shared contract and budget calculations

Start in android/core with BudgetRepository.kt, Budgets.sq, MonthPlan.kt, TemplateRepository.kt and RecurringAdvancer.kt. Read the budget and recurring sections of docs/product.md and docs/data-contract.md. Check shared/queries/v_actual_expense.sql, v_actual_income.sql and v_account_flow.sql before changing queries.

### Persist the two choices

- Add an optional saving target in integer cents to the monthly total and its monthly versions. Preserve the existing spending limit as the operative total. Allow zero saving. For legacy totals leave the target unset. Keep manual total entry available, including for owners without recurring income.
- Setup suggests regular income at stated owner amounts, excluding irregular income. Let the owner edit the estimate. Store the positive difference between expected income and target as the total. The accepted income baseline is recoverable as total plus target. Warn when the inputs leave no valid positive limit and offer adjustment. When income changes, show the proposed new total and require acceptance. A late December salary can fund January without changing its ledger date or counting it twice.
- Add an optional expected owner reimbursement in cents to expense templates. Unset means no automatic credit. Offer the smaller of the last two occurrences' active owner refund totals only if both are positive. Apply only after acceptance. Allow edit and removal. Never infer consent from existing data.
- Use the next available migration number. Update fresh schema, constraints, version writes and reads, SQLDelight bindings, template editing, backup validation, sync records and version compatibility as applicable. Preserve existing IDs, limits, inclusions, archived rows and version history. Check all write paths for accidental clearing of the new values. Test upgrading a populated synthetic v23 database and round-tripping both settings across platforms. Follow AGENTS.md for shared-contract tests and docs.

### Derive spending once

Current planSpend groups by category and recurring flag. Add a focused detailed query over canonical actual expense retaining original expense identity, effective date, category, template link and exclusion flags. Link refunds through the original expense. Use canonical signed owner amounts, including partial refunds. Keep aggregate callers working where appropriate.

1. Apply the total's trip and one-time switches first. Count a purchase excluded by both once. Show excluded spending against saving. Keep planned remaining trip costs separate from actuals.
2. Classify each included expense and its refunds exactly once. Monthly or shorter recurring expenses are commitments. Longer recurring expenses are periodic. Other purchases are day-to-day. Use the actual occurrence link, including manually matched bills. Keep paid occurrences when a template is paused or ended. Only active templates add future dues. Reuse matching, split rescaling, expected variable amounts and the recurrence cursor. Check overdue, skipped, early and already recorded occurrences. Surface missing estimates.
3. For monthly commitments use paid canonical net plus outstanding owner dues less pending expected reimbursements. Cap each expectation at its owner cost. On first actual refund replace the estimate with actuals, including further partial refunds. After 30 days without a refund drop the estimate. Show outstanding refunds separately, including across month boundaries. A late refund corrects its original expense month. Never credit expected refunds to account cash or canonical actuals.
4. Provision only periodic recurring expenses. Keep yearly category limits as independent tracking, with no automatic provision or percentage notification. For a cost every N months spread the expected net owner cost across N months. Convert years to months. For custom day/week schedules use the existing recurrence calendar to annualise longer intervals and document the boundary, including four-week versus monthly schedules. Allocate residual cents deterministically. Count a due payment's actual in periodic spending, charge only its provision to the plan and show the full upcoming cash requirement. This is a planning allowance. No reserve balance, money movement or implied accumulated savings. Show the next bill and due date even in the first month.
5. Monthly category limits become optional watches on day-to-day spending only, including children. Preserve existing caps and suggest reviewing redundant ones. Keep uncategorised spending in day-to-day. Remove the planned Altres remainder. With no total, show actuals and any watches, offer setup and suppress allowance alerts.

For any inclusion combination assert the following independently against canonical SQL.

    included actual = paid commitment actual + periodic actual + day-to-day actual
    all actual = included actual + excluded actual
    realised saving = actual income - all actual
    day-to-day budget = monthly total - planned commitments - periodic provision
    month left = day-to-day budget - day-to-day actual

Keep actual saving distinct from the target and planning estimates. A periodic payment changes actual saving in full. Show the difference between provision and payment when explaining the result. For past months use versioned totals and actuals. Avoid reconstructing old commitments from today's templates.

### Weekly allowance

Use local Monday–Sunday weeks clipped to the month. Calculate in integer cents with a deterministic rounding rule. Keep negative remainders visible.

    opening = day-to-day budget - day-to-day spent before clipped week start
    allowance = opening × clipped week days / days from clipped start through month end
    week left = allowance - day-to-day spent in this clipped week

Recompute after edits, late entries and refunds. An overspent week reduces future allowances. A higher bill immediately reduces the month and recalculates the week. No weekly overspend notification or automatic one-time suggestion.

Test MonthPlanTest and BudgetRepositoryTest with these examples and edge cases.

- €2,000 income, €400 target, €950 commitments, €150 provision and €158 ordinary spending leave €342. A €15 bill increase leaves €327.
- €600 over 30 days with seven days in the first week gives €140. Spending €180 leaves €420 for 23 days. The final clipped week receives the exact remainder. Cover February, a Sunday month start, negative amounts and prior-week refunds.
- €800 owner cost with €300 expected refund plans €500. A €250 refund makes it €550. No refund by expiry makes it €800. Also test a shared bill where owner and cash amounts differ.
- €120 every two months provisions €60 monthly. €600 yearly provisions €50 even with overlapping parent and child yearly limits. Test all inclusion combinations, archived refunds and split expenses.

## 2. Account projection and alert rules in core

Build one evaluator for current conditions used by both Home screens and Android delivery. Keep delivery state local. Use the same input date and snapshot across calculations.

- Project each account from today through the next 14 calendar days, including overdue unpaid items once. Use canonical physical flows. v_account_balance includes future-dated entries, so derive the opening position before today from canonical flows and apply dated recorded entries exactly once. Merge outstanding scheduled cash flows, including both transfer legs and known settlement directions. Respect the payer, full account amount and actual cash dates. Flag unknown amounts and distinguish estimates. For uncertain same-day order evaluate debits first and label the risk.
- Continue through income and across month boundaries. Report the first breach, minimum balance, shortfall, date and counted payments. Use the configured threshold or zero. Preserve existing low-balance preferences. A €200 balance followed by €300 income and €700 rent must warn of a €200 shortfall.
- Include recorded account contributions. Unscheduled future shared-account top-ups are missing from the personal forecast. Say so in the detail and show when the shared account needs funding. Defer recurring contributions.
- If commitments plus provisions meet or exceed the total, show a plan-fit issue in app and suppress depletion alerts. Otherwise alert immediately when month left reaches zero or below. Starting on day 8 warn when remaining per day including today is below half the original daily allowance on two consecutive local dates. Compare without rounding. Persist the first observed date per month locally, reset on recovery and avoid counting repeated same-day checks. Test missed evaluations and month rollover. Keep category excess on Home only.
- Send one spending notice per active episode, at most one per local day. Prioritise exhaustion over pace and recheck delayed candidates. Account shortfalls are independent and urgent. Withdraw resolved notices by stable ID, including after edits, sync, archiving or disabling. Preserve recurring reminders, trip and backup behaviour. Test concurrent refreshes, restarts and recovery followed by a new breach.

## 3. Shared UI and Android

Use android/ui for shared state and reusable components. Trace BudgetsViewModel, BudgetsScreen, Home, category details, template editing and the movement save flow. Follow docs/design.md.

- Lead Home with “Et queden 86 € aquesta setmana” and the monthly remainder directly below. Show actionable account warnings with amount and date. Handle deficits explicitly.
- Show a drill-down from expected income and saving target to total, commitments, provisions, day-to-day and exclusions. Let the owner inspect approved reimbursements, edit estimates, link existing bills and review watches. Reuse the recurring setup and matching flow. Never silently remove limits.
- On saving an expense show the updated weekly figure in the existing confirmation. For excluded spending show its saving impact. Keep manual one-time marking.
- Wire FinanceNotificationCoordinator and NotificationRules to the evaluator. Refresh on relevant writes, startup, boot, local date changes, successful sync changing local data and unique daily WorkManager work. Reuse existing permission checks and settings. Ensure stale plan and yearly notifications are cleared on transition. Test NotificationRulesTest and BudgetsViewModelTest.

## 4. Windows and month-end review

Update android/desktop HomePage, BudgetsPage, CategoriesPage and related editors using the same model. Keep useful desktop tables, actual history and yearly tracking. Check parity with Android using identical fixtures. Defer financial tray notices.

During the first seven days show last month's actual income, all actual spending, realised saving and the versioned target when available. Offer at most two evidence-based adjustments, such as updating a recurring estimate or reviewing an exceeded watch. Require acceptance and apply changes prospectively. Refresh the review after late refunds. Omit unsupported suggestions when history is sparse.

## 5. Release checks

Remove obsolete forecast consumers and monthly plan alert paths once both apps use the new model. Keep independent Analysis features. Update docs/product.md and docs/data-contract.md for durable rules. Check migrations, old backups, sync and mixed-version handling before release. Run focused tests during each slice, then from android/ run:

    .\gradlew.bat :core:test :ui:desktopTest :app:testDebugUnitTest :desktop:test
    .\gradlew.bat :app:assembleDebug

From the repository root run the shared-contract harness:

    dotnet test .\windows\GestorFinances.Tests\GestorFinances.Tests.csproj

Replay synthetic months day by day with only information available on each date. Verify no speculative day-one spending alert, no double-counted refund or payment, timely genuine shortfall alerts and withdrawal after resolution. Verify both apps display the same figures. Report any unverified checks and remaining limitations.
