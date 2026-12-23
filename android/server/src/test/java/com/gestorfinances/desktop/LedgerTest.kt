package com.gestorfinances.desktop

import com.gestorfinances.app.data.repository.AccountDraft
import com.gestorfinances.app.data.repository.AccountMemberDraft
import com.gestorfinances.app.data.repository.AccountOwnershipKind
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AccountType
import com.gestorfinances.app.data.repository.ActualKind
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.BudgetDraft
import com.gestorfinances.app.data.repository.BudgetRepository
import com.gestorfinances.app.data.repository.CategoryDraft
import com.gestorfinances.app.data.repository.CategoryKind
import com.gestorfinances.app.data.repository.CategoryNature
import com.gestorfinances.app.data.repository.CategoryRepository
import com.gestorfinances.app.data.repository.ExpenseFunding
import com.gestorfinances.app.data.repository.GoalStatus
import com.gestorfinances.app.data.repository.MovementDraft
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.MovementSplitDraft
import com.gestorfinances.app.data.repository.MovementSplitWrite
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.PersonDraft
import com.gestorfinances.app.data.repository.PersonRepository
import com.gestorfinances.app.data.repository.SplitEntryMethod
import com.gestorfinances.app.data.repository.SplitLineDraft
import com.gestorfinances.app.data.repository.SplitParticipantKind
import com.gestorfinances.app.data.repository.TagDraft
import com.gestorfinances.app.data.repository.TagRepository
import com.gestorfinances.app.data.repository.TemplateDraft
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.TripDraft
import com.gestorfinances.app.data.repository.TripRepository
import com.gestorfinances.app.data.repository.TripStatus
import com.gestorfinances.app.data.repository.TripType
import com.gestorfinances.app.domain.rules.RecurrenceFrequency
import com.gestorfinances.app.domain.rules.GoalFundingMode
import com.gestorfinances.app.domain.rules.PaceObservation
import com.gestorfinances.app.ui.accounts.AccountFormState
import com.gestorfinances.app.ui.accounts.AccountMemberFormState
import com.gestorfinances.app.ui.accounts.ContributionFormState
import com.gestorfinances.app.ui.movements.ExpenseKind
import com.gestorfinances.app.ui.movements.MovementFormState
import com.gestorfinances.app.ui.movements.RecurrenceStopChoice
import com.gestorfinances.app.ui.movements.SaveDecisions
import com.gestorfinances.app.ui.recurring.TemplateFormState
import com.gestorfinances.app.ui.recurring.TemplateMonthPaymentState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.ConnectException
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Saving from the desktop, on a real database file, by the phone's rules. */
class LedgerTest {
    private val dir: File = Files.createTempDirectory("summa-ledger-test").toFile()
    private lateinit var db: DesktopDatabase
    private lateinit var ledger: Ledger

    @Before
    fun setUp() {
        db = DesktopDatabase(File(dir, "gestor-finances.db"))
        ledger = Ledger(db.database)
        val accounts = AccountRepository(db.database.accountsQueries, db.database.sharedAccountsQueries)
        listOf("main" to true, "savings" to false).forEachIndexed { index, (id, default) ->
            accounts.create(AccountDraft(id, id, 100_000, AccountType.BANK, null, null, default, index.toLong(), null), T0)
        }
        val categories = CategoryRepository(db.database.categoriesQueries)
        categories.create(CategoryDraft("food", "food", CategoryKind.EXPENSE, CategoryNature.VARIABLE, null, null, null, 0), T0)
        categories.create(CategoryDraft("pay", "pay", CategoryKind.INCOME, CategoryNature.VARIABLE, null, null, null, 1), T0)
        PersonRepository(db.database.peopleQueries).create(PersonDraft("anna", "Anna", null, null, null), T0)
    }

    @After
    fun tearDown() {
        db.close()
        dir.deleteRecursively()
    }

    /** A form as the interface sends it back once the person has filled it in. */
    private val lunch get() = ledger.open(OpenInput()).form.with { copy(amount = "12,50", date = "2026-10-01", name = "Dinar", categoryId = "food") }

    private fun MovementFormState.with(change: MovementFormState.() -> MovementFormState) = ledger.edit(EditInput(this, change())).form
    private fun opened(id: String) = ledger.open(OpenInput(id)).form

    private fun rows() = ledger.view().movements
    private fun row() = rows().single()

    private fun insert(id: String, cents: Long, split: MovementSplitDraft? = null, templateId: String? = null, date: String = "2026-10-01") =
        MovementRepository(db.database.movementsQueries, db.database.splitsQueries).create(
            MovementDraft(
                id = id, type = MovementType.EXPENSE, amountCents = cents, date = date, accountId = "main",
                destinationAccountId = null, categoryId = "food", name = id, payee = "Botiga", notes = null, isOneTime = true,
                splitWrite = split?.let { MovementSplitWrite.Replace(it) } ?: MovementSplitWrite.KeepExisting,
                templateId = templateId, expenseFunding = ExpenseFunding.OWNER,
            ),
            T0,
        )

    private fun split(method: SplitEntryMethod, mine: Long, hers: Long) = MovementSplitDraft(
        method,
        listOf(SplitLineDraft(SplitParticipantKind.USER, null, mine), SplitLineDraft(SplitParticipantKind.PERSON, "anna", hers)),
    )

    private fun recurring(id: String, cents: Long, frequency: RecurrenceFrequency = RecurrenceFrequency.MONTHLY, next: String = "2026-11-01") = TemplateRepository(db.database.templatesQueries).create(
        TemplateDraft(
            id = id, type = MovementType.EXPENSE, amountCents = cents, accountId = "main", destAccountId = null, categoryId = "food",
            name = id, payee = null, notes = null, splitConfig = null, frequency = frequency, intervalCount = null,
            customUnit = null, dayOfMonth = 1, weekday = null, nextDueDate = next, amountIsVariable = false, amountFlexCents = null,
            dateFlexDays = null, leadNotificationDays = null, status = TemplateStatus.ACTIVE, tripId = null,
        ),
        T0,
    )

    private fun template(id: String) = TemplateRepository(db.database.templatesQueries).getActive(id)!!

    private fun sharedAccount() = AccountRepository(db.database.accountsQueries, db.database.sharedAccountsQueries).create(
        AccountDraft(
            "home", "home", 0, AccountType.BANK, null, null, false, 2, null, AccountOwnershipKind.SHARED,
            listOf(
                AccountMemberDraft(SplitParticipantKind.USER, null, 5_000, 6_000),
                AccountMemberDraft(SplitParticipantKind.PERSON, "anna", 5_000, 4_000),
            ),
        ),
        T0,
    )

    @Test
    fun aNewMovementIsSavedAsTyped() {
        assertEquals(Outcome(), ledger.save(lunch))
        with(row()) {
            assertEquals(1_250L, amountCents)
            assertEquals(-1_250L, figureCents)
            assertEquals("food", categoryId)
            assertNull(notes)
        }
    }

    @Test
    fun aTransferDoesNotKeepTheTripItNoLongerShows() {
        TripRepository(db.database.tripsQueries).create(
            TripDraft("lisbon", "Lisbon", TripType.TRIP, TripStatus.entries.first(), null, null, null, null, null, null), T0,
        )
        val onTrip = lunch.with { copy(tripId = "lisbon") }
        ledger.save(onTrip.with { copy(type = MovementType.TRANSFER, destinationAccountId = "savings") })
        assertNull(row().tripId)
    }

    @Test
    fun whatIsWrongIsSaidAndNothingIsWritten() {
        assertEquals(Outcome("AMOUNT_REQUIRED", "AMOUNT"), ledger.save(lunch.with { copy(amount = "dotze") }))
        assertEquals(Outcome("AMOUNT_POSITIVE", "AMOUNT"), ledger.save(lunch.with { copy(amount = "0") }))
        assertEquals(Outcome("ACCOUNT_REQUIRED", "ACCOUNT"), ledger.save(lunch.with { copy(accountId = null) }))
        assertEquals(
            Outcome("TRANSFER_SAME_ACCOUNT", "DESTINATION_ACCOUNT"),
            ledger.save(lunch.with { copy(type = MovementType.TRANSFER, destinationAccountId = "main") }),
        )
        assertTrue(rows().isEmpty())
    }

    @Test
    fun aLikelyDuplicateIsAskedAboutBeforeItIsSaved() {
        ledger.save(lunch)
        assertEquals(Outcome(question = "DUPLICATE"), ledger.save(lunch))
        assertEquals(1, rows().size)
        assertEquals(Outcome(), ledger.save(lunch.copy(saveDecisions = SaveDecisions(duplicateAccepted = true))))
        assertEquals(2, rows().size)
    }

    @Test
    fun editingKeepsWhatTheFormDoesNotShowAndSharesTheNewAmount() {
        insert("sopar", 3_000, split(SplitEntryMethod.EQUAL, 1_500, 1_500))
        val edit = opened("sopar").with { copy(amount = "40", name = "Sopar") }

        assertEquals(Outcome(), ledger.save(edit))
        with(row()) {
            assertEquals(4_000L, totalCents)
            assertEquals(-2_000L, figureCents)
            assertEquals(listOf("anna"), peopleIds)
            assertEquals("Botiga", payee)
            assertTrue(oneTime && shared)
        }
    }

    @Test
    fun aSplitTheMovementCanNoLongerCarryIsAskedAbout() {
        insert("sopar", 3_000, split(SplitEntryMethod.EQUAL, 1_500, 1_500))
        val toTransfer = opened("sopar").with { copy(type = MovementType.TRANSFER, destinationAccountId = "savings") }

        assertEquals(Outcome(question = "SPLIT_REMOVED"), ledger.save(toTransfer))
        assertTrue(row().shared)
        assertEquals(Outcome(), ledger.save(toTransfer.copy(saveDecisions = SaveDecisions(splitRemovalAccepted = true))))
        assertEquals(listOf("transfer", false), row().let { listOf(it.type, it.shared) })
    }

    @Test
    fun anAmountSplitByHandDoesNotStretch() {
        insert("sopar", 3_000, split(SplitEntryMethod.EXACT, 1_000, 2_000))
        assertEquals(Outcome("SPLIT_RECONCILE", "SPLIT"), ledger.save(opened("sopar").with { copy(amount = "40") }))
        assertEquals(3_000L, row().amountCents)
    }

