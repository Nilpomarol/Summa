# Product

## Purpose

Summa is a private, local-first personal finance app for one person. It is euro-only, Catalan-first, and does not require a hosted account or bank connection. Android is the working product and the implementation authority; a Windows desktop app runs on the same data and rules (see `docs/desktop.md`).

## Current capability

First-time setup is one screen: a brief local/privacy message and a first personal account with a name and starting balance. Bank type, default-account status, and starter categories use safe defaults; account settings remain editable in Accounts. Creating the account opens Home, whose empty activity offers a new movement. Any existing account, including an archived one, bypasses onboarding on launch; an existing user with no active account can create one from Home.

Android currently supports:

- personal and shared accounts;
- expenses, income, transfers, refunds, settlements, and shared-account contributions/withdrawals;
- categories, trips, tags, search, and filters;
- people, expense splits, shared income allocation, and derived debts;
- recurring templates and due-instance confirmation;
- weekly allowances, monthly watches, yearly limits and trip budgets;
- savings goals using a dedicated account or manual allocations;
- dashboard and period analysis;
- local notifications, themes, backup, and restore.

The Windows app, in `desktop`, does the same over its own copy of the data, which it keeps in step with the phone's over the local Wi-Fi.

Global movement creation offers Expense, Income, and Transfer. Refunds start from their source expense, settlements from a person's debt, and contributions/withdrawals from the shared account. These contextual operations retain their existing finance meaning. The normal movement form starts with its common fields and discloses uncommon sharing, trip/tag, recurrence, and additional metadata in related groups.

Movement history offers search and All, Expenses, Income, and Transfers as its primary filters. A single Filters sheet groups account, category, trip, and period, with common period presets and custom dates. Changes apply together; dismissing the sheet cancels them. Clearing filters preserves search. Specialist movements remain in All and search; contextual visits preserve supplied criteria and their Back path, while bottom-navigation visits reset to the global list.

Budgets lead with what was spent, of how much, rather than with what is left. Home shows this week’s and this month’s ordinary spending that way. On Android, account risks, excess category spending and last month’s closing are rows in its pending list; the desktop shows them in one list with the payments to record and the debts, and follows one account thirty days ahead with only recorded and recurring movements. Each warning can be dismissed on the device showing it: an account’s stays away until that account recovers, the others until the month ends. The first seven days include a review of last month’s actual income, spending, saving and any saving target. Account balance, net worth, recent movements, debts and active trips remain available.

Analysis centres on spending for a month or a year, optionally for one account. A month compares with a typical month (the average of up to three earlier months with activity); a month still running compares up to the same day and shows its pace against the typical month. A year compares with the previous year up to the same day. The page breaks spending down by category and trip (a category opens a sheet with its subcategories and last twelve months), by how it came about (recurring, variable, one-off), month by month, and shows net worth at each month end. Net worth for an earlier month is today's balance less the flow dated after it, so it counts opening balances before an account existed. On the desktop the comparison can also be chosen: the previous month, the same month last year, or any other month (for a year, any other year), each cut at the same day while the period runs. A "what changed" card there ranks the categories and trips that rose and fell most against it. The new desktop app compares a month with the one before it unless another is chosen, and its typical month is the average of up to twelve earlier months, as in its Categories. The Compose desktop can also analyse any interval of days (with presets for the last 3, 6 or 12 months and the current or previous quarter), drawn month by month or, under about two months, week by week, and compared with the interval of the same length before it or the same dates a year earlier.

## Durable product rules

1. Money is stored as positive integer euro cents. Type and related fields carry direction and meaning.
2. Movement `date` is a local `YYYY-MM-DD`; `*_at` fields are UTC instants.
3. Account flow, balances, actual income/expense, debt, trip actuals, and goal progress are derived; screens must not invent competing totals.
4. Normal finance deletion is recoverable soft deletion through `archived_at`.
5. Risky but valid actions warn and allow confirmation. Structurally invalid data remains an error.
6. The product has one app owner. Shared accounts reference known people but do not create app users, profiles, or authentication.
7. User-facing copy is resource-backed Catalan. Code and technical documentation are English.
8. The Android database may contain real data and must never be cleared or replaced casually.

## Finance meanings

### Account flow vs actual values

**Account flow** answers what physically entered or left an account. **Actual income/expense** answers what economically belongs to the app owner. Transfers, shared movements, refunds, and externally-paid expenses can make these values differ.

### Shared expenses and debt

Expense splits describe economic consumption. Funding/payer information describes where the money came from. Debt is derived from active expense splits and settlements; it is not an editable balance.

An expense another person paid is an ordinary expense with that person as its payer: it moves none of the owner's accounts, counts the owner's share as actual expense, and leaves the owner owing the payer that share. The owner's share is the whole amount or a split with the payer and anyone else. Changing who paid edits the same expense.

A settlement may consume all eligible debt or recurring-only debt. Consumption is chronological against debt that existed on the settlement date. Excess settlement remains directional credit for later eligible debt.

Shared-account balance, owner patrimonial value, economic split, and interpersonal debt are separate concepts. A shared-account-financed expense changes the account balance and actual expense according to the split but does not by itself create person-to-owner debt.

### Refunds

