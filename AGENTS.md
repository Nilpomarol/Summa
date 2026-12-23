# AGENTS.md — Summa

Canonical operating guide for coding agents and the single source of truth for repository-level agent instructions.

## Project state

Summa is a private, local-first personal finance app for one person, euros only, with a Catalan UI. Android (Kotlin/Compose) is the working product and current implementation authority. The Windows app is React under `desktop/`, with its data and rules in Kotlin (`android/server` on `:core`); the Compose app it replaces, in `android/desktop`, is frozen as the reference until the new one has synced with the real phone. Read `docs/desktop.md` before any desktop work.

The Android database may contain real user data. Never clear, replace, or seed it unless the user explicitly approves an isolated test-data operation.

## Read only what the task needs

Start here, then open the smallest relevant source/doc set:

- `docs/product.md` — durable product behaviour and finance meaning.
- `docs/data-contract.md` — current schema and canonical finance rules.
- `docs/architecture.md` — current Android architecture.
- `docs/design.md` — durable Android design principles.
- `docs/desktop.md` — the desktop app: structure, rules, order of work and checklist.
- `docs/backlog.md` — active product/refactor work.

`docs/future/` contains non-binding planning notes. Do not use its ideas to justify current infrastructure unless implementation of that future work has actually started.

Do not treat retired plans, audits, completed implementation diaries, or speculative future designs as requirements.

## Non-negotiable invariants

1. Store money as integer euro cents; format euros only at the UI edge.
2. Balances, debts, account flow, actual income/expense, and trip totals come from canonical SQL; do not create competing finance truth in app code.
3. Movement `date` is local `YYYY-MM-DD`; `*_at` fields are UTC instants.
4. Normal finance deletion is recoverable soft deletion via `archived_at`.
5. Risky but valid actions warn and allow confirmation; structurally invalid records remain errors.
6. Keep the product single-owner, euro-only, and local-first. Shared accounts do not create app users/authentication.
7. User-facing copy is resource-backed Catalan; code, identifiers, comments, and technical docs are English.
8. Preserve schema constraints, including positive `amount_cents` and movement type/field integrity.
9. Never damage or silently replace real user data.

## Working style

- Prefer the smallest correct change that fits the current product. Do not build seams, abstractions, interfaces, flags, or infrastructure only for hypothetical future work.
- Ordinary localized work is done directly by the current coding session. Do not delegate by default.
- Keep flows easy to trace. Prefer concrete repositories/services and focused helpers over generic frameworks or pass-through layers.
- Reuse established UI components when they genuinely match; do not generalize one-off layouts prematurely. In `desktop/`, before adding anything to a page, always search `desktop/src/components` for a shared component that does it, then for a library, and only then write one.
- Fix logic at the deepest appropriate layer, but do not expand a local task into an architecture rewrite without a concrete benefit.
- Work in thin vertical slices and preserve unrelated/uncommitted user changes.
- Update durable docs only when durable behaviour changes. Do not record implementation history in permanent docs.
- Add focused tests proportional to risk. Run broader suites only when the changed surface warrants them.
- Do not commit, push, clear data, or create a branch unless asked.

## Shared-contract changes

A change is a shared-contract change only when it modifies schema, migrations, canonical finance SQL, or a finance rule intentionally shared across implementations.

For those changes:

- keep fresh schema + migration + canonical query behaviour consistent;
- update focused golden cases when the financial result changes;
- update the Kotlin bindings/tests in `:core`;
- update concise durable documentation.

Do not require desktop work for ordinary Android changes, beyond keeping `android/desktop` building.

## Optional specialists

There are only two specialist roles. They are optional.

- `reviewer` — read-only review of substantial/risky changes for correctness, regression risk, and unnecessary complexity.
- `schema-steward` — implementation specialist for genuine shared schema/migration/canonical-SQL changes.

Use neither for a routine localized task. Use `reviewer` when an independent pass materially reduces risk. Use `schema-steward` only when the data contract itself changes.

## Build and test

Android, from `android/`:

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :core:test :ui:desktopTest :app:testDebugUnitTest
```

Desktop app, from `desktop/`:

```powershell
npm test
npm run build
npm run dev
```

Its Kotlin service, from `android/` (`:server:run` opens an invented database; see `desktop/README.md`):

```powershell
.\gradlew.bat :server:test
.\gradlew.bat :server:run
```

Current Compose desktop app, from `android/`, when `:core` or `:ui` changes:

```powershell
.\gradlew.bat :desktop:test
```