    @Test
    fun aRefundTakesItsPartOffTheExpense() {
        ledger.save(lunch)
        val refund = RefundInput(row().id, "2,50", accountId = "main", date = "2026-10-03")

        assertEquals(Outcome("ACCOUNT_REQUIRED", "ACCOUNT"), ledger.refund(refund.copy(accountId = null)))
        assertEquals(Outcome(), ledger.refund(refund))
        with(rows().single { it.type == "expense" }) {
            assertEquals(250L, refundedCents)
            assertEquals(-1_000L, figureCents)
        }
        assertEquals(
            Outcome("REFUNDED_EXPENSE_TYPE", "TYPE"),
            ledger.save(opened(refund.expenseId).with { copy(type = MovementType.INCOME, categoryId = "pay") }),
        )
    }

    @Test
    fun aRefundIsCorrectedWhereItIs() {
        insert("sopar", 3_000, split(SplitEntryMethod.EQUAL, 1_500, 1_500))
        ledger.refund(RefundInput("sopar", amount = "10", actualAmount = "4", accountId = "main", date = "2026-10-03", notes = "Plat fred"))
        ledger.refund(RefundInput("sopar", amount = "5", accountId = "main", date = "2026-10-04"))
        val first = rows().single { it.type == "refund" && it.amountCents == 1_000L }

        val view = ledger.openRefund(first.id)
        assertEquals(RefundView(RefundInput("sopar", "10,00", "4,00", "main", "2026-10-03", "Plat fred", first.id), shared = true, leftCents = 2_500L), view)
        assertEquals(Outcome("AMOUNT_REQUIRED", "AMOUNT"), ledger.refund(view.form.copy(amount = "")))
        assertEquals(Outcome(), ledger.refund(view.form.copy(amount = "12", accountId = "savings", date = "2026-10-05", notes = "")))
        with(rows().single { it.id == first.id }) { assertEquals(listOf(1_200L, "savings", "2026-10-05", null), listOf(amountCents, accountId, date, notes)) }
        assertEquals(2, rows().count { it.type == "refund" })
        assertEquals(1_700L, rows().single { it.id == "sopar" }.refundedCents)
    }

    @Test
    fun theTotalsOfSomeMovementsAreWhatTheirRowsSay() {
        ledger.save(lunch)
        ledger.refund(RefundInput(row().id, "2,50", accountId = "main", date = "2026-11-03"))
        insert("dinner", 3_000, split(SplitEntryMethod.EXACT, 1_200, 1_800))
        ledger.save(lunch.with { copy(type = MovementType.INCOME, amount = "900", name = "Pay", categoryId = "pay") })
        ledger.save(lunch.with { copy(type = MovementType.TRANSFER, name = "Savings", destinationAccountId = "savings") })

        ledger.save(lunch.with { copy(date = "2026-09-30", amount = "5", name = "Cafe") })

        // The refund comes off its expense, in the expense's month, whether or not it is in sight itself.
        val inSight = rows().filter { it.type != "refund" }
        val october = Totals(incomeCents = 90_000, expenseCents = 2_200, netCents = 87_800)
        with(ledger.totals(TotalsInput(inSight.map { it.id }))) {
            assertEquals(Totals(90_000, 2_700, 87_300), all)
            assertEquals(mapOf("2026-10" to october, "2026-09" to Totals(0, 500, -500)), months)
        }
        assertEquals(87_300L, inSight.filter { it.type != "transfer" }.sumOf { it.figureCents })
        assertEquals(Totals(0, 1_200, -1_200), ledger.totals(TotalsInput(listOf("dinner"))).all)
    }

    @Test
    fun anOwnShareThatCannotBeReadIsNotTakenAsTheWholeRefund() {
        insert("sopar", 3_000, split(SplitEntryMethod.EQUAL, 1_500, 1_500))
        val refund = RefundInput("sopar", "10", actualAmount = "5x", accountId = "main", date = "2026-10-03")

        assertEquals(Outcome("AMOUNT_REQUIRED", "ACTUAL_AMOUNT"), ledger.refund(refund))
        assertEquals(Outcome(), ledger.refund(refund.copy(actualAmount = "5")))
        assertEquals(-1_000L, rows().single { it.id == "sopar" }.figureCents)
    }

    @Test
    fun sharingFollowsWhatIsTypedAndWhoIsIn() {
        val shared = lunch.with { copy(expenseKind = ExpenseKind.SHARED) }
        assertEquals(Outcome("SPLIT_PARTICIPANT", "SPLIT"), ledger.save(shared))

        val between = shared.with { copy(splitEditor = splitEditor!!.copy(selectedPersonIds = listOf("anna"))) }
        assertEquals(mapOf("__user__" to 625L, "anna" to 625L), ledger.edit(EditInput(between, between)).shares!!.sharesCentsByParticipantId)

        val exact = between
            .with { copy(splitEditor = splitEditor!!.copy(method = SplitEntryMethod.EXACT)) }
            .with { copy(splitEditor = splitEditor!!.copy(exactAmounts = splitEditor!!.exactAmounts + ("anna" to "10"))) }
        assertEquals("2,50", exact.splitEditor!!.exactAmounts["__user__"])
        assertEquals(Outcome(), ledger.save(exact))
        assertEquals(-250L, row().figureCents)
    }

    @Test
    fun whatSomeoneElsePaidIsOwedWhollyOrInPart() {
        val paid = lunch.with { copy(expenseKind = ExpenseKind.DEBT, forOtherPersonId = "anna") }
        ledger.save(paid)
        with(row()) { assertEquals(listOf("anna", null, -1_250L), listOf(payerId, accountId, figureCents)) }

        ledger.save(opened(row().id).with { copy(payerSplit = true) })
        assertEquals(-625L, row().figureCents)
    }

    @Test
    fun aSharedAccountBringsItsSharesAndAsksWhoseItsIncomeIs() {
        sharedAccount()
        ledger.save(lunch.with { copy(accountId = "home") })
        assertEquals(-750L, row().figureCents)

        val income = lunch.with { copy(type = MovementType.INCOME, accountId = "home", name = "Regal") }
        assertEquals(Outcome("INCOME_OWNER", "INCOME_OWNER"), ledger.save(income))
        assertEquals(Outcome(), ledger.save(income.with { copy(expenseKind = ExpenseKind.SHARED) }))
        assertEquals(750L, rows().single { it.type == "income" }.figureCents)
        assertEquals(listOf("anna"), ledger.view().accounts.single { it.shared }.memberIds)
    }

    @Test
    fun aPaymentOfARecurringItemIsRecognisedUnlessToldOtherwise() {
        recurring("rent", 1_000)
        val payment = lunch.with { copy(amount = "11", date = "2026-11-02", name = "Lloguer") }
        assertEquals("rent", payment.recurringMatch!!.name)

        ledger.save(payment.with { copy(linkToRecurring = false) })
        assertEquals("2026-11-01", template("rent").nextDueDate)
        ledger.save(payment.with { copy(name = "Lloguer de novembre", updateRecurringAmount = true) })
        with(template("rent")) { assertEquals(listOf("2026-12-01", 1_100L), listOf(nextDueDate, amountCents)) }
        assertEquals(1, rows().count { it.recurring })
    }

    @Test
    fun aSeriesStartsFromTheFormAndEndsOnlyWhenSaidSo() {
        ledger.save(lunch.with { copy(isRecurring = true, recurringFrequency = RecurrenceFrequency.WEEKLY) })
        val series = opened(row().id)
        assertEquals("2026-10-08", template(series.templateId!!).nextDueDate)

        val stopped = series.with { copy(isRecurring = false) }
        assertEquals(Outcome(question = "RECURRING_STOP"), ledger.save(stopped))
        assertTrue(row().recurring)
        assertEquals(Outcome(), ledger.save(stopped.copy(saveDecisions = SaveDecisions(recurrenceStop = RecurrenceStopChoice.END_SERIES))))
        assertEquals(listOf(false, TemplateStatus.ENDED), listOf(row().recurring, template(series.templateId!!).status))
    }

    @Test
    fun aPersonAndACategoryAreMadeFromTheForm() {
        val person = ledger.createPerson(NewPersonInput(" Marta ")).id
        val category = ledger.createCategory(NewCategoryInput("Premis", MovementType.INCOME, "euro", "#2F6B4F")).id
        with(ledger.view()) {
            assertEquals("Marta", people.single { it.id == person }.name)
            assertEquals(listOf("income"), categories.single { it.id == category }.types)
        }
        assertThrows(IllegalArgumentException::class.java) { ledger.createPerson(NewPersonInput("  ")) }
    }

    @Test
    fun deletionsComeBackLastFirst() {
        insert("a", 100, split(SplitEntryMethod.EQUAL, 50, 50))
        insert("b", 200)
        insert("c", 300)
        ledger.delete(DeleteInput(listOf("a", "b")))
        ledger.delete(DeleteInput(listOf("c")))
        assertTrue(rows().isEmpty())

        ledger.undo()
        assertEquals(listOf("c"), rows().map { it.id })
        ledger.undo()
        ledger.undo()
        assertEquals(setOf("a", "b", "c"), rows().map { it.id }.toSet())
        assertTrue(rows().single { it.id == "a" }.shared)
    }

    @Test
    fun deletingTheLastPaymentOfASeriesAsksWhetherItIsDueAgain() {
        recurring("rent", 500)
        insert("paid", 500, templateId = "rent")
        fun due() = template("rent").nextDueDate

        assertEquals(Outcome(question = "DUE_AGAIN"), ledger.delete(DeleteInput(listOf("paid"))))
        assertEquals(1, rows().size)
        assertEquals(Outcome(), ledger.delete(DeleteInput(listOf("paid"), rewind = true)))
        assertEquals("2026-10-01", due())
        ledger.undo()
        assertEquals("2026-11-01", due())
    }

    @Test
    fun aCopyIsTodaysAndACategoryGoesOnlyWhereItBelongs() {
        insert("sopar", 3_000, split(SplitEntryMethod.EQUAL, 1_500, 1_500))
        assertEquals(Outcome(), ledger.duplicate("sopar"))
        val copy = rows().single { it.id != "sopar" }
        assertEquals(listOf(LocalDate.now().toString(), -1_500L), listOf(copy.date, copy.figureCents))

        assertThrows(IllegalArgumentException::class.java) { ledger.file(FileInput(listOf("sopar"), FiledBy.CATEGORY, "pay")) }
        ledger.file(FileInput(listOf("sopar", copy.id), FiledBy.CATEGORY))
        assertTrue(rows().all { it.categoryId == null })
    }