A refund belongs to an expense and reduces that expense's actual cost: it counts for analysis, budgets and trips on the expense's date and under its classification, whenever the money came back. Movement lists show the expense at its net cost instead of a separate refund row; an account's own history keeps the refund, since the money entered that account on its own day. Over-refunds are allowed after a warning. While it has active refunds, an expense can be edited but not changed into another movement type.

### Recurring activity

Templates describe future occurrences; confirmed occurrences become real movements. Editing one confirmed movement does not silently rewrite the template. Series changes are explicit.

An occurrence is expected on its date give or take the template's margin in days: its reminder opens at the start of that window and it is overdue once the window has passed. Notifications follow the same moments, each of which Settings can turn off: ahead of the date (the chosen notice, or the start of the window if earlier), on the date, and two days after the window has passed unrecorded; a later one replaces an earlier one, and all go once the occurrence is recorded. Plan, low-balance and stalled-backup alerts can each be turned off as well. An amount is fixed or approximate; an approximate one is estimated from the average of its last three occurrences (the template's own estimate until there are any), and that estimate is what forecasts and the confirmation prefill use. Recurring income still due in a month is the exception: it is expected at the amount its template states, not at that average. An occurrence is fulfilled by confirming its reminder, or by a movement recorded by hand: a new movement of the same type and account, in the template's category when it has one, near the pending date and at a close amount is offered, ticked, as that occurrence, and a reminder can link one already recorded. Either way the template moves on to its next date. An item's page can also link several past payments at once, whatever they came to, as long as they fit its rhythm (one per expected date when all are marked); the template moves on past the dates they cover. When a fixed template's occurrence comes in at a different amount, updating the template's amount is offered, never done silently. A template is paused (resumable) or ended; only one never paid can be deleted. A template's stored split is its allocation: every occurrence — its confirmation preview, the confirmed movement, and forecasts — splits its own amount by rescaling that allocation proportionally.

### Budgets

Budgets measure canonical actual expense. They inform spending and never block a valid movement.

Set a positive monthly limit directly or subtract a saving target from expected regular income. The suggestion uses stated recurring owner amounts. Changing income never changes an accepted limit automatically. A salary received late in December can guide January’s plan while remaining December income.

Trip and one-time switches apply before classification. Exclusions reduce realised saving. Linked monthly or shorter expenses count as commitments at actual net cost plus outstanding owner dues. An approved reimbursement reduces each planned cost by at most the owner’s share until the first active refund or 30 days after payment. The smaller of two positive recent refund totals can be offered. Later refunds amend the original month. A closed month shows actuals and the limits in force then.

Longer recurring expenses consume a planning allowance spread over their interval in months. Four weeks and up to 30 days count as commitments. Longer day and week intervals use the recurrence dates in the calendar year divided across twelve months. Residual cents go to the first months of each cycle, anchored in January of year zero. No money moves. Actual spending and saving reflect the full net bill. Yearly limits remain independent. A monthly category limit counts all included spending in the category and its children, recurring payments too, whole in the month they are paid; those still due are told apart and do not make it exceeded. A monthly parent and child limit cannot be added together.

The monthly limit less commitments and periodic allowances funds ordinary spending. Each Monday and on the first of the month, allocate the remaining opening amount in proportion to the days of that week within the month over all remaining days. Truncate toward zero, then subtract that week’s ordinary spending. Recalculate after edits and keep overspending visible: an allowance used up in advance reads as zero, and the spending over it in the debt colour. The Android budget page leads with the month as one bar: what each category took, what is still to pay and to spend, and what is saved, any of which tells itself when tapped. Under it, one at a time, are the categories against their limits, the weeks, and the payments still to come. Past weeks stand against the allowance each opened with, later ones with what they get if this week’s is used up; a closed month’s show only spending. Each week opens to its movements. What has no limit of its own goes together, against what the other limits leave of the month’s. Saving opens a page that draws it beside the five months before it.

Android alerts once per spending episode and at most once per local day, except that running out is announced once even after a pace warning, dismissed or not. Exhaustion is immediate. From day eight, a daily remainder below half the initial daily allowance needs two consecutive observed dates. A plan with no ordinary allowance shows a fit warning in the app only. Account risks are independent and alert once per shortfall, starting from the balance today’s recorded movements leave, with debits still pending considered before same-day credits and a default threshold of zero. Unrecorded future shared contributions remain outside the projection. Only trips retain percentage notifications.

### Savings goals

Goals reserve existing money; they never create ledger activity. A goal either follows a dedicated account value or uses dated manual allocations. Reservations do not change account balance, actual income/expense, debt, or net worth. Completing a goal that still reserves money offers to release it, dated that day, since the money has usually been spent on what it was saved for.

### Trips and tags

A movement may belong to one trip and one compatible tag. Categories and tags remain separate dimensions. Trip budgets use trip actual expense.

## Current boundaries

- No authentication or hosted account.
- Synchronization is between the owner's phone and computer over the local network, record by record; only a record changed on both is put to the owner.
- The Windows application is in regular use alongside the phone.
- No live bank connection.
- Investment valuations are not implemented yet; holdings, trades, units, live prices, dividends, tax lots, and multiple currencies are out of current scope.
- Future work belongs in [backlog.md](backlog.md) or `docs/future/`, not in current architecture rules.
