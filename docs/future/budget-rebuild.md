# Budget and alerts rebuild: proposal for review

Status: proposal, nothing implemented. Written against `adfee2f` on `desktop`, schema v23.

## What is asked of the reviewer

Review only: do not change code, and do not open the owner's database (`%APPDATA%\Summa`). Read `AGENTS.md` first, check the claims here against the code, then answer:

1. **Verdict**: go, go with changes, or rethink.
2. **Wrong claims** about the current code, with `file:line`.
3. **Flaws in the proposed rules**, each with a concrete example in numbers.
4. **Answers to the open questions** at the end.
5. **What you would cut**, and what is missing that would hurt in the first month of use.

Disagreement is more useful than polish. The simplest design that works for one person is preferred over a complete one.

## Goal

The budget should help the owner decide, not classify. Three questions, in this order:

1. Can I spend this? → one number: what is left for day-to-day spending this week.
2. Will I be short for a payment? → a warning before it happens.
3. What should I change? → a short review at month end.

## Context that shapes the design

- The owner's life changed recently (moved out), so older history describes other spending habits. Only the last few months are representative, with two whole ones so far.
- Household spending runs through a shared account split with another person. The budget counts the owner's share; the account's balance moves by the full amount. These are different questions and need different figures.
- A large recurring cost is partly reimbursed every month, recorded as a refund some days after it is paid.
- Salary arrives in the last days of the month and pays for the next one.
- Utility bills are recorded by hand, not as recurring items, and some are not monthly.
- No account has a low-balance threshold set.
- The "one-time" flag has not been used in recent months, though there were purchases that deserved it. Nothing may depend on the owner remembering it.

## What is wrong today

Current logic: `core/.../domain/rules/MonthPlan.kt`, `core/.../data/repository/BudgetRepository.kt`, `app/.../notifications/`.

The current alert rule was replayed day by day over the last three months of real data with today's plan (an approximation: it assumes today's recurring items, and entry on the movement's date). **Every month fired four plan alerts on day 1**, before there was anything to act on.

1. **The forecast ignores this month.** `planPart` computes actual + recurring still due + the previous three months' daily rate. The notification says "at the current pace", which is not what it measures.
2. **Day-1 alerts.** Any part planned below its recent average is `MAY_EXCEED` at once. Each alert fires once a month per part and status, so it is spent when it is least useful.
3. **Reimbursed costs raise false alarms.** `dueInMonth` expects the gross share, so a partida sized for the net cost is forecast over on day 1, and goes `OVER` when it is paid, until the refund is recorded.
4. **Annual payments break their month.** Nothing is set aside; a yearly recurring item lands whole in one month.
5. **Saving is a leftover**, not something the plan starts from.
6. **Commitments and choices are mixed** in each partida, so "left" and "per day" say little.
7. **Evaluation happens at the wrong time.** `refreshNotifications` runs on app start, boot, and the app's own writes; not daily, nor after a sync round brings in data.
8. **Low balance needs a threshold** and looks only at today's balance, though upcoming payments are known.
9. **Stale and overlapping notices.** Plan and balance notifications are not withdrawn once resolved, and one purchase can alert for the partida and for the total.
10. **The desktop app** shows budget warnings on its pages but has no notifications.

## Proposed model

### The month

```
month total        what the month may spend (the existing `overall_month` budget)
− commitments      monthly-or-shorter recurring payments, net of usual reimbursements
− reserve          one twelfth of yearly limits and of longer-than-monthly recurring payments
= day-to-day       the only part that is steered
```

- **Saving first, without new storage.** The edit sheet takes expected income and a saving target and stores their difference as the existing total. Expected income defaults to recurring income at its stated amount; irregular income is left out.
- **Commitments** come from recurring items only. Setup offers repeated household bills as recurring items (approximate amount, custom interval), which already exist. `RecurringPatternDetector` needs three occurrences, so new bills have to be offered by category, or added by hand.
- **Once paid, a commitment counts at its real net amount**, so a higher bill lowers day-to-day at once.
- **If commitments and reserve already exceed the total**, the page says the plan does not fit. It is a state shown in the app, not a notification.

### Usual reimbursements

If both of an item's last two recorded occurrences have active refunds, the smaller of the two refunds is expected on the next one. The occurrence counts net from the start, marked "reimbursement pending". If no refund is recorded within 30 days of the payment, it counts at full cost.

This is derived and needs no schema change. The alternative is an explicit nullable field on `templates`.

### Reserve

- Sources: active yearly category limits (which already exist, as `LimitRow`) and active recurring expenses with an interval longer than a month.
- Spending drawn from the reserve does not reduce day-to-day. The month is charged one twelfth instead.
- A recurring item whose category (or parent) has a yearly limit belongs to that limit and is not counted twice.
- Spending beyond a yearly limit comes out of day-to-day in the month it happens.
- It is bookkeeping, not money moved: the page must not suggest that the reserve has been saved in an account.