    @Test
    fun severalMovementsAreFiledAtOnceWhereTheyCanBeAndTakenBack() {
        sharedAccount()
        val trips = TripRepository(db.database.tripsQueries)
        listOf("rome", "oslo").forEach { trips.create(TripDraft(it, it, TripType.TRIP, TripStatus.entries.first(), null, null, null, null, null, null), T0) }
        val tags = TagRepository(db.database.tagsQueries)
        tags.create(TagDraft("any", "any", null, null, null), T0)
        tags.create(TagDraft("forum", "forum", null, null, "rome"), T0)
        insert("a", 100, split(SplitEntryMethod.EQUAL, 50, 50))
        insert("b", 200)
        fun file(by: FiledBy, to: String?, vararg ids: String = arrayOf("a", "b")) = ledger.file(FileInput(ids.toList(), by, to))
        fun refused(by: FiledBy, to: String?, vararg ids: String = arrayOf("a", "b")) =
            assertThrows(IllegalArgumentException::class.java) { file(by, to, *ids) }
        fun kept(of: (MovementRow) -> String?) = rows().associate { it.id to of(it) }

        refused(FiledBy.TAG, "any")
        file(FiledBy.TRIP, "rome")
        file(FiledBy.TAG, "forum", "a")
        file(FiledBy.TAG, "any", "b")
        // Another trip keeps the tag that also suits it.
        file(FiledBy.TRIP, "oslo")
        assertEquals(mapOf("a" to null, "b" to "any"), kept { it.tagId })
        refused(FiledBy.TAG, "forum")
        ledger.undo()
        assertEquals(mapOf("a" to "rome", "b" to "rome"), kept { it.tripId })
        assertEquals(mapOf("a" to "forum", "b" to "any"), kept { it.tagId })

        file(FiledBy.ACCOUNT, "savings")
        assertEquals(mapOf("a" to "savings", "b" to "savings"), kept { it.accountId })
        assertEquals(-50L, rows().single { it.id == "a" }.figureCents)
        refused(FiledBy.ACCOUNT, "home")
        refused(FiledBy.ACCOUNT, null)
        // One changed again since is not taken back.
        file(FiledBy.TRIP, null, "b")
        ledger.save(opened("a").with { copy(accountId = "main") })
        ledger.undo()
        ledger.undo()
        assertEquals(mapOf("a" to "main", "b" to "main"), kept { it.accountId })
        assertEquals(mapOf("a" to "rome", "b" to "rome"), kept { it.tripId })
    }

    @Test
    fun aTagSaysWhatWasSpentWithItWhereItCanBeUsed() {
        val trips = TripRepository(db.database.tripsQueries)
        val today = LocalDate.now()
        fun trip(id: String, type: TripType, date: LocalDate?) =
            trips.create(TripDraft(id, id, type, if (date == null) TripStatus.PLANNED else TripStatus.ACTIVE, date?.toString(), date?.toString(), null, null, null, null), T0)
        trip("rome", TripType.TRIP, null)
        trip("feast", TripType.CELEBRATION, today)
        val tags = ledger.tagBook
        fun tag(id: String) = tags.view().tags.single { it.id == id }

        val fresh = tags.open(null)
        assertEquals(Outcome("TAG_NAME_REQUIRED", "NAME"), tags.save(fresh))
        assertEquals(Outcome("TAG_TRIP_REQUIRED", "TRIP"), tags.save(fresh.copy(name = "forum", tripId = "gone")))
        assertEquals(Outcome("TAG_SCOPE_EXCLUSIVE", "TRIP"), tags.save(fresh.copy(name = "forum", tripId = "rome", tripType = TripType.TRIP)))
        tags.save(fresh.copy(name = " forum ", tripId = "rome"))
        tags.save(fresh.copy(name = "stay", categoryId = "food"))
        tags.save(fresh.copy(name = "bus"))
        tags.save(fresh.copy(name = "gifts", tripType = TripType.CELEBRATION))
        val (forum, stay, gifts) = listOf("forum", "stay", "gifts").map { name -> tags.view().tags.single { it.name == name }.id }

        // In Rome for a tag of Rome's alone; on the trip of today for one that suits it.
        assertEquals("rome" to forum, ledger.open(OpenInput(tagId = forum)).form.run { tripId to tagId })
        assertEquals("feast" to gifts, ledger.open(OpenInput(tagId = gifts)).form.run { tripId to tagId })
        assertEquals("food", ledger.open(OpenInput(tagId = stay)).form.categoryId)
        assertTrue(tag(stay).takesMovements)

        insert("a", 400)
        insert("b", 100, split(SplitEntryMethod.EQUAL, 50, 50))
        insert("c", 500)
        ledger.file(FileInput(listOf("a", "b", "c"), FiledBy.TRIP, "rome"))
        ledger.file(FileInput(listOf("a", "b"), FiledBy.TAG, forum))
        // Without dates, Rome lasted the one day there is something of.
        with(tag(forum)) {
            assertEquals(listOf(450L, 2, "2026-10-01", 450L, 450L, 4_736L), listOf(totalCents, movements, lastDate, perTripCents, perDayCents, shareBasisPoints))
            assertEquals(listOf("rome", 450L, 450L, 4_736L), this.trips.single().run { listOf(trip?.id, cents, perDayCents, shareBasisPoints) })
        }
        assertEquals(listOf(0L, 0L, 0L), tag(stay).run { listOf(totalCents, perTripCents, shareBasisPoints) })
        // Rome's own and the ones for everywhere on the sheet of its type; the celebrations' on theirs.
        val (sheet, feasts) = tags.view().sheets
        assertEquals(listOf(TripType.TRIP, TripType.CELEBRATION), listOf(sheet.type, feasts.type))
        assertEquals(setOf("forum", "stay", "bus"), sheet.rows.map { row -> tags.view().tags.single { it.id == row.id }.name }.toSet())
        assertEquals(SheetRow(forum, listOf(SheetCell(450, 450)), 450, 450, 450), sheet.rows.first())
        assertEquals(listOf(500L, 950L), listOf(sheet.untagged.totalCents, sheet.categories.sumOf { it.totalCents }))
        assertTrue(gifts in feasts.rows.map { it.id })

        // A trip of two days, and one that is gone: it leaves the sheet, and what was spent stays with its tag.
        trips.create(TripDraft("oslo", "oslo", TripType.TRIP, TripStatus.FINISHED, "2026-09-30", "2026-10-01", null, null, null, null), T0)
        ledger.file(FileInput(listOf("c"), FiledBy.TRIP, "oslo"))
        ledger.file(FileInput(listOf("c"), FiledBy.TAG, stay))
        with(tags.view().sheets.first()) {
            val at = this.trips.indexOfFirst { it.id == "oslo" }
            assertEquals(SheetCell(500, 250), rows.single { it.id == stay }.cells[at])
            assertEquals(null, rows.single { it.id == forum }.cells[at])
            assertEquals(SheetCell(500, 250), categories.first().cells[at])
        }
        trips.archive("oslo", T0)
        assertEquals(listOf(500L to null), tag(stay).trips.map { it.cents to it.trip })
        assertEquals(0L, tags.view().sheets.first().rows.single { it.id == stay }.totalCents)

        tags.save(tags.open(forum).copy(name = "Forum"))
        tags.archive(forum)
        assertTrue(tags.view().tags.none { it.id == forum })
        ledger.undo()
        assertEquals("Forum", tag(forum).name)
    }

    @Test
    fun aTripSaysWhatItCostDayByDayAndWhen() {
        val trips = ledger.tripBook
        val fresh = trips.open(null).form
        assertEquals(Outcome("TRIP_NAME_REQUIRED", "NAME"), trips.save(TripFormView(fresh, "")))
        assertEquals(Outcome("DATE_ORDER", "END_DATE"), trips.save(TripFormView(fresh.copy(name = "Rome", startDate = "2026-10-01", endDate = "2026-09-30"), "")))
        trips.save(TripFormView(fresh.copy(name = " Rome ", startDate = "2026-09-30", endDate = "2026-10-02", status = TripStatus.FINISHED, defaultAccountId = "savings"), ""))
        val soon = LocalDate.now().plusDays(3)
        trips.save(TripFormView(fresh.copy(name = "Oslo", startDate = soon.toString(), endDate = soon.plusDays(1).toString(), status = TripStatus.PLANNED), ""))
        val rome = trips.view().trips.single { it.name == "Rome" }
        assertEquals(listOf("Oslo", "Rome"), trips.view().trips.map { it.name })
        assertEquals(3L to null, trips.view().trips.first().run { startsIn to day })
        assertEquals("savings" to rome.id, ledger.open(OpenInput(tripId = rome.id)).form.run { accountId to tripId })

        insert("a", 400)
        insert("b", 100, split(SplitEntryMethod.EQUAL, 50, 50))
        insert("c", 500)
        ledger.save(opened("c").with { copy(date = "2026-09-01", isOneTime = true) })
        ledger.save(opened("a").with { copy(isOneTime = false) })
        ledger.file(FileInput(listOf("a", "b", "c"), FiledBy.TRIP, rome.id))
        assertEquals(listOf(950L, 3L, 316L), trips.view().trips.last().run { listOf(totalCents, days, perDayCents) })
        with(trips.detail(TripInput(rome.id))) {
            assertEquals(listOf(950L, 500L, 0L), listOf(totalCents, beforeCents, afterCents))
            assertEquals(listOf(null, 1L, 2L, 3L), slots.map { it.ordinal })
            assertEquals(listOf(500L, 0L, 450L, 0L), categories.single().slotCents)
            assertEquals(slots.map { it.cents }, tags.single().slotCents)
            assertEquals(null, tags.single().id)
            assertEquals(perDayCents, tags.single().perDayCents)
            assertTrue(hasOneTime)
        }
        // While it is under way, only what its days so far have cost: b was paid yesterday, and the rest before.
        val today = LocalDate.now()
        ledger.save(opened("b").with { copy(date = today.minusDays(1).toString()) })
        val dates = trips.open(rome.id).form
        trips.save(TripFormView(dates.copy(startDate = today.minusDays(1).toString(), endDate = today.plusDays(3).toString(), status = TripStatus.ACTIVE), ""))
        with(trips.detail(TripInput(rome.id))) { assertEquals(listOf<Long?>(25L, 25L), listOf(soFarPerDayCents, categories.single().perDayCents)) }
        ledger.save(opened("b").with { copy(date = "2026-10-01") })
        trips.save(TripFormView(dates, ""))
        assertEquals(400L, trips.detail(TripInput(rome.id, withoutOneTime = true)).totalCents)
        assertEquals(450L, ledger.totals(TotalsInput(listOf("a", "b"))).days.getValue("2026-10-01").expenseCents)

        trips.archive(rome.id)
        assertEquals(1, trips.view().trips.size)
        ledger.undo()
        assertEquals(950L, trips.view().trips.last().totalCents)
    }

