package com.gestorfinances.app.data.repository

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.gestorfinances.app.data.db.GestorDatabase
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Correctness of the core analysis queries over a fixed multi-month/multi-year dataset:
 * month and year bucketing, savings-rate basis points, and the two-leg netting of a transfer
 * in account-flow-over-time. Single-month daily aggregates and the additional widgets are covered by
 * the other analysis tests.
 */
class AnalysisQueriesRepositoryTest {
    @Test
    fun incomeVsExpenseBucketsByMonthWithSavingsRate() {
        freshStore().use { store ->
            seedTwoMonths(store)

            val byMonth = store.analysis.incomeVsExpense(
                fromDate = "2026-01-01",
                toDate = "2027-01-01",
                bucket = AnalysisBucket.MONTH,
            ).associateBy { it.bucket }

            assertEquals(listOf("2026-05", "2026-06"), byMonth.keys.toList())

            val may = byMonth.getValue("2026-05")
            assertEquals(100_000L, may.incomeCents)
            assertEquals(25_000L, may.expenseCents)
            assertEquals(75_000L, may.netCents)
            assertEquals(7_500L, may.savingsRateBasisPoints) // 75000 / 100000

            val june = byMonth.getValue("2026-06")
            assertEquals(200_000L, june.incomeCents)
            assertEquals(50_000L, june.expenseCents)
            assertEquals(150_000L, june.netCents)
            assertEquals(7_500L, june.savingsRateBasisPoints) // 150000 / 200000
        }
    }

    @Test
    fun netWorthAtAMonthEndIsTodaysLessTheFlowSince() {
        freshStore().use { store ->
            seedTwoMonths(store)

            val today = store.analysis.periodTotals(fromDate = "2026-01-01", toDate = "2027-01-01").netWorthCents
            assertEquals(today, store.analysis.netWorthAt("2026-06-30"))
            // June's income less its spending came after the end of May.
            assertEquals(today - 150_000L, store.analysis.netWorthAt("2026-05-31"))
            // One account: savings only holds June's transfer.
            assertEquals(0L, store.analysis.netWorthAt("2026-05-31", accountId = "savings"))
            assertEquals(10_000L, store.analysis.netWorthAt("2026-06-30", accountId = "savings"))
        }
    }

    @Test
    fun spendingSplitsIntoRecurringVariableAndOneOff() {
        freshStore().use { store ->
            seedTwoMonths(store)
            store.templates.create(
                TemplateDraft(
                    id = "rent", type = MovementType.EXPENSE, amountCents = 60_000, accountId = "checking",
                    destAccountId = null, categoryId = null, name = "Lloguer", payee = null, notes = null,
                    splitConfig = null, frequency = com.gestorfinances.app.domain.rules.RecurrenceFrequency.MONTHLY,
                    intervalCount = null, customUnit = null, dayOfMonth = 1, weekday = null, nextDueDate = "2026-07-01",
                    amountIsVariable = false, amountFlexCents = null, dateFlexDays = null, leadNotificationDays = null,
                ),
                createdAt = NOW,
            )
            store.movements.create(
                movementDraft("rent-jun", MovementType.EXPENSE, 60_000, "2026-06-01").copy(templateId = "rent"),
                createdAt = NOW,
            )
            store.movements.create(
                movementDraft("sofa", MovementType.EXPENSE, 90_000, "2026-06-05").copy(isOneTime = true),
                createdAt = NOW,
            )

            val june = store.analysis.spendingByKind(fromDate = "2026-06-01", toDate = "2026-07-01")

            assertEquals(60_000L, june.recurringCents)
            assertEquals(50_000L, june.variableCents) // the groceries
            assertEquals(90_000L, june.oneOffCents)
            assertEquals(
                store.analysis.periodTotals(fromDate = "2026-06-01", toDate = "2026-07-01").actualExpenseCents,
                june.totalCents,
            )
        }
    }