### The week

Weeks run Monday to Sunday, clipped to the month.

```
allowance = (day-to-day of the month − day-to-day spent before this week)
            × days of this week in the month
            ÷ days from the start of this week to month end
left this week = allowance − spent this week
```

An overspent week spreads itself over the remaining ones. The month's remainder is always shown beneath, because single purchases can equal a whole week: in the recent data a typical week is small and lumpy. When an expense is larger than the week's allowance, the save message offers to mark it one-time.

### One-time and trip spending

The total's existing inclusion switches stay. Whatever they exclude is never hidden: it is shown as coming out of the month's saving, as trips are today.

### Watched categories

Monthly category limits stay as optional caps inside day-to-day, and count only day-to-day spending. "Altres" stops being a part with a plan. Limits on categories made up of commitments become redundant: the page suggests removing them, and never does so by itself.

### Reconciliation

For any month, under the plan's inclusions:

```
canonical actual expense = commitments paid + day-to-day spent + spending drawn from the reserve
```

Every row of `planSpend` belongs to exactly one of the three. The page shows actual spending as such, and the reserve's twelfth separately, so the plan never competes with canonical totals. A test asserts this.

## Alerts

One evaluator in `:core` returns the list of current alerts. Home on both apps and Android notifications read the same list; which ones have already been notified stays local to the device.

| Alert | Rule | Where |
|---|---|---|
| Account will fall short | balance after known payments in the next 14 days, before the next known income, falls below the threshold (zero if unset) | notification + Home |
| Day-to-day is running out | from day 8, what is left per day is under half of what was planned per day | notification + Home |
| Day-to-day is spent | nothing left | notification + Home |
| Watched category over its cap | spent > cap | Home; notification only if nothing more serious fires that day |
| Plan does not fit | commitments + reserve ≥ total | in app only |
| Recurring reminders, trips, backups | unchanged | unchanged |

- At most one budget notification a day, the most serious. Each says why, and what is left.
- A notification is withdrawn when its condition clears.
- A daily `WorkManager` job (already a dependency, used for backups) evaluates alerts, as does a sync round that changed data.
- Saving an expense shows what is left this week, in the app, without a notification.
- The percentage thresholds of yearly limits are retired; a yearly limit matters when it spills into day-to-day.

### Known gap: shared accounts

The projection uses the account's full cash amounts, not the owner's share. Contributions to a shared account live in `account_contributions` and cannot be recurring, so:

- for the shared account, the alert means "contribute before this payment", which is useful as it is;
- for the personal account, the projection misses the contribution that will leave it, so it is optimistic.

Version one accepts this and lists the payments it counted. Recurring contributions would need a schema change.

## What is deliberately left out

- A month-end forecast. With two representative months it would be noise; the two rules above need no history. Reconsider with six months of data.
- A "my current life starts on" setting. Amount suggestions use the last three months, which by January cover only the new situation.
- Carry-over between months, envelopes, a weekly digest, unusual-spending detection, desktop tray notifications.

Expected result: **no schema change**.

## Order of work

1. **Rules**: replace `buildMonthPlan` with the new model, in `:core`, with unit tests.
2. **Pages**: Budgets and Home on both apps, the category page, and the edit sheet with income and saving. Months before the change show total against actual only.
3. **Alerts**: evaluator, daily job, refresh after sync, withdrawal, save message.
4. **Account projection** and its alert.
5. **Month-end review**: for the first week of a month, a card with last month's result and at most two suggested changes, applied only when accepted.

Slices 1 and 2 ship together, since the old pages read the old model. `product.md` is updated with them.

## Checks

- Replaying the last three months fires nothing on day 1, and nothing for the reimbursed cost.
- Commitments, day-to-day and reserve add up to canonical actual expense, with refunds, splits, trips and one-time spending present.
- A yearly payment does not change day-to-day beyond its twelfth, and a category with a yearly limit and a yearly recurring item is not counted twice.
- Weeks clipped by month start and end, an overspent week, a refund for an earlier week, and a movement entered late all behave.
- A reimbursement that arrives, arrives smaller, and never arrives.
- Existing plans survive untouched: same total, same limits, same versions.

## Open questions

1. Is the week the right headline when single purchases can exceed it, or should the month lead?
2. Should the expected reimbursement be derived, or an explicit field on the recurring item?
3. Is reusing yearly limits as the reserve sound, or does it overload them? In the first year, with no accumulated reserve, is one twelfth misleading?
4. Does charging the month a twelfth instead of the real payment break invariant 2 of `AGENTS.md` (no competing finance truth), or is the reconciliation enough?
5. Is it right that day-to-day shrinks at once when a commitment costs more than expected?
6. Is an optimistic projection for the personal account acceptable in version one, or do recurring contributions have to come first?
7. Are day 8 and "half the planned daily amount" reasonable triggers? Suggest better ones that need no history.
8. Is anything here replaceable by something the app already does?