    @Test
    fun aTripsBudgetIsSetWithItOrOnItsOwn() {
        val trips = ledger.tripBook
        val soon = LocalDate.now().plusDays(3)
        val form = trips.open(null).form.copy(name = "Oslo", startDate = soon.toString(), endDate = soon.plusDays(1).toString(), status = TripStatus.PLANNED)
        assertEquals(Outcome("LIMIT_POSITIVE", "BUDGET"), trips.save(TripFormView(form, "0")))
        assertTrue(trips.view().trips.isEmpty())
        assertEquals(Outcome(), trips.save(TripFormView(form, "200")))
        fun budget() = trips.view().trips.single().budget
        assertEquals(TripBudget(0, 20_000, daysLeft = 2, leftPerDayCents = 10_000), budget())

        val id = trips.view().trips.single().id
        assertEquals("200", trips.open(id).budget.substringBefore(","))
        assertEquals("AMOUNT", trips.setBudget(TripBudgetInput(id, "x")).field)
        assertEquals(Outcome(), trips.setBudget(TripBudgetInput(id, "300,50")))
        assertEquals(30_050L, budget()?.limitCents)
        assertEquals(Outcome(), trips.setBudget(TripBudgetInput(id, "")))
        assertEquals(null, budget())
        ledger.undo()
        assertEquals(30_050L, budget()?.limitCents)
        // It goes and comes back with its trip.
        trips.archive(id)
        ledger.undo()
        assertEquals(30_050L, budget()?.limitCents)
    }

    @Test
    fun aPersonSaysWhatIsPendingAndSettlingItClearsIt() {
        val people = ledger.personBook
        insert("dinner", 3_000, split(SplitEntryMethod.EQUAL, 1_500, 1_500))
        insert("taxi", 1_000, split(SplitEntryMethod.EQUAL, 500, 500))
        with(people.view()) {
            assertEquals(listOf(2_000L, 0L), listOf(owedCents, owesCents))
            assertEquals(2_000L, this.people.single { it.id == "anna" }.balanceCents)
        }
        val settling = people.openSettlement("anna").form
        fun covering(amount: String, date: String = settling.date) = people.cover(settling.copy(amount = amount, date = date)).run { covered.associate { it.id to it.cents } to leftCents }
        assertEquals(mapOf("dinner" to 1_500L, "taxi" to 100L) to 400L, covering("16,00"))
        assertEquals(mapOf("dinner" to 1_500L, "taxi" to 500L) to 0L, covering("20,00"))
        assertEquals(-500L, covering("25,00").second)
        // Paid ahead, it waits for what comes later; with no amount or date, it settles nothing.
        assertEquals(mapOf("dinner" to 1_500L, "taxi" to 100L), covering("16,00", "2026-01-01").first)
        assertEquals(mapOf("dinner" to 0L, "taxi" to 0L), covering("16,00", "").first)
        assertEquals(mapOf("dinner" to 0L, "taxi" to 0L) to 2_000L, covering(""))
        assertEquals(listOf("20,00", "main"), listOf(settling.amount, settling.accountId))
        assertEquals(Outcome("AMOUNT_REQUIRED", "AMOUNT"), people.save(settling.copy(amount = "")))
        assertEquals(Outcome("ACCOUNT_REQUIRED", "ACCOUNT"), people.save(settling.copy(accountId = null)))
        assertEquals(Outcome(), people.save(settling.copy(amount = "16,00")))
        with(people.detail("anna")) {
            assertEquals(listOf(400L), people.view().people.single { it.id == "anna" }.pending.map { it.remainingCents })
            assertEquals(400L, entries.first().balanceCents)
            assertEquals(listOf(-1_600L, 500L, 1_500L), entries.map { it.deltaCents }.sorted())
        }
        assertEquals("anna", ledger.open(OpenInput(personId = "anna")).form.forOtherPersonId)

        assertEquals(Outcome("PERSON_NAME_REQUIRED", "NAME"), people.save(people.open(null)))
        people.save(people.open("anna").copy(name = "Anna B", color = "#2F6B4F"))
        assertEquals("Anna B" to "#2F6B4F", people.view().people.single { it.id == "anna" }.run { name to color })
        people.archive("anna")
        assertTrue(people.view().people.none { it.id == "anna" })
        ledger.undo()
        assertEquals(400L, people.view().owedCents)
    }

    @Test
    fun aSettlementIsCorrectedAsIfItWereNotThere() {
        val people = ledger.personBook
        insert("dinner", 3_000, split(SplitEntryMethod.EQUAL, 1_500, 1_500))
        insert("taxi", 1_000, split(SplitEntryMethod.EQUAL, 500, 500))
        people.save(people.openSettlement("anna").form.copy(notes = "Bizum"))
        fun balance() = people.view().people.single { it.id == "anna" }.balanceCents
        assertEquals(0L, balance())
        val paid = rows().single { it.type == "settlement" }

        // All it settled is pending again while it is corrected.
        val (form, _, pending) = people.correctSettlement(paid.id)
        assertEquals(listOf(paid.id, "20,00", "main", "Bizum", 2_000L), listOf(form.id, form.amount, form.accountId, form.notes, form.outstandingCents))
        assertEquals(mapOf("dinner" to 1_500L, "taxi" to 500L), pending.associate { it.id to it.remainingCents })
        with(people.cover(form.copy(amount = "16"))) { assertEquals(mapOf("dinner" to 1_500L, "taxi" to 100L) to 400L, covered.associate { it.id to it.cents } to leftCents) }
        assertEquals(-500L, people.cover(form.copy(amount = "25")).leftCents)

        assertEquals(Outcome("AMOUNT_POSITIVE", "AMOUNT"), people.save(form.copy(amount = "0")))
        assertEquals(Outcome(), people.save(form.copy(amount = "25", accountId = "savings", notes = "")))
        with(rows().single { it.type == "settlement" }) { assertEquals(listOf(paid.id, 2_500L, "savings", null, listOf("anna")), listOf(id, amountCents, accountId, notes, peopleIds)) }
        // Paid over, it still opens the way it went.
        assertEquals(-500L, balance())
        assertEquals(form.copy(amount = "25,00", accountId = "savings", notes = ""), people.correctSettlement(paid.id).form)
    }

    @Test
    fun aGoalHoldsWhatIsPutAsideForItUntilItIsGivenBack() {
        val goals = ledger.goalBook
        assertEquals(Outcome("GOAL_TARGET_POSITIVE", "TARGET"), goals.save(goals.open(null).form.copy(name = "Bici")))
        goals.save(goals.open(null).form.copy(name = "Bici", target = "500", targetDate = LocalDate.now().plusMonths(3).toString(), accountId = "savings"))
        val bike = goals.view().goals.single()
        assertEquals(50_000L to 12_500L, bike.remainingCents to bike.monthlyCents)

        val opened = goals.openAllocation(AllocationInput(goalId = bike.id))
        assertEquals("savings" to 100_000L, opened.form.accountId to opened.accounts.single { it.id == "savings" }.freeCents)
        assertEquals(Outcome("ALLOCATION_AMOUNT", "AMOUNT"), goals.save(opened.form))
        goals.save(opened.form.copy(amount = "200", date = "2026-10-01"))
        with(goals.view()) {
            assertEquals(listOf(20_000L, 50_000L, 7_500L), listOf(savedCents, targetCents, monthlyCents))
            assertEquals(ReservingAccount("savings", 80_000L, listOf(HeldFor(bike.id, 20_000L))), accounts.single())
            assertEquals(listOf(0L, 20_000L), goals.detail(bike.id).history!!.filter { it.month in setOf("2026-09", "2026-10") }.map { it.cents })
            assertEquals(4_000L, this.goals.single().progressBasisPoints)
        }
        val giving = goals.openAllocation(AllocationInput(goalId = bike.id, release = true))
        assertEquals(20_000L, giving.accounts.single { it.id == "savings" }.heldCents)
        assertEquals(Outcome("RELEASE_TOO_LARGE", "AMOUNT"), goals.save(giving.form.copy(amount = "200,01")))
        goals.save(giving.form.copy(amount = "50"))
        assertEquals(listOf(15_000L, 20_000L), goals.detail(bike.id).allocations.map { it.heldCents })
        // What was given back needs what was put aside.
        assertEquals(Outcome("ALLOCATION_NEEDED"), goals.archiveAllocation(goals.detail(bike.id).allocations.last().id))
        goals.archiveAllocation(goals.detail(bike.id).allocations.first().id)
        ledger.undo()
        assertEquals(15_000L, goals.view().savedCents)

        // An account with money put aside cannot be all for another goal.
        assertEquals(Outcome("GOAL_FUNDING_CONFLICT", "ACCOUNT"), goals.save(goals.open(null).form.copy(name = "Casa", target = "9", accountId = "savings", fundingMode = GoalFundingMode.DEDICATED_ACCOUNT)))
        goals.save(goals.open(null).form.copy(name = "Casa", target = "2000", accountId = "main", fundingMode = GoalFundingMode.DEDICATED_ACCOUNT))
        assertEquals(100_000L, goals.view().goals.single { it.name == "Casa" }.savedCents)
        assertEquals(listOf("main"), goals.open(bike.id).takenAccountIds)

        assertEquals("STILL_HOLDS", goals.complete(CompleteInput(bike.id)).question)
        goals.complete(CompleteInput(bike.id, release = true))
        assertEquals(GoalStatus.COMPLETED to 0L, goals.view().goals.single { it.id == bike.id }.run { status to savedCents })
        goals.archive(bike.id)
        ledger.undo()
        assertEquals(2, goals.view().goals.size)
    }