    @Test
    fun incomeVsExpenseBucketsByYear() {
        freshStore().use { store ->
            seedTwoMonths(store)

            val byYear = store.analysis.incomeVsExpense(
                fromDate = "2025-01-01",
                toDate = "2027-01-01",
                bucket = AnalysisBucket.YEAR,
            ).associateBy { it.bucket }

            assertEquals(listOf("2025", "2026"), byYear.keys.toList())
            assertEquals(50_000L, byYear.getValue("2025").incomeCents)
            assertEquals(300_000L, byYear.getValue("2026").incomeCents) // 100000 + 200000
            assertEquals(75_000L, byYear.getValue("2026").expenseCents) // 25000 + 50000
        }
    }

    @Test
    fun accountFlowOverTimeSplitsTransferLegsAndNetsTheBucket() {
        freshStore().use { store ->
            seedTwoMonths(store)

            val transferDay = store.analysis.accountFlowOverTime(
                fromDate = "2026-06-20",
                toDate = "2026-06-21",
                bucket = AnalysisBucket.DAY,
            )

            val byAccount = transferDay.associate { it.accountId to it.deltaCents }
            assertEquals(-10_000L, byAccount["checking"])
            assertEquals(10_000L, byAccount["savings"])
            // Both legs share the same bucket, which nets to zero.
            assertEquals(setOf(0L), transferDay.map { it.bucketDeltaCents }.toSet())
        }
    }

    @Test
    fun actualBreakdownGroupsTripRowsAsPresentationBlocksWhenEnabled() {
        freshStore().use { store ->
            seedTwoMonths(store)
            store.trips.create(tripDraft("mallorca"), createdAt = NOW)
            store.movements.create(
                movementDraft(
                    id = "trip-dinner",
                    type = MovementType.EXPENSE,
                    amountCents = 12_000,
                    date = "2026-06-22",
                    categoryId = "groceries",
                    tripId = "mallorca",
                ),
                createdAt = NOW,
            )

            val grouped = store.analysis.actualBreakdown(
                fromDate = "2026-06-01",
                toDate = "2026-07-01",
                groupTrips = true,
            )
            val groupedTrip = grouped.single { it.rowKind == AnalysisBreakdownKind.TRIP }
            assertEquals("mallorca", groupedTrip.tripId)
            assertEquals(12_000L, groupedTrip.expenseCents)
            assertEquals(50_000L, grouped.single { it.categoryId == "groceries" }.expenseCents)

            val ungrouped = store.analysis.actualBreakdown(
                fromDate = "2026-06-01",
                toDate = "2026-07-01",
                groupTrips = false,
            )
            assertEquals(emptyList<AnalysisCategoryTotal>(), ungrouped.filter { it.rowKind == AnalysisBreakdownKind.TRIP })
            assertEquals(62_000L, ungrouped.single { it.categoryId == "groceries" }.expenseCents)
        }
    }

    @Test
    fun filteringByAParentCategoryIncludesItsChildrenOnTheirOwnRows() {
        freshStore().use { store ->
            seedTwoMonths(store)
            store.categories.create(categoryDraft(id = "bakery").copy(parentId = "groceries"), createdAt = NOW)
            store.movements.create(
                movementDraft("bread", MovementType.EXPENSE, 300, "2026-06-16", categoryId = "bakery"),
                createdAt = NOW,
            )
            fun june(categoryId: String? = null, accountId: String? = null) = store.analysis
                .actualByCategory("2026-06-01", "2026-07-01", categoryId = categoryId, accountId = accountId)
                .associate { it.categoryId to it.expenseCents }

            assertEquals(mapOf("groceries" to 50_000L, "bakery" to 300L), june(categoryId = "groceries"))
            assertEquals(mapOf("bakery" to 300L), june(categoryId = "bakery"))
            assertEquals(emptyMap<String?, Long>(), june(accountId = "savings"))
        }
    }

