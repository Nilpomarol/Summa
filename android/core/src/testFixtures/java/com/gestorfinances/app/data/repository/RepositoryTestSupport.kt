package com.gestorfinances.app.data.repository

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.gestorfinances.app.data.db.sharedAccountIntegrityStatements
import com.gestorfinances.app.data.db.GestorDatabase

/**
 * Shared foundation for repository-level integration tests.
 *
 * Builds an in-memory SQLite database with the current schema (including the
 * `meta` seed that `001_initial.sql` writes) and foreign keys enabled, matching
 * the runtime configuration applied by
 * [com.gestorfinances.app.data.db.DatabaseDriverFactory]. Use this for any test
 * that needs to exercise repositories against the real schema and constraints.
 *
 * ## Multi-write atomicity pattern
 *
 * Operations such as recurring confirmation, quick-template creation, and
 * movement-plus-split editing combine logical writes that must share one transaction.
 * Their tests follow the same shape:
 *
 * 1. Build a database via [newDatabase] and set up the minimum fixture the
 *    combined operation needs (an account, a person, a template, …).
 * 2. Call the combined operation with inputs that make the **second** inner
 *    write throw — typically a foreign key that does not exist or a value that
 *    violates a CHECK constraint. App-layer `require` checks that fire before
 *    the transaction opens do **not** exercise atomicity; the failure must come
 *    from the database inside the transaction.
 * 3. Assert that the **first** write's effects were rolled back (the row is
 *    absent when read back).
 *
 * Atomicity holds iff no partial state persists. See
 * [MovementRepositoryAtomicityTest] for a worked example over the existing
 * movement-plus-split write.
 */
object RepositoryTestSupport {

    fun newDatabase(): GestorDatabase = GestorDatabase(newDriver())

    fun newDriver(): JdbcSqliteDriver {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        createFreshInstallSchema(driver)
        return driver
    }

    /**
     * Creates the schema the way a platform driver factory creates a fresh install: the SQLDelight
     * schema, then the shared-account integrity triggers.
     */
    fun createFreshInstallSchema(driver: SqlDriver) {
        GestorDatabase.Schema.create(driver)
        sharedAccountIntegrityStatements().forEach { driver.execute(null, it, 0) }
    }
}

/** An expense [payerPersonId] paid, the whole of which the owner owes them, as the movement form saves it. */
fun personPaidExpense(
    id: String,
    payerPersonId: String,
    amountCents: Long,
    date: String,
    name: String?,
    categoryId: String? = null,
    tripId: String? = null,
    tagId: String? = null,
): MovementDraft = MovementDraft(
    id = id,
    type = MovementType.EXPENSE,
    amountCents = amountCents,
    date = date,
    accountId = null,
    destinationAccountId = null,
    categoryId = categoryId,
    tripId = tripId,
    tagId = tagId,
    name = name,
    payee = null,
    notes = null,
    isOneTime = false,
    splitWrite = MovementSplitWrite.Replace(
        MovementSplitDraft(SplitEntryMethod.EXACT, listOf(SplitLineDraft(SplitParticipantKind.USER, null, amountCents))),
    ),
    payerPersonId = payerPersonId,
)

fun seedUserFrontedSplit(
    accounts: AccountRepository,
    people: PersonRepository,
    movements: MovementRepository,
    now: String,
) {
    accounts.create(
        AccountDraft(
            id = "checking",
            name = "Compte",
            startingBalanceCents = 0,
            type = AccountType.BANK,
            icon = null,
            color = null,
            isDefault = true,
            displayOrder = 0,
            lowBalanceThresholdCents = null,
        ),
        createdAt = now,
    )
    people.create(
        PersonDraft(
            id = "laura",
            name = "Laura",
            avatar = null,
            color = null,
            notes = null,
        ),
        createdAt = now,
    )
    movements.create(
        MovementDraft(
            id = "dinner",
            type = MovementType.EXPENSE,
            amountCents = 1_000,
            date = "2026-01-01",
            accountId = "checking",
            destinationAccountId = null,
            categoryId = null,
            name = "Sopar",
            payee = null,
            notes = null,
            isOneTime = false,
            splitWrite = MovementSplitWrite.Replace(
                MovementSplitDraft(
                    entryMethod = SplitEntryMethod.EXACT,
                    lines = listOf(
                        SplitLineDraft(
                            participantKind = SplitParticipantKind.USER,
                            personId = null,
                            owedAmountCents = 400,
                        ),
                        SplitLineDraft(
                            participantKind = SplitParticipantKind.PERSON,
                            personId = "laura",
                            owedAmountCents = 600,
                        ),
                    ),
                ),
            ),
        ),
        createdAt = now,
    )
}