    @Test
    fun aRecurringItemIsRecordedPassedOverAndLinked() {
        val recurring = ledger.recurringBook
        val today = LocalDate.now()
        fun TemplateFormState.with(change: TemplateFormState.() -> TemplateFormState) = recurring.edit(TemplateEditInput(this, change())).form
        val blank = recurring.open(null).form
        assertEquals(Outcome("AMOUNT_OR_VARIABLE", "AMOUNT"), recurring.save(blank))
        recurring.save(blank.with { copy(name = "Internet", amount = "40", categoryId = "food", nextDueDate = today.toString()) }.with { copy(sharing = ExpenseKind.SHARED) }
            .with { copy(splitEditor = splitEditor!!.copy(selectedPersonIds = listOf("anna"))) })
        fun item() = recurring.view().items.single()
        val id = item().id
        assertEquals(listOf(RecurringGroup("expense", "food", 2_000L)), recurring.view().groups)
        // Half of it is Anna's.
        assertEquals(listOf(1L, 2_000L, 4_000L, 24_000L), listOf(item().due.toLong(), item().amountCents, item().totalCents, item().yearlyCents))
        assertEquals(listOf(0L, 2_000L), recurring.month(MonthInput(YearMonth.now().toString())).run { listOf(paidCents, dueCents) })

        val due = recurring.openOccurrence(id)
        val dearer = recurring.viewOf(due.form.copy(amount = "50"))
        assertEquals(listOf(Share(null, 2_500L), Share("anna", 2_500L)), dearer.shares.sortedBy { it.personId != null })
        assertEquals(Outcome("AMOUNT_REQUIRED", "AMOUNT"), recurring.save(due.form.copy(amount = "")))
        recurring.save(dearer.form.copy(updateAmount = true))
        // Taken back, it is due again, at the amount it had, and nothing was paid.
        ledger.undo()
        assertEquals(listOf(1L, 4_000L, 0L), listOf(item().due.toLong(), item().totalCents, item().payments))
        assertTrue(ledger.view().movements.none { it.templateId == id })
        assertEquals(listOf(4_000L, null, 1_000L), listOf(dearer.expectedCents, dearer.lastCents, dearer.differenceCents))
        recurring.save(dearer.form.copy(updateAmount = true))
        assertEquals(id to 5_000L, row().templateId to row().amountCents)
        assertEquals(listOf(0L, 5_000L, 1L), listOf(item().due.toLong(), item().totalCents, item().payments))
        assertEquals(today.plusMonths(1).toString(), item().nextDate)

        recurring.skip(SkipInput(id))
        assertEquals(today.plusMonths(2).toString(), item().nextDate)
        ledger.undo()
        assertEquals(today.plusMonths(1).toString(), item().nextDate)
        assertThrows(IllegalArgumentException::class.java) { recurring.archive(id) }

        recurring.setStatus(TemplateStatusInput(id, TemplateStatus.PAUSED))
        assertEquals(null to 0L, item().yearlyCents to recurring.view().yearlyCents)
        assertTrue(recurring.view().groups.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { recurring.openOccurrence(id) }

        // Months behind, it still comes twelve times a year.
        recurring.setStatus(TemplateStatusInput(id, TemplateStatus.ACTIVE))
        recurring.save(recurring.open(id).form.with { copy(nextDueDate = today.minusMonths(3).toString()) })
        assertEquals(30_000L, item().yearlyCents)

        // One recorded by hand stands for the one it waits for.
        recurring.save(blank.with { copy(name = "Gimnàs", amount = "30", categoryId = "food", nextDueDate = today.toString()) })
        ledger.save(ledger.open(OpenInput()).form.with { copy(amount = "30", date = today.toString(), name = "Gimnàs", categoryId = "food") }.with { copy(linkToRecurring = false) })
        val gym = recurring.view().items.single { it.name == "Gimnàs" }
        val byHand = recurring.recorded(gym.id).ids.single()
        recurring.link(LinkInput(gym.id, listOf(byHand), asNext = true))
        assertEquals(0 to 1L, recurring.view().items.single { it.id == gym.id }.run { this.due to payments })

        recurring.save(blank.with { copy(name = "Prova", amount = "1") })
        val never = recurring.view().items.single { it.name == "Prova" }.id
        recurring.archive(never)
        ledger.undo()
        assertEquals(3, recurring.view().items.size)
    }

    @Test
    fun aRecurringItemIsToldMonthByMonthAndPriceByPrice() {
        val recurring = ledger.recurringBook
        val today = LocalDate.now()
        val start = YearMonth.now().minusMonths(4).atDay(1)
        val blank = recurring.open(null).form
        val form = recurring.edit(TemplateEditInput(blank, blank.copy(name = "Internet", amount = "40", categoryId = "food", dayOfMonth = "1", nextDueDate = start.toString())))
        assertEquals(listOf(start, start.plusMonths(1), start.plusMonths(2)).map { it.toString() } to 48_000L, form.dates to form.yearlyCents)
        recurring.save(form.form)
        val id = recurring.view().items.single().id
        fun pay(amount: String) = recurring.openOccurrence(id).let { recurring.save(it.form.copy(amount = amount, updateAmount = true)) }
        // The first one due is told by the item itself, and the rest by their months.
        assertEquals(emptyList<MonthEntry>(), recurring.month(MonthInput(start.toString().take(7))).entries)
        assertEquals(listOf(true), recurring.month(MonthInput(start.plusMonths(1).toString().take(7))).entries.map { it.due })
        pay("40"); pay("40"); pay("45")
        val paid = recurring.month(MonthInput(start.toString().take(7)))
        assertEquals(4_000L to 0L, paid.paidCents to paid.dueCents)
        assertEquals(listOf(CategoryMonth("food", 4_000L, 0L)), paid.categories)
        assertEquals(TemplateMonthPaymentState.PENDING, recurring.view().items.single().thisMonth)
        assertEquals(listOf(4_000L), paid.entries.filter { it.movementId != null }.map { it.cents })
        assertEquals(false, recurring.month(MonthInput(today.plusMonths(1).toString().take(7))).entries.single().due)
        val stages = recurring.payments(id).stages
        assertEquals(listOf(4_000L to null, 4_500L to 500L), stages.map { it.priceCents to it.changeCents })
        assertEquals(12_500L, recurring.payments(id).totalCents)
        // Taken back one after the other, each comes due again.
        val due = recurring.view().items.single().due
        recurring.skip(SkipInput(id))
        repeat(3) { ledger.undo() }
        assertEquals(Triple(start.plusMonths(1).toString(), due + 2, 1L), recurring.view().items.single().run { Triple(nextDate, this.due, payments) })
        pay("40"); pay("45")
        // Different every time, a price says nothing.
        recurring.save(recurring.open(id).form.copy(amountIsVariable = true))
        assertTrue(recurring.payments(id).stages.all { it.priceCents == null && it.year != null })
    }

    private val book get() = ledger.accountBook
    private fun account(id: String) = book.view().accounts.single { it.id == id }
    private fun AccountFormState.with(change: AccountFormState.() -> AccountFormState) = book.edit(AccountEditInput(this, change())).form
    private fun openedAccount(id: String? = null) = book.open(AccountOpenInput(id, "#2F6B4F")).form

    @Test
    fun anAccountsStatementCountsBackFromItsBalance() {
        insert("older", 300)
        insert("newer", 200, split(SplitEntryMethod.EQUAL, 100, 100))
        val statement = book.statement("main")
        assertEquals(99_500L, account("main").balanceCents)
        assertEquals(listOf(99_500L), statement.entries.take(1).map { it.balanceCents })
        assertEquals(setOf("older" to null, "newer" to 100L), statement.entries.map { it.id to it.ownCents }.toSet())
        assertEquals(13, statement.history.size)
        assertEquals(99_500L, statement.history.last().cents)
        assertEquals(199_500L, book.view().netWorthCents)
        assertEquals(mapOf("2026-10" to Flow(0, 300, -300)), book.flow(FlowInput("main", listOf("older"))).months)
    }

    @Test
    fun aSharedAccountsPartsFollowEachOther() {
        assertEquals(Outcome("NAME_REQUIRED", "NAME"), book.save(openedAccount()))
        val cash = openedAccount().with { copy(name = "Casa", type = AccountType.CASH, ownershipKind = AccountOwnershipKind.SHARED) }
        assertEquals("payments", cash.iconKey)
        assertEquals(Outcome("SHARED_MEMBERS", "MEMBERS"), book.save(cash))

        fun AccountFormState.member(id: String?, change: AccountMemberFormState.() -> AccountMemberFormState) =
            with { copy(members = members.map { if (it.personId == id) it.change() else it }) }
        fun AccountFormState.parts() = members.map { it.ownershipPercent to it.defaultExpensePercent }
        val equal = cash.member("anna") { copy(enabled = true) }
        assertEquals(listOf("50,00" to "50,00", "50,00" to "50,00"), equal.parts())
        val typed = equal.with { copy(equalShares = false) }.member(null) { copy(ownershipPercent = "70") }
        assertEquals(listOf("70" to "70", "30,00" to "30,00"), typed.parts())
        val apart = typed.with { copy(separateExpenses = true) }.member(null) { copy(defaultExpensePercent = "60") }
        assertEquals(listOf("70" to "60", "30,00" to "40,00"), apart.parts())
        assertEquals(Outcome(), book.save(apart))

        val casa = book.view().accounts.single { it.name == "Casa" }
        assertEquals(Outcome(), book.save(ContributionFormState(casa.id, amount = "100", date = "2026-10-02", sourceAccountId = "main")))
        assertEquals(10_000L to 7_000L, account(casa.id).let { it.balanceCents to it.ownerCents })
        assertEquals(90_000L, account("main").balanceCents)
        val contribution = book.openContribution(row().id)
        assertEquals(Outcome("AMOUNT_POSITIVE", "AMOUNT"), book.save(contribution.copy(amount = "0")))
        assertEquals(Outcome(), book.save(contribution.copy(amount = "50")))
        assertEquals(5_000L, account(casa.id).balanceCents)
        // It received money from its members, so it cannot stop being shared.
        val alone = openedAccount(casa.id).with { copy(ownershipKind = AccountOwnershipKind.PERSONAL) }
        assertEquals(Outcome("SHARED_HISTORY", "OWNERSHIP"), book.save(alone))
    }

    @Test
    fun anAccountGoesWithItsRecurringItemsAndComesBackWithThem() {
        recurring("gym", 4_000)
        assertEquals(ArchiveView(1, emptyList()), book.archiveCandidate("main"))
        book.archive("main")
        assertEquals(listOf("savings"), book.view().accounts.map { it.id })
        assertEquals(TemplateStatus.PAUSED, template("gym").status)
        ledger.undo()
        assertTrue(account("main").default)
        assertEquals(TemplateStatus.ACTIVE, template("gym").status)

        sharedAccount()
        book.reorder(OrderInput(listOf("main", "home", "savings")))
        assertEquals(listOf("main", "home", "savings"), book.view().accounts.map { it.id })
        assertThrows(IllegalArgumentException::class.java) { book.reorder(OrderInput(listOf("main"))) }
    }

    private val shelf get() = ledger.categoryBook
    private fun openedCategory(id: String? = null, parentId: String? = null) = shelf.open(CategoryOpenInput(id, parentId, color = "#2F6B4F"))

    @Test
    fun aCategoryCountsWhatIsInsideItAndTheRestHasNone() {
        assertEquals(Outcome("CATEGORY_NAME_REQUIRED", "NAME"), shelf.save(openedCategory().form))
        assertEquals(Outcome(), shelf.save(openedCategory(parentId = "food").form.copy(name = " Cafès ")))
        val coffee = ledger.view().categories.single { it.name == "Cafès" }
        assertEquals("food", coffee.parentId)
        fun spend(amount: String, category: String?, date: String) =
            assertEquals(Outcome(), ledger.save(ledger.open(OpenInput(categoryId = category)).form.with { copy(amount = amount, date = date, name = amount) }))
        val today = LocalDate.now()
        val before = YearMonth.from(today).minusMonths(1)
        spend("10", "food", today.toString())
        spend("5", coffee.id, today.toString())
        spend("3", null, today.toString())
        spend("2", coffee.id, before.atDay(1).toString())

        val (total, rows) = shelf.view().expense
        fun of(id: String?) = rows.single { it.id == id }
        assertEquals(listOf(1_800L, 1_500L, 500L, 300L), listOf(total, of("food").figures, of(coffee.id).figures, of(null).figures).map { it.monthCents })
        assertEquals(listOf(200L, 1_500L), of("food").figures.history.takeLast(2).map { it.cents })
        assertEquals(before.toString(), of("food").figures.history[11].month)
        assertEquals(total.yearCents, rows.filter { it.parentId == null }.sumOf { it.figures.yearCents })
        // Of the twelve months before, only one has anything in it, and it is the first there is.
        assertEquals(200L, total.averageCents)
        val past = shelf.view(CategoriesInput(before.toString())).expense
        assertEquals(listOf(200L, 0L), listOf(past.total.monthCents, past.total.averageCents))
        assertEquals(total.history, past.total.history)
        assertEquals(listOf("pay"), shelf.view().income.rows.map { it.id })
        assertEquals(MovementType.INCOME, ledger.open(OpenInput(categoryId = "pay")).form.type)
    }

    private val analysis get() = ledger.analysisBook
    private val thisMonth = YearMonth.now()

    private fun record(id: String, cents: Long, date: LocalDate, category: String? = "food", account: String = "main", trip: String? = null, oneTime: Boolean = false, templateId: String? = null, type: MovementType = MovementType.EXPENSE) =
        MovementRepository(db.database.movementsQueries, db.database.splitsQueries).create(
            MovementDraft(
                id = id, type = type, amountCents = cents, date = date.toString(), accountId = account, destinationAccountId = null, categoryId = category,
                name = id, payee = null, notes = null, isOneTime = oneTime, tripId = trip, templateId = templateId,
                expenseFunding = ExpenseFunding.OWNER,
            ),
            T0,
        )

    /** Two finished months, the first one three before this one, with a trip, a recurring payment, something extraordinary and income. */
    private fun aHistory(): Pair<YearMonth, YearMonth> {
        val (earlier, later) = thisMonth.minusMonths(3) to thisMonth.minusMonths(1)
        TripRepository(db.database.tripsQueries).create(TripDraft("roma", "Roma", TripType.TRIP, TripStatus.FINISHED, null, null, null, null, null, null), T0)
        assertEquals(Outcome(), shelf.save(openedCategory(parentId = "food").form.copy(name = "inside")))
        val inside = ledger.view().categories.single { it.name == "inside" }.id
        recurring("rent", 50_000)
        record("salary", 200_000, earlier.atDay(1), "pay", type = MovementType.INCOME)
        record("rent-1", 50_000, earlier.atDay(1), templateId = "rent")
        record("shop-1", 3_000, earlier.atDay(5))
        record("salary-2", 210_000, later.atDay(1), "pay", type = MovementType.INCOME)
        record("rent-2", 52_000, later.atDay(2), templateId = "rent")
        record("shop-2", 4_000, later.atDay(5), inside)
        record("shop-3", 1_000, later.atDay(28), account = "savings")
        record("sofa", 30_000, later.atDay(9), null, oneTime = true)
        record("hotel", 20_000, later.atDay(20), trip = "roma")
        return earlier to later
    }

    @Test
    fun whatAnalysisAddsUpIsWhatTheCanonicalFiguresSay() {
        val (_, later) = aHistory()
        val canonical = AnalysisRepository(db.database.analysisQueries, db.database.analysisInsightsQueries)
        listOf(null, "main", "savings").forEach { account ->
            val view = analysis.view(AnalysisInput(later.toString(), accountId = account))
            assertEquals(12, view.months.size)
            assertEquals(thisMonth.toString(), view.months.last().month)
            view.months.forEach { month ->
                val from = YearMonth.parse(month.month)
                val totals = canonical.periodTotals(from.atDay(1).toString(), from.plusMonths(1).atDay(1).toString(), accountId = account)
                assertEquals(listOf(totals.actualExpenseCents, totals.actualIncomeCents), listOf(month.spentCents, month.incomeCents))
            }
            val shown = view.months.indexOfFirst { it.month == later.toString() }
            assertEquals(view.spentCents, view.months[shown].spentCents)
            view.months.indices.forEach { at ->
                assertEquals(view.months[at].spentCents, view.rows.sumOf { it.months[at] })
                assertEquals(view.months[at].spentCents, view.kinds.sumOf { it.months[at] })
            }
            assertEquals(view.spentCents, view.rows.sumOf { it.cents })
            assertEquals(view.spentCents, view.pace.now.last())
            assertEquals(view.incomeCents, view.income.sumOf { it.cents })
        }

        val view = analysis.view(AnalysisInput(later.toString()))
        assertEquals(mapOf(ActualKind.RECURRING to 52_000L, ActualKind.VARIABLE to 5_000L, ActualKind.TRIP to 20_000L, ActualKind.ONE_OFF to 30_000L), view.kinds.associate { it.kind to it.cents })
        // What goes inside a category is its, and what is spent on a trip is the trip's.
        assertEquals(listOf("category:food" to 57_000L, "none" to 30_000L, "trip:roma" to 20_000L), view.rows.map { it.key to it.cents })
        assertEquals(listOf("sofa", "hotel", "shop-2", "shop-3"), view.biggest.map { it.id })
        assertEquals(listOf(RecurringCents("rent", "rent-2", 52_000)), view.recurring)
        assertEquals(listOf("shop-3", "shop-2", "rent-2"), analysis.movements(AnalysisMovementsInput(later.toString(), key = "category:food")).map { it.id })
        assertEquals(view.spentCents, analysis.movements(AnalysisMovementsInput(later.toString())).sumOf { it.cents })
        // One account's part of it all, and what there is in each.
        assertEquals(1_000L * 10_000 / view.spentCents, analysis.view(AnalysisInput(later.toString(), accountId = "savings")).shareBasisPoints)
        assertEquals(view.worthCents, view.accounts.sumOf { it.cents })
        assertEquals(view.incomeCents - view.spentCents, view.worthChangeCents)
    }

    @Test
    fun analysisComparesWithWhatIsAskedAndSaysWhenThereIsNothing() {
        val (earlier, later) = aHistory()
        fun against(period: String, compare: String?) = analysis.view(AnalysisInput(period, compare)).before
        // Of the twelve months before, two have come since there is anything, and one of them is empty.
        assertEquals(AnalysisBefore(2, 26_500, 100_000), against(later.toString(), AVERAGE))
        assertEquals(AnalysisBefore(1, 53_000, 200_000), against(later.toString(), earlier.toString()))
        assertNull(against(later.toString(), later.minusMonths(1).toString()))
        assertNull(against(later.toString(), null))
        assertNull(against(earlier.toString(), AVERAGE))
        assertNull(against(later.toString(), later.toString()))
        assertNull(against(later.year.toString(), (later.year - 5).toString()))
        // The year it all began in counts only if it began with it.
        assertEquals(earlier.monthValue == 1, against((earlier.year + 1).toString(), earlier.year.toString()) != null)

        val view = analysis.view(AnalysisInput(later.toString(), earlier.toString()))
        assertEquals(mapOf("category:food" to 53_000L, "none" to 0L, "trip:roma" to 0L), view.rows.associate { it.key to it.beforeCents })
        assertEquals(53_000L, view.pace.before?.last())
        assertEquals(later.lengthOfMonth(), view.pace.before?.size)

        // This month is not over: the others count up to today's day, and their pace goes on to the end.
        val today = LocalDate.now()
        val running = analysis.view(AnalysisInput(thisMonth.toString(), later.toString()))
        val soFar = listOf(2 to 52_000L, 5 to 4_000L, 9 to 30_000L, 20 to 20_000L, 28 to 1_000L).filter { it.first <= today.dayOfMonth }.sumOf { it.second }
        assertTrue(running.running)
        assertEquals(soFar, running.before?.spentCents)
        assertEquals(today.dayOfMonth, running.pace.now.size)
        assertEquals(107_000L, running.pace.before?.last())
    }

    @Test
    fun aCategoryInAnalysisOpensToThoseInsideItAndTheMoneyFlowsAddUp() {
        val (_, later) = aHistory()
        record("loose", 700, later.atDay(6), "food")
        val view = analysis.view(AnalysisInput(later.toString()))
        val food = view.rows.single { it.key == "category:food" }
        assertEquals(2, food.inside.size)
        assertEquals(food.cents, food.inside.sumOf { it.cents })
        assertEquals(food.months, food.months.indices.map { at -> food.inside.sumOf { it.months[at] } })
        food.inside.forEach { own ->
            assertEquals(own.cents, analysis.movements(AnalysisMovementsInput(later.toString(), key = own.key)).sumOf { it.cents })
        }
        assertTrue(view.rows.filter { it.key != "category:food" }.all { it.inside.isEmpty() })
        assertEquals(view.kinds.associate { it.kind to it.cents }.filterValues { it != 0L }, view.flows.groupBy { it.kind }.mapValues { (_, own) -> own.sumOf { it.cents } })
        assertEquals(view.rows.associate { it.key to it.cents }.filterValues { it != 0L }, view.flows.groupBy { it.key }.mapValues { (_, own) -> own.sumOf { it.cents } })
        val against = analysis.view(AnalysisInput(later.toString(), AVERAGE))
        assertEquals(against.before?.spentCents, against.kinds.sumOf { it.beforeCents ?: 0L })
    }

    @Test
    fun whatThereWasBeforeTheRecordsBeginDoesNotCountAsMonthsOfThem() {
        val (earlier, later) = aHistory()
        record("there already", 500_000, LocalDate.of(2000, 1, 1), "pay", type = MovementType.INCOME)
        val view = analysis.view(AnalysisInput(later.toString(), AVERAGE))
        assertEquals(earlier.toString(), view.firstMonth)
        assertEquals(AnalysisBefore(2, 26_500, 100_000), view.before)
        assertEquals(view.averageCents, shelf.view(CategoriesInput(later.toString())).expense.total.averageCents)
    }

    @Test
    fun aRefundCountsInAnalysisWithItsExpense() {
        val month = thisMonth.minusMonths(1)
        record("coat", 9_000, month.atDay(3))
        assertEquals(Outcome(), ledger.refund(RefundInput("coat", "40", accountId = "main", date = month.plusMonths(1).atDay(1).toString())))
        val view = analysis.view(AnalysisInput(month.toString()))
        assertEquals(listOf(5_000L, 5_000L), listOf(view.spentCents, view.biggest.single().cents))
        assertEquals(listOf(MovementCents("coat", 5_000)), analysis.movements(AnalysisMovementsInput(month.toString())))
    }

    @Test
    fun whatACategoryGoesOnIsAddedUpByWhatItIsCalled() {
        shelf.save(openedCategory(parentId = "food").form.copy(name = "inside"))
        val inside = ledger.view().categories.single { it.name == "inside" }.id
        fun spend(name: String, amount: String, category: String?, date: String) =
            assertEquals(Outcome(), ledger.save(ledger.open(OpenInput(categoryId = category)).form.with { copy(amount = amount, date = date, name = name) }))
        spend("Forn", "2", "food", "2025-03-01")
        spend("forn ", "3", inside, "2025-04-01")
        spend("Mercat", "4", "food", "2025-04-02")
        spend("Mercat", "50", "food", "2024-04-02")
        spend("Res", "9", null, "2025-04-02")
        fun concepts(id: String?) = shelf.concepts(ConceptsInput(id, income = false, month = "2025-06"))
        assertEquals(listOf(ConceptRow("forn", 2, 500L), ConceptRow("Mercat", 1, 400L)), concepts("food"))
        assertEquals(listOf(ConceptRow("Res", 1, 900L)), concepts(null))
    }

    @Test
    fun aCategoryGoesOnlyInsideOneThatTakesIt() {
        shelf.save(openedCategory(parentId = "food").form.copy(name = "inside"))
        val inside = ledger.view().categories.single { it.name == "inside" }.id
        assertEquals(listOf("food"), openedCategory(inside).parentIds)
        // With others inside it cannot go in any.
        assertEquals(null, openedCategory("food").parentIds)
        assertEquals(Outcome("PARENT_HAS_CHILDREN", "PARENT"), shelf.save(openedCategory("food").form.copy(parentId = "pay")))
        assertEquals(Outcome("PARENT_INVALID", "PARENT"), shelf.save(openedCategory("pay").form.copy(parentId = inside)))
        val form = openedCategory(inside).form
        val changed = shelf.edit(CategoryEditInput(form, form.copy(kind = CategoryKind.INCOME)))
        assertEquals(null, changed.form.parentId)
        assertEquals(listOf("pay"), changed.parentIds)

        assertEquals(CategoryArchiveView(recurring = 0, budgets = 0, inside = 1), shelf.archiveCandidate("food"))
        shelf.archive("food")
        assertEquals(null, ledger.view().categories.single { it.id == inside }.parentId)
        ledger.undo()
        assertEquals("food", ledger.view().categories.single { it.id == inside }.parentId)
    }

    @Test
    fun aCategorysLimitIsMeasuredAsThePlanMeasuresIt() {
        val budgets = BudgetRepository(db.database.budgetsQueries)
        budgets.create(BudgetDraft("limit", "food", 1_000, null), T0)
        ledger.save(lunch.copy(date = LocalDate.now().toString()))
        assertEquals(CategoryBudget(1_250, 1_000, yearly = false), shelf.view().expense.rows.single { it.id == "food" }.budget)
        assertEquals(1, shelf.archiveCandidate("food").budgets)
    }

    @Test
    fun homeTellsWhereAnAccountIsGoing() {
        val today = LocalDate.of(2026, 10, 14)
        val settings = SettingsBook(db)
        fun view(account: String? = null, on: LocalDate = today) = ledger.homeBook.view(HomeInput(account), settings, on)
        insert("lunch", 1_000, date = "2026-10-13")
        insert("today", 500, date = "2026-10-14")
        insert("booked", 20_000, date = "2026-10-20")
        // Late: it comes out today, and again next month.
        recurring("rent", 60_000, next = "2026-10-12")
        TemplateRepository(db.database.templatesQueries).create(
            TemplateDraft(
                id = "salary", type = MovementType.INCOME, amountCents = 185_000, accountId = "main", destAccountId = null, categoryId = "pay",
                name = "salary", payee = null, notes = null, splitConfig = null, frequency = RecurrenceFrequency.MONTHLY, intervalCount = null,
                customUnit = null, dayOfMonth = 28, weekday = null, nextDueDate = "2026-10-28", amountIsVariable = false, amountFlexCents = null,
                dateFlexDays = null, leadNotificationDays = null, status = TemplateStatus.ACTIVE, tripId = null,
            ),
            T0,
        )
        val main = view().account!!
        assertEquals("main", main.id)
        assertEquals(98_500L, main.balanceCents)
        assertEquals(31, main.past.size)
        assertEquals(listOf(100_000L, 99_000L, 98_500L), main.past.takeLast(3))
        assertEquals(listOf("rent" to 38_500L, "booked" to 18_500L, "salary" to 203_500L, "rent" to 143_500L), main.ahead.map { it.name to it.leftCents })
        assertEquals(listOf(null, "booked", null, null), main.ahead.map { it.movementId })
        assertEquals("salary", main.income?.templateId)
        assertEquals(Lowest(18_500, "2026-10-20"), main.lowest)
        assertEquals(null, view("savings").account!!.lowest)
        assertEquals("main", view("gone").account!!.id)

        // An account that falls short within the two weeks the phone looks at, and a limit gone over.
        assertEquals(listOf(Warning("backup", "BACKUP")), view().warnings)
        val backups = File(dir, "backups")
        settings.choose(BackupChoice(backups.path, onClose = false))
        assertEquals(emptyList<Warning>(), view().warnings)
        insert("flight", 40_000, date = "2026-10-21")
        shelf.saveLimit(LimitForm(categoryId = "food", amount = "1"))
        assertEquals(
            listOf(Warning("account:main:risk", "SHORT", "main", 21_500, "2026-10-21"), "LIMIT"),
            view().warnings.map { if (it.kind == "LIMIT") it.kind else it },
        )
        assertEquals("REVIEW", view(on = LocalDate.of(2026, 11, 3)).warnings.last().kind)
    }

    @Test
    fun spendingTooFastIsToldOnTheSecondDay() {
        val settings = SettingsBook(db)
        settings.pace = PaceObservation(LocalDate.of(2026, 10, 13), LocalDate.of(2026, 10, 14))
        assertEquals(PaceObservation(LocalDate.of(2026, 10, 13), LocalDate.of(2026, 10, 14)), SettingsBook(db).pace)
        settings.pace = null
        assertEquals(null, SettingsBook(db).pace)
    }

    @Test
    fun aMonthsPlanIsToldByItsLimits() {
        val today = LocalDate.now()
        val plans = ledger.budgetBook
        val month = BudgetMonthInput(today.toString().take(7))
        assertEquals(null, plans.month(month).limitCents)

        val form = plans.edit(plans.open().form.let { PlanEditInput(it, it.copy(income = "2000", target = "500")) }).form
        assertEquals("1.500,00", form.limit)
        assertEquals(Outcome(), plans.save(form))
        shelf.saveLimit(LimitForm(categoryId = "food", amount = "10"))
        ledger.save(lunch.copy(date = today.toString()))
        val shown = plans.month(month)
        assertEquals(listOf(150_000L, 1_250L, 0L), listOf(shown.limitCents, shown.spentCents, shown.dueCents))
        // The other categories have what food leaves of the month's limit.
        assertEquals(RestRow(0, 149_000, 0, emptyList()), shown.rest)
        assertEquals(149_000L, plans.months().rest.limitCents)
        assertEquals(listOf(1_250L, 150_000L), listOf(shown.daily.spentCents, shown.daily.plannedCents))
        assertEquals(LimitRow("food", 1_250, 1_000, yearly = false), shown.limits.single())
        with(shown.daily.weeks.single { it.current }) { assertEquals(1_250L to listOf(1_250L), spentCents to spending.map { it.cents }) }
        assertEquals(listOf(50_000L, 50_000L), listOf(shown.saving.cents, shown.saving.plannedCents))
        assertEquals(MonthsCell(1_250, over = true), plans.months().limits.single().cells.last())

        // One inside another is told by it.
        val categories = CategoryRepository(db.database.categoriesQueries)
        categories.create(CategoryDraft("home", "home", CategoryKind.EXPENSE, CategoryNature.VARIABLE, null, null, null, 2), T0)
        categories.create(CategoryDraft("water", "water", CategoryKind.EXPENSE, CategoryNature.VARIABLE, "home", null, null, 3), T0)
        listOf("home", "water").forEach { assertEquals(Outcome(), ledger.save(lunch.copy(date = today.toString(), name = it, amount = if (it == "home") "10" else "15", categoryId = it))) }
        assertEquals(RestRow(2_500, 149_000, 0, listOf(RestCategory("home", 2_500, 0))), plans.month(month).rest)
    }

    @Test
    fun aYearlyPaymentIsWholeInTheMonthItIsPaid() {
        val today = LocalDate.now()
        val plans = ledger.budgetBook
        assertEquals(Outcome(), plans.save(plans.edit(plans.open().form.let { PlanEditInput(it, it.copy(income = "2000", target = "500")) }).form))
        shelf.saveLimit(LimitForm(categoryId = "food", amount = "100"))
        recurring("insurance", 12_000, RecurrenceFrequency.YEARLY, today.plusYears(1).toString())
        insert("paid", 12_000, templateId = "insurance", date = today.toString())
        val shown = plans.month(BudgetMonthInput(today.toString().take(7)))
        assertEquals(12_000L, shown.limits.single().spentCents)
        // The month was to set 10 of it aside, but gave all 120.
        assertEquals(149_000L, shown.daily.plannedCents)
        assertEquals(39_000L, shown.saving.cents)
        assertEquals(listOf("insurance" to 1_000L), shown.later.map { it.id to it.asideCents })
    }

    @Test
    fun thePlansLimitAndGoalFollowEachOther() {
        val plans = ledger.budgetBook
        fun PlanForm.with(change: PlanForm.() -> PlanForm) = plans.edit(PlanEditInput(this, change())).form
        val income = plans.open().form.with { copy(income = "2000") }
        val limited = income.with { copy(limit = "1200") }
        assertEquals("800,00", limited.target)
        assertEquals("1.300,00", limited.with { copy(target = "700") }.limit)
        assertEquals("", limited.with { copy(limit = "2500") }.target)
        assertEquals(Outcome("PLAN_TARGET", "TARGET"), plans.save(limited.with { copy(target = "3000") }))
        assertEquals(Outcome("LIMIT_POSITIVE", "AMOUNT"), plans.save(income.copy(limit = "0")))

        assertEquals(Outcome(), plans.save(limited))
        val opened = plans.open().form
        assertEquals(listOf("2.000,00", "800,00", "1.200,00"), listOf(opened.income, opened.target, opened.limit))
        assertEquals(Outcome(), plans.save(opened.with { copy(limit = "1000") }))
        assertEquals(opened.id, plans.open().form.id)
        assertEquals("1.000,00", plans.open().form.limit)
    }

    @Test
    fun aFirstPlanStartsFromWhatTheLastMonthsCameTo() {
        val month = LocalDate.now().minusMonths(1).withDayOfMonth(1).toString()
        ledger.save(lunch.copy(date = month, amount = "300"))
        val first = ledger.budgetBook.open().form
        assertEquals(listOf(PlanLimit("food", picked = true, "100,00")), first.limits)
        assertEquals("100,00", first.limit)
        assertEquals(Outcome(), ledger.budgetBook.save(first))
        assertEquals(10_000L, shelf.view().expense.rows.single { it.id == "food" }.budget?.limitCents)
        assertEquals(emptyList<PlanLimit>(), ledger.budgetBook.open().form.limits)
    }

    @Test
    fun aLimitIsSetChangedAndTakenAway() {
        fun budget(id: String = "food") = shelf.view().expense.rows.single { it.id == id }.budget
        assertEquals(LimitForm(categoryId = "food"), shelf.openLimit("food"))
        assertEquals(Outcome("LIMIT_POSITIVE", "AMOUNT"), shelf.saveLimit(LimitForm(categoryId = "food", amount = "0")))
        assertEquals(Outcome(), shelf.saveLimit(LimitForm(categoryId = "food", amount = "120,50")))
        assertEquals(CategoryBudget(0, 12_050, yearly = false), budget())

        shelf.save(openedCategory(parentId = "food").form.copy(name = "inside"))
        val inside = ledger.view().categories.single { it.name == "inside" }.id
        assertEquals("LIMIT_OVERLAP", shelf.saveLimit(LimitForm(categoryId = inside, amount = "10")).problem)
        assertEquals(Outcome(), shelf.saveLimit(LimitForm(categoryId = inside, amount = "10", yearly = true)))
        assertEquals("LIMIT_DUPLICATE", shelf.saveLimit(LimitForm(categoryId = "food", amount = "10")).problem)

        val opened = shelf.openLimit("food")
        assertEquals(Outcome(), shelf.saveLimit(opened.copy(amount = "900", yearly = true)))
        assertEquals(CategoryBudget(0, 90_000, yearly = true), budget())
        shelf.removeLimit(opened.id!!)
        assertEquals(null, budget())
        ledger.undo()
        assertEquals(90_000L, budget()?.limitCents)
    }

    @Test
    fun aBackupThatFailsOnClosingIsToldTheNextTime() {
        val folder = File(dir, "copies")
        SettingsBook(db).choose(BackupChoice(folder.path, onClose = true))
        Thread.sleep(50)
        ledger.save(lunch)
        folder.deleteRecursively()
        folder.writeText("not a folder any more")
        SettingsBook(db).backUpOnClose()
        assertEquals(true, SettingsBook(db).view().backupFailed)

        folder.delete()
        SettingsBook(db).backUp()
        assertEquals(false, SettingsBook(db).view().backupFailed)
    }

    @Test
    fun aBackupIsMadeAndRestored() {
        val folder = File(dir, "copies")
        val settings = SettingsBook(db)
        assertEquals("BACKUP_FOLDER_INVALID", settings.backUp().problem)
        assertEquals("BACKUP_FOLDER_INVALID", settings.choose(BackupChoice("copies", onClose = true)).problem)
        assertEquals("BACKUP_FOLDER_UNAVAILABLE", settings.choose(BackupChoice(File(db.file, "in").path, onClose = true)).problem)
        assertEquals(Outcome(), settings.choose(BackupChoice(folder.path, onClose = true)))
        // A new folder gets its first backup at once; choosing it again makes no other.
        assertEquals(Outcome(), settings.choose(BackupChoice(folder.path, onClose = true)))
        assertEquals(1, settings.view().copies.size)

        ledger.save(lunch)
        val made = File(folder, settings.backUp().file!!)
        assertEquals(0 to false, settings.view().let { it.lastBackupDays to it.backupDue })
        // Nothing changed since: closing makes no other. What is remembered outlives the service.
        SettingsBook(db).backUpOnClose()
        assertEquals(2, folder.list()!!.size)
        assertEquals(made.name to made.length(), settings.view().copies.first().let { it.name to it.bytes })

        ledger.save(lunch.copy(name = "Sopar", payee = "", amount = "30"))
        val bytes = java.util.Base64.getEncoder().encodeToString(made.readBytes())
        assertEquals("BACKUP_UNREADABLE", settings.prepareRestore(RestoreInput(made.name, 0, "AAAA")).problem)
        val ready = settings.prepareRestore(RestoreInput("..\\" + made.name, made.lastModified(), bytes))
        assertEquals(RestoreView(at = java.time.Instant.ofEpochMilli(made.lastModified()).toString()), ready)
        settings.discardRestore()
        assertThrows(IllegalArgumentException::class.java) { settings.restore() }
        assertEquals("BACKUP_UNREADABLE", settings.prepareRestore(RestoreInput("gone.gfbackup")).problem)
        settings.prepareRestore(RestoreInput(made.name))
        assertEquals(Outcome(), settings.restore())
        assertEquals(listOf("Dinar"), Ledger(db.database).view().movements.map { it.name })
        assertTrue(db.safetyCopy.exists())
    }

    @Test
    fun onlyWhoHasTheKeyIsAnswered() {
        Server(db.file, "secret").use { server ->
            fun ask(path: String, key: String?, body: String? = null): HttpResponse<String> {
                val request = HttpRequest.newBuilder(URI("http://127.0.0.1:${server.port}$path"))
                key?.let { request.header("Authorization", "Bearer $it") }
                body?.let { request.POST(HttpRequest.BodyPublishers.ofString(it)) }
                return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
            }
            assertEquals(401, ask("/api/ledger", null).statusCode())
            assertEquals(401, ask("/api/movements/save", "guess", "{}").statusCode())
            assertEquals(400, ask("/api/movements/save", "secret", "[]").statusCode())
            assertEquals(405, ask("/api/movements/save", "secret").statusCode())

            val saved = ask("/api/movements/save", "secret", Json.encodeToString(MovementFormState.serializer(), lunch))
            assertEquals(200, saved.statusCode())
            assertEquals(Outcome(), Json.decodeFromString<Outcome>(saved.body()))
            val view = Json.decodeFromString<LedgerView>(ask("/api/ledger", "secret").body())
            assertEquals(listOf("Dinar"), view.movements.map { it.name })

            val opened = ask("/api/movements/form/open", "secret", "{}")
            assertEquals("main", Json.decodeFromString<FormView>(opened.body()).form.accountId)
        }
    }

    @Test(timeout = 30_000)
    fun theServiceEndsWhenTheAppThatStartedItDoes() {
        val input = System.`in`
        val output = System.out
        val said = ByteArrayOutputStream()
        try {
            System.setIn(ByteArrayInputStream("secret\n".toByteArray()))
            System.setOut(PrintStream(said))
            main(arrayOf(File(dir, "other.db").path))
        } finally {
            System.setIn(input)
            System.setOut(output)
        }
        val port = said.toString().trim().removePrefix("Listening on ").toInt()
        assertThrows(ConnectException::class.java) { Socket(InetAddress.getLoopbackAddress(), port).close() }
    }

    private companion object {
        const val T0 = "2026-10-01T08:00:00Z"
    }
}