    private fun seedTwoMonths(store: TestStore) {
        store.accounts.create(accountDraft(id = "checking"), createdAt = NOW)
        store.accounts.create(accountDraft(id = "savings", displayOrder = 1), createdAt = NOW)
        store.categories.create(
            categoryDraft(id = "salary", kind = CategoryKind.INCOME, nature = CategoryNature.FIXED),
            createdAt = NOW,
        )
        store.categories.create(categoryDraft(id = "groceries", displayOrder = 1), createdAt = NOW)

        store.movements.create(
            movementDraft("salary-2025", MovementType.INCOME, 50_000, "2025-11-10", categoryId = "salary"),
            createdAt = NOW,
        )
        store.movements.create(
            movementDraft("salary-may", MovementType.INCOME, 100_000, "2026-05-10", categoryId = "salary"),
            createdAt = NOW,
        )
        store.movements.create(
            movementDraft("groceries-may", MovementType.EXPENSE, 25_000, "2026-05-15", categoryId = "groceries"),
            createdAt = NOW,
        )
        store.movements.create(
            movementDraft("salary-jun", MovementType.INCOME, 200_000, "2026-06-10", categoryId = "salary"),
            createdAt = NOW,
        )
        store.movements.create(
            movementDraft("groceries-jun", MovementType.EXPENSE, 50_000, "2026-06-15", categoryId = "groceries"),
            createdAt = NOW,
        )
        store.movements.create(
            movementDraft(
                id = "to-savings",
                type = MovementType.TRANSFER,
                amountCents = 10_000,
                date = "2026-06-20",
                destinationAccountId = "savings",
            ),
            createdAt = NOW,
        )
    }

    private fun freshStore(): TestStore {
        val driver = RepositoryTestSupport.newDriver()
        val database = GestorDatabase(driver)
        return TestStore(
            driver = driver,
            accounts = AccountRepository(database.accountsQueries),
            categories = CategoryRepository(database.categoriesQueries),
            movements = MovementRepository(database.movementsQueries),
            analysis = AnalysisRepository(database.analysisQueries, database.analysisInsightsQueries),
            trips = TripRepository(database.tripsQueries),
            templates = TemplateRepository(database.templatesQueries),
        )
    }

    private class TestStore(
        private val driver: JdbcSqliteDriver,
        val accounts: AccountRepository,
        val categories: CategoryRepository,
        val movements: MovementRepository,
        val analysis: AnalysisRepository,
        val trips: TripRepository,
        val templates: TemplateRepository,
    ) : AutoCloseable {
        override fun close() {
            driver.close()
        }
    }

    private fun accountDraft(id: String, displayOrder: Long = 0): AccountDraft =
        AccountDraft(
            id = id,
            name = id,
            startingBalanceCents = 0,
            type = AccountType.BANK,
            icon = null,
            color = null,
            isDefault = false,
            displayOrder = displayOrder,
            lowBalanceThresholdCents = null,
        )

    private fun categoryDraft(
        id: String,
        kind: CategoryKind = CategoryKind.EXPENSE,
        nature: CategoryNature = CategoryNature.VARIABLE,
        displayOrder: Long = 0,
    ): CategoryDraft =
        CategoryDraft(
            id = id,
            name = id,
            kind = kind,
            nature = nature,
            parentId = null,
            icon = null,
            color = null,
            displayOrder = displayOrder,
        )

    private fun movementDraft(
        id: String,
        type: MovementType,
        amountCents: Long,
        date: String,
        destinationAccountId: String? = null,
        categoryId: String? = null,
        tripId: String? = null,
    ): MovementDraft =
        MovementDraft(
            id = id,
            type = type,
            amountCents = amountCents,
            date = date,
            accountId = "checking",
            destinationAccountId = destinationAccountId,
            categoryId = categoryId,
            tripId = tripId,
            name = id,
            payee = null,
            notes = null,
            isOneTime = false,
        )

    private fun tripDraft(id: String): TripDraft =
        TripDraft(
            id = id,
            name = id,
            type = TripType.TRIP,
            status = TripStatus.ACTIVE,
            startDate = "2026-06-01",
            endDate = "2026-06-30",
            icon = null,
            color = null,
            notes = null,
            defaultAccountId = null,
        )

    private companion object {
        const val NOW = "2026-05-01T00:00:00Z"
    }
}
