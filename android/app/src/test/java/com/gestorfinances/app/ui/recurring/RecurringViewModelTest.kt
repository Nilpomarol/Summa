package com.gestorfinances.app.ui.recurring

import com.gestorfinances.ui.resources.Res
import com.gestorfinances.ui.resources.movement_validation_income_owner
import com.gestorfinances.ui.resources.template_validation_allocation_kept
import com.gestorfinances.ui.resources.template_validation_date_flex_invalid
import com.gestorfinances.ui.resources.template_validation_interval_required
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.gestorfinances.app.data.FinancialDataRevision
import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.repository.AccountDraft
import com.gestorfinances.app.data.repository.AccountMemberDraft
import com.gestorfinances.app.data.repository.AccountOwnershipKind
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AccountType
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.BudgetDraft
import com.gestorfinances.app.data.repository.BudgetPeriod
import com.gestorfinances.app.data.repository.BudgetRepository
import com.gestorfinances.app.data.repository.BudgetScope
import com.gestorfinances.app.data.repository.RepositoryTestSupport
import com.gestorfinances.app.ui.movements.ExpenseKind
import com.gestorfinances.app.ui.movements.MovementsViewModel
import com.gestorfinances.app.ui.movements.SplitEditorState
import com.gestorfinances.app.ui.movements.USER_PARTICIPANT_ID
import com.gestorfinances.app.data.repository.CategoryRepository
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
import com.gestorfinances.app.data.repository.SplitRepository
import com.gestorfinances.app.data.repository.TemplateDraft
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TemplateSplitConfig
import com.gestorfinances.app.data.repository.TemplateSplitConfigLine
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.occurrenceSplit
import com.gestorfinances.app.data.repository.userShareCents
import com.gestorfinances.app.data.repository.TagRepository
import com.gestorfinances.app.data.repository.TagDraft
import com.gestorfinances.app.data.repository.TripRepository
import com.gestorfinances.app.data.repository.TripDraft
import com.gestorfinances.app.data.repository.TripStatus
import com.gestorfinances.app.data.repository.TripType
import com.gestorfinances.app.domain.rules.CustomRecurrenceUnit
import com.gestorfinances.app.domain.rules.DetectedTemplateAction
import com.gestorfinances.app.domain.rules.RecurrenceFrequency
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecurringViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // Regression: template rows / due-prompt cards used to show the movement's full total no
    // matter the split, unlike MovementListItem (which shows the user's own share as the primary
    // figure and the total as a secondary line for a shared movement). userShareCents is the pure
    // rule TemplateAmountDisplay now uses to derive that primary figure.
    @Test
    fun `userShareCents returns the rescaled user line when the config reconciles`() {
        val config = TemplateSplitConfig(
            entryMethod = "equal",
            payer = "user",
            lines = listOf(
                TemplateSplitConfigLine(party = "user", owedAmountCents = 500),
                TemplateSplitConfigLine(party = "laura", owedAmountCents = 500),
            ),
        )

        assertEquals(500L, config.userShareCents(1_000))
    }

    @Test
    fun `userShareCents rescales the user's share when the amount has since changed`() {
        val config = TemplateSplitConfig(
            entryMethod = "equal",
            payer = "user",
            lines = listOf(
                TemplateSplitConfigLine(party = "user", owedAmountCents = 500),
                TemplateSplitConfigLine(party = "laura", owedAmountCents = 500),
            ),
        )

        // Confirmed amount (1200) differs from the stored config sum (1000) -- the user's share
        // must scale proportionally (600), not stay pinned to the stale stored value (500).
        assertEquals(600L, config.userShareCents(1_200))
    }

    // An allocated shared-account income edited in the template form keeps its 40/60 allocation
    // through metadata edits, and a change that would reinterpret it is refused, not guessed.
    @Test
    fun aTappedReminderOpensRecordingThatItemEvenBeforeItIsDueOrLoaded() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2026-02-10"), createdAt = NOW)
            val revision = FinancialDataRevision()
            val viewModel = viewModel(store, today = LocalDate.parse("2026-02-08"), revision = revision)

            // Nothing loaded yet, and the occurrence is two days away.
            viewModel.onConfirmRequested("rent")
            advanceUntilIdle()

            val prompt = requireNotNull(viewModel.state.value.confirmPrompt)
            assertEquals("rent", prompt.templateId)
            assertEquals("2026-02-10", prompt.date)

            viewModel.onConfirmDismissed()
            viewModel.onConfirmRequested("gone")
            advanceUntilIdle()
            assertNull(viewModel.state.value.confirmPrompt)

            // Its quieter choices act on it too, though it is not due yet: skipping moves it on.
            viewModel.onConfirmRequested("rent")
            var undo: (suspend () -> Boolean)? = null
            viewModel.onConfirmSkipClicked { undo = it }
            advanceUntilIdle()
            assertNull(viewModel.state.value.confirmPrompt)
            assertEquals("2026-03-01", store.templates.listActive().single().nextDueDate)

            // And the skip can be taken back, to the date it was on.
            assertEquals(1L, revision.value.value)
            store.driver.execute(null, "PRAGMA query_only = ON", 0)
            revision.applyUndo(requireNotNull(undo))
            assertEquals(1L, revision.value.value)
            assertTrue(viewModel.state.value.errorMessage != null)
            store.driver.execute(null, "PRAGMA query_only = OFF", 0)
            revision.applyUndo(requireNotNull(undo))
            advanceUntilIdle()
            assertEquals(2L, revision.value.value)
            assertEquals("2026-02-10", store.templates.listActive().single().nextDueDate)
        }
    }

    @Test
    fun editingAnAllocatedTemplateKeepsItsAllocationAndRefusesReinterpretingIt() = runTest(dispatcher) {
        freshStore().use { store ->
            store.people.create(PersonDraft(id = "laura", name = "Laura", avatar = null, color = null, notes = null), createdAt = NOW)
            store.accounts.create(sharedAccountDraft("joint", "laura"), createdAt = NOW)
            store.accounts.create(accountDraft("checking").copy(isDefault = false), createdAt = NOW)
            val allocation = incomeAllocation40to60()
            store.templates.create(
                monthlyTemplateDraft("salary", nextDueDate = "2026-02-01").copy(
                    type = MovementType.INCOME,
                    accountId = "joint",
                    amountCents = 10_000,
                    splitConfig = allocation,
                ),
                createdAt = NOW,
            )
            val viewModel = viewModel(store)
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onEditClicked(viewModel.state.value.templates.single())
            // The stored allocation is shown as the answer to whose income it is.
            assertEquals(ExpenseKind.SHARED, viewModel.state.value.form!!.sharing)
            assertTrue(viewModel.state.value.form!!.splitEditor != null)
            viewModel.onFormChanged(
                viewModel.state.value.form!!.copy(
                    name = "Nòmina",
                    notes = "Compte conjunt",
                    nextDueDate = "2026-02-15",
                    frequency = RecurrenceFrequency.WEEKLY,
                ),
            )
            viewModel.onSaveClicked()
            advanceUntilIdle()

            assertNull(viewModel.state.value.form)
            val edited = store.templates.getActive("salary")!!
            assertEquals("Nòmina", edited.name)
            assertEquals(RecurrenceFrequency.WEEKLY, edited.frequency)
            assertEquals(allocation, edited.splitConfig)

            // An income allocated between members cannot move to a personal account.
            viewModel.onEditClicked(viewModel.state.value.templates.single())
            viewModel.onFormChanged(viewModel.state.value.form!!.copy(accountId = "checking"))
            viewModel.onSaveClicked()
            advanceUntilIdle()

            assertEquals(Res.string.template_validation_allocation_kept, viewModel.state.value.form!!.errorRes)
            assertEquals(TemplateFormField.ACCOUNT, viewModel.state.value.form!!.errorField)
            assertEquals("joint", store.templates.getActive("salary")!!.accountId)
            assertEquals(allocation, store.templates.getActive("salary")!!.splitConfig)
        }
    }

    // The same choice made in the movement form (a recurring expense on a shared account, with the
    // account's default shares) and in the template form stores the same split, and an occurrence
    // of the template-form one can be confirmed with that split.
    @Test
    fun aSharedAccountExpenseTemplateStoresTheSameSplitFromEitherForm() = runTest(dispatcher) {
        freshStore().use { store ->
            store.people.create(PersonDraft(id = "laura", name = "Laura", avatar = null, color = null, notes = null), createdAt = NOW)
            store.accounts.create(sharedAccountDraft("joint", "laura"), createdAt = NOW)

            val movements = MovementsViewModel(
                movementRepository = store.movements,
                accountRepository = store.accounts,
                categoryRepository = store.categories,
                personRepository = store.people,
                tripRepository = store.trips,
                tagRepository = store.tags,
                splitRepository = store.splits,
                ioDispatcher = dispatcher,
                templateRepository = store.templates,
            )
            movements.onAddClicked(tripId = null, accountId = "joint")
            advanceUntilIdle()
            movements.editor.onFormChanged(
                movements.editor.form.value!!.copy(
                    amount = "100",
                    date = "2026-01-10",
                    name = "Súper",
                    isRecurring = true,
                    recurringFrequency = RecurrenceFrequency.MONTHLY,
                ),
            )
            movements.editor.onSaveClicked()
            advanceUntilIdle()
            val fromMovementForm = store.templates.listActive().single()

            val viewModel = viewModel(store, today = LocalDate.parse("2026-02-10"))
            viewModel.onScreenShown()
            advanceUntilIdle()
            viewModel.onAddClicked()
            viewModel.onFormChanged(
                viewModel.state.value.form!!.copy(
                    type = MovementType.EXPENSE,
                    amount = "100",
                    accountId = "joint",
                    name = "Súper",
                    frequency = RecurrenceFrequency.MONTHLY,
                    dayOfMonth = "10",
                    nextDueDate = "2026-02-10",
                ),
            )
            viewModel.onSaveClicked()
            advanceUntilIdle()
            val fromTemplateForm = store.templates.listActive().single { it.id != fromMovementForm.id }

            assertTrue(fromMovementForm.splitConfig != null)
            assertEquals(fromMovementForm.splitConfig, fromTemplateForm.splitConfig)

            viewModel.onConfirmClicked(viewModel.state.value.duePrompts.single { it.template.id == fromTemplateForm.id })
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()

            val occurrence = store.movements.listActive().single { it.templateId == fromTemplateForm.id }
            assertTrue(occurrence.isShared)
            assertEquals(5_000L, occurrence.userShareCents)
        }
    }

    // An occurrence confirmed at a different amount than the template's is split by rescaling the
    // stored allocation (template_split_rescale): 40/60 of 100 EUR becomes 60/90 of 150 EUR. What the
    // confirm sheet previews is exactly the split the movement is saved with.
    @Test
    fun confirmingAnAllocationAtANewAmountSavesExactlyWhatWasPreviewed() = runTest(dispatcher) {
        freshStore().use { store ->
            store.people.create(PersonDraft(id = "laura", name = "Laura", avatar = null, color = null, notes = null), createdAt = NOW)
            store.accounts.create(sharedAccountDraft("joint", "laura"), createdAt = NOW)
            store.templates.create(
                monthlyTemplateDraft("salary", nextDueDate = "2026-01-01").copy(
                    type = MovementType.INCOME,
                    accountId = "joint",
                    amountCents = 10_000,
                    splitConfig = incomeAllocation40to60(),
                ),
                createdAt = NOW,
            )
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onConfirmClicked(viewModel.state.value.duePrompts.single())
            viewModel.onConfirmFormChanged(viewModel.state.value.confirmPrompt!!.copy(amount = "150"))
            val prompt = viewModel.state.value.confirmPrompt!!
            val preview = prompt.splitConfig.previewShares(15_000, viewModel.state.value.people)
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()

            assertEquals(listOf(6_000L, 9_000L), preview.map { it.amountCents })
            val occurrence = store.movements.listActive().single()
            val persisted = store.splits.getForMovement(occurrence.id)!!.lines
            assertEquals(
                preview.map { Triple(it.isUser, it.personName, it.amountCents) },
                persisted.map { line ->
                    Triple(
                        line.participantKind == SplitParticipantKind.USER,
                        line.personId?.let { id -> viewModel.state.value.people.single { it.id == id }.name },
                        line.owedAmountCents,
                    )
                },
            )
            assertEquals(6_000L, store.analysis.periodTotals(fromDate = "2026-01-01", toDate = "2026-01-02").actualIncomeCents)
        }
    }

    // The budget forecast counts a pending recurring expense as the actual expense its occurrence
    // would add. Here the template's amount (150 EUR) no longer matches its stored 40/60 split (set
    // at 100 EUR): the forecast must rescale it like the occurrence does, not read the stored line.
    @Test
    fun theBudgetForecastCountsWhatConfirmingTheOccurrenceAddsToActualExpense() = runTest(dispatcher) {
        freshStore().use { store ->
            store.people.create(PersonDraft(id = "laura", name = "Laura", avatar = null, color = null, notes = null), createdAt = NOW)
            store.accounts.create(sharedAccountDraft("joint", "laura"), createdAt = NOW)
            store.budgets.create(
                BudgetDraft(
                    id = "overall",
                    categoryId = null,
                    limitAmountCents = 100_000,
                    alertThresholdPercent = null,
                    scope = BudgetScope.OVERALL_MONTH,
                    period = BudgetPeriod.MONTHLY,
                ),
                createdAt = NOW,
            )
            store.templates.create(
                monthlyTemplateDraft("groceries", nextDueDate = "2026-01-20").copy(
                    accountId = "joint",
                    amountCents = 15_000,
                    splitConfig = TemplateSplitConfig(
                        entryMethod = "exact",
                        payer = "user",
                        lines = listOf(
                            TemplateSplitConfigLine(party = "user", owedAmountCents = 4_000),
                            TemplateSplitConfigLine(party = "laura", owedAmountCents = 6_000),
                        ),
                    ),
                ),
                createdAt = NOW,
            )
            val today = LocalDate.parse("2026-01-20")
            fun projection() = store.budgets.monthPlan(
                month = YearMonth.from(today),
                today = today,
                templates = store.templates.listActive(),
                categoryParentById = emptyMap(),
            ).plan.total
            val before = projection()

            val viewModel = viewModel(store, today = today)
            viewModel.onScreenShown()
            advanceUntilIdle()
            viewModel.onConfirmClicked(viewModel.state.value.duePrompts.single())
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()
            val after = projection()

            assertEquals(6_000L, before.dueCents)
            assertEquals(
                "the forecast is what the occurrence actually adds",
                before.dueCents,
                after.actualCents - before.actualCents,
            )
            assertEquals(0L, after.dueCents)
        }
    }

    // Regression: the template form saved an income into a shared account with no split, so the
    // whole income silently counted as the owner's although nobody said whose it was.
    @Test
    fun aNewSharedAccountIncomeTemplateNeedsToBeToldWhoseIncomeItIs() = runTest(dispatcher) {
        freshStore().use { store ->
            store.people.create(personDraft("laura"), createdAt = NOW)
            store.accounts.create(sharedAccountDraft("joint", "laura"), createdAt = NOW)
            val viewModel = viewModel(store)
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onAddClicked()
            viewModel.onFormChanged(sharedIncomeForm(viewModel.state.value.form!!))
            viewModel.onSaveClicked()
            advanceUntilIdle()

            assertEquals(Res.string.movement_validation_income_owner, viewModel.state.value.form!!.errorRes)
            assertTrue(store.templates.listActive().isEmpty())
        }
    }

    // Regression: an allocation between the owner and Laura on account A followed its template to
    // shared account B, whose members are the owner and Marc.
    @Test
    fun anAllocationDoesNotFollowItsTemplateToAnotherSharedAccount() = runTest(dispatcher) {
        freshStore().use { store ->
            store.people.create(personDraft("laura"), createdAt = NOW)
            store.people.create(personDraft("marc"), createdAt = NOW)
            store.accounts.create(sharedAccountDraft("joint", "laura"), createdAt = NOW)
            store.accounts.create(sharedAccountDraft("house", "marc"), createdAt = NOW)
            store.templates.create(
                monthlyTemplateDraft("salary", nextDueDate = "2026-02-01").copy(
                    type = MovementType.INCOME,
                    accountId = "joint",
                    amountCents = 10_000,
                    splitConfig = incomeAllocation40to60(),
                ),
                createdAt = NOW,
            )
            val viewModel = viewModel(store)
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onEditClicked(viewModel.state.value.templates.single())
            viewModel.onFormChanged(viewModel.state.value.form!!.copy(accountId = "house"))
            viewModel.onSaveClicked()
            advanceUntilIdle()

            val stored = store.templates.getActive("salary")!!
            assertEquals("joint", stored.accountId)
            assertEquals(incomeAllocation40to60(), stored.splitConfig)
            assertEquals(Res.string.template_validation_allocation_kept, viewModel.state.value.form!!.errorRes)
            // The new account asks whose income it is afresh.
            assertNull(viewModel.state.value.form!!.sharing)

            viewModel.onSharingSelected(ExpenseKind.SHARED)
            viewModel.onSaveClicked()
            advanceUntilIdle()

            val moved = store.templates.getActive("salary")!!
            assertEquals("house", moved.accountId)
            assertEquals(setOf("user", "marc"), moved.splitConfig!!.lines.map { it.party }.toSet())
        }
    }

    // Mine is an explicit answer: no split is stored and the whole occurrence is the owner's income.
    @Test
    fun aSharedIncomeTemplateAnsweredMineCountsTheWholeIncomeAsTheOwners() = runTest(dispatcher) {
        freshStore().use { store ->
            val viewModel = sharedIncomeTemplateViewModel(store)
            viewModel.onSharingSelected(ExpenseKind.PERSONAL)
            viewModel.onSaveClicked()
            advanceUntilIdle()

            val template = store.templates.listActive().single()
            assertNull(template.splitConfig)
            confirmFirstOccurrence(viewModel)
            assertEquals(10_000L, store.analysis.periodTotals(fromDate = "2026-02-01", toDate = "2026-02-02").actualIncomeCents)
        }
    }

    // Shared stores the allocation the user sees in the split editor, and its occurrences count the
    // owner's share as income without making anyone owe anything.
    @Test
    fun aSharedIncomeTemplateAnsweredSharedStoresTheAllocationShown() = runTest(dispatcher) {
        freshStore().use { store ->
            val viewModel = sharedIncomeTemplateViewModel(store)
            viewModel.onSharingSelected(ExpenseKind.SHARED)
            viewModel.onSplitEditorChanged(split40to60(viewModel.state.value.form!!.splitEditor!!))
            viewModel.onSaveClicked()
            advanceUntilIdle()

            val stored = store.templates.listActive().single().splitConfig!!
            assertEquals(
                mapOf("user" to 4_000L, "laura" to 6_000L),
                stored.lines.associate { it.party to it.owedAmountCents },
            )
            confirmFirstOccurrence(viewModel)
            assertEquals(4_000L, store.analysis.periodTotals(fromDate = "2026-02-01", toDate = "2026-02-02").actualIncomeCents)
            assertEquals(0L, store.people.getActive("laura")!!.balanceCents)
        }
    }

    // Another member's income is theirs in full: the owner's share is nothing, and no debt appears.
    @Test
    fun aSharedIncomeTemplateAnsweredAnotherMemberNeedsTheMemberAndIsNotTheOwners() = runTest(dispatcher) {
        freshStore().use { store ->
            val viewModel = sharedIncomeTemplateViewModel(store)
            viewModel.onSharingSelected(ExpenseKind.FOR_OTHER)
            viewModel.onSaveClicked()
            advanceUntilIdle()
            assertEquals(TemplateFormField.PERSON, viewModel.state.value.form!!.errorField)
            assertTrue(store.templates.listActive().isEmpty())

            viewModel.onSharingPersonSelected("laura")
            viewModel.onSaveClicked()
            advanceUntilIdle()

            val stored = store.templates.listActive().single().splitConfig!!
            assertEquals(mapOf("user" to 0L, "laura" to 10_000L), stored.lines.associate { it.party to it.owedAmountCents })
            confirmFirstOccurrence(viewModel)
            assertEquals(0L, store.analysis.periodTotals(fromDate = "2026-02-01", toDate = "2026-02-02").actualIncomeCents)
            assertEquals(0L, store.people.getActive("laura")!!.balanceCents)
        }
    }

    // The same answers in the movement form and in the template form store the same split.
    @Test
    fun theMovementFormAndTheTemplateFormStoreTheSameSharedIncomeAllocation() = runTest(dispatcher) {
        freshStore().use { store ->
            store.people.create(personDraft("laura"), createdAt = NOW)
            store.accounts.create(sharedAccountDraft("joint", "laura"), createdAt = NOW)
            val movements = MovementsViewModel(
                movementRepository = store.movements,
                accountRepository = store.accounts,
                categoryRepository = store.categories,
                personRepository = store.people,
                tripRepository = store.trips,
                tagRepository = store.tags,
                splitRepository = store.splits,
                ioDispatcher = dispatcher,
                templateRepository = store.templates,
            )
            movements.onAddClicked(tripId = null, accountId = "joint")
            advanceUntilIdle()
            movements.editor.onFormChanged(
                movements.editor.form.value!!.copy(
                    type = MovementType.INCOME,
                    amount = "100",
                    date = "2026-01-01",
                    name = "Nòmina",
                    isRecurring = true,
                    recurringFrequency = RecurrenceFrequency.MONTHLY,
                ),
            )
            movements.editor.onSharedToggled(true)
            movements.editor.onSplitEditorChanged(split40to60(movements.editor.form.value!!.splitEditor!!))
            movements.editor.onSaveClicked()
            advanceUntilIdle()
            val fromMovementForm = store.templates.listActive().single()

            val viewModel = viewModel(store)
            viewModel.onScreenShown()
            advanceUntilIdle()
            viewModel.onAddClicked()
            viewModel.onFormChanged(sharedIncomeForm(viewModel.state.value.form!!))
            viewModel.onSharingSelected(ExpenseKind.SHARED)
            viewModel.onSplitEditorChanged(split40to60(viewModel.state.value.form!!.splitEditor!!))
            viewModel.onSaveClicked()
            advanceUntilIdle()
            val fromTemplateForm = store.templates.listActive().single { it.id != fromMovementForm.id }

            assertTrue(fromMovementForm.splitConfig != null)
            assertEquals(fromMovementForm.splitConfig, fromTemplateForm.splitConfig)
        }
    }

    // The template write boundary holds the same rule as a movement's: only an income into a
    // shared account is allocated between members.
    @Test
    fun anAllocatedIncomeTemplateIsRefusedOnAPersonalAccount() = runTest(dispatcher) {
        freshStore().use { store ->
            store.people.create(personDraft("laura"), createdAt = NOW)
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                store.templates.create(
                    monthlyTemplateDraft("salary", nextDueDate = "2026-02-01").copy(
                        type = MovementType.INCOME,
                        amountCents = 10_000,
                        splitConfig = incomeAllocation40to60(),
                    ),
                    createdAt = NOW,
                )
            }
            assertTrue(store.templates.listActive().isEmpty())
        }
    }

    @Test
    fun aRecurringExpenseOnAPersonalAccountCanBeSharedOrBeWhollySomeoneElses() = runTest(dispatcher) {
        freshStore().use { store ->
            store.people.create(personDraft("laura"), createdAt = NOW)
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            val viewModel = viewModel(store, today = LocalDate.parse("2026-02-01"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            // Shared with Laura, 40/60.
            viewModel.onAddClicked()
            viewModel.onFormChanged(expenseForm(viewModel.state.value.form!!, name = "Netflix"))
            assertEquals(ExpenseKind.PERSONAL, viewModel.state.value.form!!.sharing)
            viewModel.onSharingSelected(ExpenseKind.SHARED)
            val editor = viewModel.state.value.form!!.splitEditor!!.withPersonToggled("laura")
            viewModel.onSplitEditorChanged(split40to60(editor))
            viewModel.onSaveClicked()
            advanceUntilIdle()
            val shared = store.templates.listActive().single { it.name == "Netflix" }
            assertEquals(mapOf("user" to 4_000L, "laura" to 6_000L), shared.splitConfig!!.lines.associate { it.party to it.owedAmountCents })

            // Wholly Laura's, paid by the owner.
            viewModel.onAddClicked()
            viewModel.onFormChanged(expenseForm(viewModel.state.value.form!!, name = "Gimnàs Laura"))
            viewModel.onSharingSelected(ExpenseKind.FOR_OTHER)
            viewModel.onSharingPersonSelected("laura")
            viewModel.onSaveClicked()
            advanceUntilIdle()
            val forLaura = store.templates.listActive().single { it.name == "Gimnàs Laura" }
            assertEquals(mapOf("user" to 0L, "laura" to 10_000L), forLaura.splitConfig!!.lines.associate { it.party to it.owedAmountCents })

            // Editing it back to the owner's own drops the split.
            viewModel.onEditClicked(forLaura)
            assertEquals(ExpenseKind.FOR_OTHER, viewModel.state.value.form!!.sharing)
            viewModel.onSharingSelected(ExpenseKind.PERSONAL)
            viewModel.onSaveClicked()
            advanceUntilIdle()
            assertNull(store.templates.getActive(forLaura.id)!!.splitConfig)
        }
    }

    private fun expenseForm(form: TemplateFormState, name: String) = form.copy(
        type = MovementType.EXPENSE,
        amount = "100",
        accountId = "checking",
        name = name,
        frequency = RecurrenceFrequency.MONTHLY,
        dayOfMonth = "1",
        nextDueDate = "2026-02-01",
    )

    /** A template form for a new 100 EUR monthly income into the shared account "joint" with laura. */
    private fun kotlinx.coroutines.test.TestScope.sharedIncomeTemplateViewModel(store: TestStore): RecurringViewModel {
        store.people.create(personDraft("laura"), createdAt = NOW)
        store.accounts.create(sharedAccountDraft("joint", "laura"), createdAt = NOW)
        val viewModel = viewModel(store, today = LocalDate.parse("2026-02-01"))
        viewModel.onScreenShown()
        advanceUntilIdle()
        viewModel.onAddClicked()
        viewModel.onFormChanged(sharedIncomeForm(viewModel.state.value.form!!))
        return viewModel
    }

    private fun kotlinx.coroutines.test.TestScope.confirmFirstOccurrence(viewModel: RecurringViewModel) {
        viewModel.onConfirmClicked(viewModel.state.value.duePrompts.single())
        viewModel.onConfirmSaveClicked()
        advanceUntilIdle()
    }

    private fun split40to60(editor: SplitEditorState): SplitEditorState =
        editor.withMethod(SplitEntryMethod.PERCENTAGE)
            .withPercentage(USER_PARTICIPANT_ID, "40")
            .withPercentage("laura", "60")

    private fun sharedIncomeForm(form: TemplateFormState) = form.copy(
        type = MovementType.INCOME,
        amount = "100",
        accountId = "joint",
        name = "Nòmina",
        frequency = RecurrenceFrequency.MONTHLY,
        dayOfMonth = "1",
        nextDueDate = "2026-02-01",
    )

    private fun personDraft(id: String) =
        PersonDraft(id = id, name = id.replaceFirstChar { it.uppercase() }, avatar = null, color = null, notes = null)

    private fun incomeAllocation40to60() = TemplateSplitConfig(
        entryMethod = "exact",
        payer = "user",
        lines = listOf(
            TemplateSplitConfigLine(party = "user", owedAmountCents = 4_000),
            TemplateSplitConfigLine(party = "laura", owedAmountCents = 6_000),
        ),
    )

    // Regression: a stored split with an unknown entry method was previewed with shares although
    // the confirmed occurrence is saved with no split. Preview and save now read the same split.
    @Test
    fun `a split an occurrence cannot carry is not previewed either`() {
        val config = incomeAllocation40to60().copy(entryMethod = "unknown")
        assertNull(config.occurrenceSplit(10_000))
        assertTrue(config.previewShares(10_000, emptyList()).isEmpty())
    }

    // Regression: a recurring confirmation wrote a movement but only this view model reloaded, so
    // a mounted ledger or page kept showing pre-write figures. A committed write advances the one
    // shared revision exactly once, and consumers reloading on it never advance it themselves.
    @Test
    fun confirmingAnOccurrenceAdvancesTheSharedRevisionOnceAndTheLedgerShowsIt() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2026-01-01"), createdAt = NOW)
            val revision = FinancialDataRevision()
            val ledger = movementsViewModel(store, revision)
            ledger.onScreenShown()
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"), revision = revision)
            viewModel.onScreenShown()
            advanceUntilIdle()
            assertTrue(ledger.state.value.movements.isEmpty())

            viewModel.onConfirmClicked(viewModel.state.value.duePrompts.single())
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()

            assertEquals(1L, revision.value.value)
            assertEquals(listOf("rent"), ledger.state.value.movements.map { it.templateId })
            // Reloading is a read: shown again, neither consumer moves the revision.
            ledger.onScreenShown()
            viewModel.onScreenShown()
            advanceUntilIdle()
            assertEquals(1L, revision.value.value)
        }
    }

    // A template-only write changes projections without any movement, so it advances it too.
    @Test
    fun pausingATemplateAdvancesTheSharedRevision() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2026-02-01"), createdAt = NOW)
            val revision = FinancialDataRevision()
            val viewModel = viewModel(store, revision = revision)
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onPauseClicked(viewModel.state.value.templates.single())
            advanceUntilIdle()

            assertEquals(TemplateStatus.PAUSED, store.templates.getActive("rent")!!.status)
            assertEquals(1L, revision.value.value)
        }
    }

    @Test
    fun aFailedWriteDoesNotAdvanceTheSharedRevision() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(customDailyTemplateDraft("ancient", nextDueDate = "1900-01-01"), createdAt = NOW)
            val revision = FinancialDataRevision()
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"), revision = revision)
            val template = store.templates.getActive("ancient")!!

            viewModel.onSkipAllClicked(DuePrompt(template = template, dueDate = template.nextDueDate, pendingCount = 1))
            advanceUntilIdle()

            assertTrue(viewModel.state.value.errorMessage != null)
            assertEquals(0L, revision.value.value)
        }
    }

    private fun movementsViewModel(store: TestStore, revision: FinancialDataRevision) = MovementsViewModel(
        movementRepository = store.movements,
        accountRepository = store.accounts,
        categoryRepository = store.categories,
        personRepository = store.people,
        tripRepository = store.trips,
        tagRepository = store.tags,
        splitRepository = store.splits,
        ioDispatcher = dispatcher,
        templateRepository = store.templates,
        financialDataRevision = revision,
    )

    @Test
    fun createMonthlyTemplateViaFormSavesAndLists() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            val viewModel = viewModel(store)
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onAddClicked()
            viewModel.onFormChanged(
                viewModel.state.value.form!!.copy(
                    type = MovementType.EXPENSE,
                    amount = "80",
                    accountId = "checking",
                    name = "Lloguer",
                    payee = "Propietat",
                    frequency = RecurrenceFrequency.MONTHLY,
                    dayOfMonth = "1",
                    nextDueDate = "2026-02-01",
                    dateFlex = "2",
                ),
            )
            viewModel.onSaveClicked()
            advanceUntilIdle()

            assertNull(viewModel.state.value.form)
            val template = viewModel.state.value.templates.single()
            assertEquals(8_000L, template.amountCents)
            assertEquals("Propietat", template.payee)
            assertEquals(2L, template.dateFlexDays)
            assertEquals(RecurrenceFrequency.MONTHLY, template.frequency)
            assertEquals(1L, template.dayOfMonth)
            assertEquals(TemplateStatus.ACTIVE, template.status)
        }
    }

    @Test
    fun customFrequencyWithoutIntervalShowsError() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            val viewModel = viewModel(store)
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onAddClicked()
            viewModel.onFormChanged(
                viewModel.state.value.form!!.copy(
                    amount = "10",
                    accountId = "checking",
                    frequency = RecurrenceFrequency.CUSTOM,
                    intervalCount = "",
                    nextDueDate = "2026-02-01",
                ),
            )
            viewModel.onSaveClicked()
            advanceUntilIdle()

            assertEquals(
                Res.string.template_validation_interval_required,
                viewModel.state.value.form!!.errorRes,
            )
            assertEquals(TemplateFormField.SCHEDULE, viewModel.state.value.form!!.errorField)
            assertTrue(store.templates.listActive().isEmpty())
        }
    }

    @Test
    fun anInvalidMarginShowsAnError() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            val viewModel = viewModel(store)
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onAddClicked()
            viewModel.onFormChanged(
                viewModel.state.value.form!!.copy(
                    amount = "10",
                    dateFlex = "oops",
                    accountId = "checking",
                    dayOfMonth = "1",
                    nextDueDate = "2026-02-01",
                ),
            )
            viewModel.onSaveClicked()
            advanceUntilIdle()

            assertEquals(
                Res.string.template_validation_date_flex_invalid,
                viewModel.state.value.form!!.errorRes,
            )
            assertEquals(TemplateFormField.DATE_FLEX, viewModel.state.value.form!!.errorField)
            assertTrue(store.templates.listActive().isEmpty())
        }
    }

    @Test
    fun pauseEndAndResumeChangeStatus() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            val viewModel = viewModel(store)
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onAddClicked()
            viewModel.onFormChanged(
                viewModel.state.value.form!!.copy(
                    amount = "80",
                    accountId = "checking",
                    frequency = RecurrenceFrequency.MONTHLY,
                    dayOfMonth = "1",
                    nextDueDate = "2026-02-01",
                ),
            )
            viewModel.onSaveClicked()
            advanceUntilIdle()

            val template = viewModel.state.value.templates.single()
            viewModel.onPauseClicked(template)
            advanceUntilIdle()
            assertEquals(TemplateStatus.PAUSED, viewModel.state.value.templates.single().status)

            viewModel.onResumeClicked(viewModel.state.value.templates.single())
            advanceUntilIdle()
            assertEquals(TemplateStatus.ACTIVE, viewModel.state.value.templates.single().status)

            viewModel.onEndClicked(viewModel.state.value.templates.single())
            viewModel.onEndConfirmed()
            advanceUntilIdle()
            assertEquals(TemplateStatus.ENDED, viewModel.state.value.templates.single().status)
        }
    }

    // Regression: deleting a template used to only archive the `templates` row, leaving its
    // movements permanently linked (`template_id` unchanged) -- they kept showing the recurring
    // badge forever and stayed excluded from `RecurringPatternDetector` (which only considers
    // `templateId == null`), orphaned from both systems with no way back.
    @Test
    fun `deleting a template unlinks its movements and undo restores the exact links`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2026-02-01"), createdAt = NOW)
            monthlyMovementDates("2026-01-01", months = 3).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "rent-$i", date = date, amountCents = 8_000, name = "Lloguer").copy(templateId = "rent"),
                    createdAt = NOW,
                )
            }
            val viewModel = viewModel(store)
            val template = store.templates.listActive().single()
            var undo: (suspend () -> Boolean)? = null

            viewModel.onDeleteClicked(template)
            viewModel.onDeleteConfirmed { undo = it }
            advanceUntilIdle()

            assertNull(store.templates.getActive("rent"))
            val linkedMovements = store.movements.listActive().filter { it.name == "Lloguer" }
            assertEquals(3, linkedMovements.size)
            assertTrue(linkedMovements.all { it.templateId == null })

            assertTrue(requireNotNull(undo).invoke())
            advanceUntilIdle()

            assertEquals(TemplateStatus.ACTIVE, store.templates.getActive("rent")!!.status)
            assertTrue(
                store.movements.listActive()
                    .filter { it.name == "Lloguer" }
                    .all { it.templateId == "rent" },
            )
        }
    }

    @Test
    fun `dismissing the delete confirmation leaves the template and its links untouched`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2026-02-01"), createdAt = NOW)
            store.movements.create(
                movementDraft(id = "rent-0", date = "2026-01-01", amountCents = 8_000, name = "Lloguer").copy(templateId = "rent"),
                createdAt = NOW,
            )
            val viewModel = viewModel(store)
            val template = store.templates.listActive().single()

            viewModel.onDeleteClicked(template)
            viewModel.onDeleteDismissed()
            advanceUntilIdle()

            assertEquals(TemplateStatus.ACTIVE, store.templates.getActive("rent")!!.status)
            assertEquals("rent", store.movements.getActive("rent-0")!!.templateId)
        }
    }

    @Test
    fun `ending a template does not unlink its movements`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2026-02-01"), createdAt = NOW)
            store.movements.create(
                movementDraft(id = "rent-0", date = "2026-01-01", amountCents = 8_000, name = "Lloguer").copy(templateId = "rent"),
                createdAt = NOW,
            )
            val viewModel = viewModel(store)
            val template = store.templates.listActive().single()

            viewModel.onEndClicked(template)
            viewModel.onEndConfirmed()
            advanceUntilIdle()

            assertEquals(TemplateStatus.ENDED, store.templates.getActive("rent")!!.status)
            assertEquals("rent", store.movements.getActive("rent-0")!!.templateId)
        }
    }

    @Test
    fun theMonthCountsWhatRecurringMoneyIsStillDue() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2026-01-01"), createdAt = NOW)
            store.templates.create(
                monthlyTemplateDraft("salary", nextDueDate = "2026-01-01")
                    .copy(type = MovementType.INCOME, amountCents = 200_000, name = "Nòmina"),
                createdAt = NOW,
            )
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            val month = viewModel.state.value.month!!
            assertEquals(8_000L, month.dueExpenseCents)
            assertEquals(200_000L, month.dueIncomeCents)
            assertEquals(0L, month.paidExpenseCents)
            assertEquals(0L, month.receivedIncomeCents)
        }
    }

    @Test
    fun anApproximateItemIsExpectedFromTheStartOfItsMarginAtItsRecentAverage() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(
                monthlyTemplateDraft("bill", nextDueDate = "2026-01-25")
                    .copy(dayOfMonth = 25, amountIsVariable = true, amountCents = 5_000, dateFlexDays = 3),
                createdAt = NOW,
            )
            // Only the last three occurrences count towards the estimate.
            listOf("2025-09-25" to 9_000L, "2025-10-25" to 1_000L, "2025-11-25" to 2_000L, "2025-12-25" to 3_000L)
                .forEachIndexed { index, (date, cents) ->
                    store.movements.create(movementDraft("bill-$index", date, cents, "Llum").copy(templateId = "bill"), createdAt = NOW)
                }

            val early = viewModel(store, today = LocalDate.parse("2026-01-21"))
            early.onScreenShown()
            advanceUntilIdle()
            assertTrue(early.state.value.duePrompts.isEmpty())

            val inWindow = viewModel(store, today = LocalDate.parse("2026-01-22"))
            inWindow.onScreenShown()
            advanceUntilIdle()
            inWindow.onConfirmClicked(inWindow.state.value.duePrompts.single())
            assertEquals("20,00", inWindow.state.value.confirmPrompt!!.amount)
        }
    }

    @Test
    fun anOccurrenceAlreadyRecordedByHandIsLinkedFromItsReminder() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2026-01-01"), createdAt = NOW)
            store.movements.create(movementDraft("paid", "2026-01-02", 8_000L, "Lloguer gener"), createdAt = NOW)
            store.movements.create(movementDraft("old", "2025-11-02", 8_000L, "Lloguer novembre"), createdAt = NOW)
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onAlreadyRecordedClicked(viewModel.state.value.duePrompts.single())
            advanceUntilIdle()
            val candidates = viewModel.state.value.linkPicker!!.candidates
            assertEquals(listOf("paid"), candidates.map { it.id }) // the one near its date only

            viewModel.onRecordedMovementPicked(candidates.single())
            advanceUntilIdle()

            assertEquals("rent", store.movements.listActive().single { it.id == "paid" }.templateId)
            assertEquals("2026-02-01", store.templates.getActive("rent")!!.nextDueDate)
            assertTrue(viewModel.state.value.duePrompts.isEmpty())
        }
    }

    @Test
    fun confirmingAtANewPriceUpdatesTheItemOnlyWhenAsked() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2025-12-01"), createdAt = NOW)
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            // December at a new price, left as it was.
            viewModel.onConfirmClicked(viewModel.state.value.duePrompts.single())
            viewModel.onConfirmFormChanged(viewModel.state.value.confirmPrompt!!.copy(amount = "82"))
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()
            assertEquals(8_000L, store.templates.getActive("rent")!!.amountCents)

            // January at the new price, asked to update it.
            viewModel.onConfirmClicked(viewModel.state.value.duePrompts.single())
            viewModel.onConfirmFormChanged(viewModel.state.value.confirmPrompt!!.copy(amount = "82", updateAmount = true))
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()
            assertEquals(8_200L, store.templates.getActive("rent")!!.amountCents)
        }
    }

    @Test
    fun pastPaymentsOfAnyAmountCanBeLinkedAtOnceAndTheItemMovesOnPastThem() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(
                monthlyTemplateDraft("salary", nextDueDate = "2026-02-25").copy(type = MovementType.INCOME, dayOfMonth = 25, amountCents = 100_000),
                createdAt = NOW,
            )
            // A full-time salary from February, twice what the item expects, and an unrelated income.
            listOf("2026-02-25", "2026-03-25", "2026-04-27").forEachIndexed { index, date ->
                store.movements.create(movementDraft("pay-$index", date, 200_000L, "Nòmina").copy(type = MovementType.INCOME), createdAt = NOW)
            }
            store.movements.create(movementDraft("gift", "2026-03-10", 5_000L, "Regal").copy(type = MovementType.INCOME), createdAt = NOW)
            val viewModel = viewModel(store, today = LocalDate.parse("2026-05-01"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onLinkPaymentsClicked(viewModel.state.value.templates.single())
            advanceUntilIdle()
            val candidates = viewModel.state.value.bulkLink!!.candidates
            assertEquals(listOf("pay-2", "pay-1", "pay-0"), candidates.map { it.id }) // the gift is off the rhythm

            // Mark all ticks one per month: here, all three.
            viewModel.onLinkPaymentsMarkAllClicked()
            assertEquals(setOf("pay-0", "pay-1", "pay-2"), viewModel.state.value.bulkLink!!.selectedIds)
            viewModel.onLinkPaymentsConfirmed()
            advanceUntilIdle()

            assertTrue(store.movements.listActive().filter { it.id.startsWith("pay-") }.all { it.templateId == "salary" })
            assertEquals("2026-05-25", store.templates.getActive("salary")!!.nextDueDate)
            assertTrue(viewModel.state.value.duePrompts.isEmpty())
        }
    }

    @Test
    fun markAllTakesOnePaymentPerMonthAndSkipsMonthsAlreadyLinked() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(
                monthlyTemplateDraft("salary", nextDueDate = "2026-02-25").copy(type = MovementType.INCOME, dayOfMonth = 25),
                createdAt = NOW,
            )
            // January is already linked, so a second January payment is left out; February was
            // recorded twice and only the one nearer the 25th counts; March's came a day early.
            store.movements.create(
                movementDraft("jan", "2026-01-25", 8_000L, "Nòmina").copy(type = MovementType.INCOME, templateId = "salary"),
                createdAt = NOW,
            )
            store.movements.create(movementDraft("jan-again", "2026-01-26", 8_000L, "Nòmina").copy(type = MovementType.INCOME), createdAt = NOW)
            store.movements.create(movementDraft("feb", "2026-02-25", 8_000L, "Nòmina").copy(type = MovementType.INCOME), createdAt = NOW)
            store.movements.create(movementDraft("feb-late", "2026-02-27", 8_000L, "Nòmina").copy(type = MovementType.INCOME), createdAt = NOW)
            store.movements.create(movementDraft("mar", "2026-03-24", 8_000L, "Nòmina").copy(type = MovementType.INCOME), createdAt = NOW)
            val viewModel = viewModel(store, today = LocalDate.parse("2026-04-01"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onLinkPaymentsClicked(viewModel.state.value.templates.single())
            advanceUntilIdle()
            viewModel.onLinkPaymentsMarkAllClicked()

            assertEquals(setOf("feb", "mar"), viewModel.state.value.bulkLink!!.selectedIds)
            viewModel.onLinkPaymentsMarkAllClicked() // and again clears them
            assertTrue(viewModel.state.value.bulkLink!!.selectedIds.isEmpty())
        }
    }

    @Test
    fun confirmingDuePromptCreatesLinkedMovementAndAdvancesCursor() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.trips.create(
                TripDraft("trip", "Viatge", TripType.TRIP, TripStatus.ACTIVE, null, null, null, null, null, "checking"),
                createdAt = NOW,
            )
            store.tags.create(TagDraft("tag", "Platja", null, null, "trip"), createdAt = NOW)
            store.templates.create(
                monthlyTemplateDraft("rent", nextDueDate = "2026-01-01").copy(tripId = "trip", tagId = "tag"),
                createdAt = NOW,
            )
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            val prompt = viewModel.state.value.duePrompts.single()
            assertEquals("2026-01-01", prompt.dueDate)

            viewModel.onConfirmClicked(prompt)
            assertEquals("80,00", viewModel.state.value.confirmPrompt!!.amount)
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()

            val movement = store.movements.listActive().single()
            assertEquals(8_000L, movement.amountCents)
            assertEquals("2026-01-01", movement.date)
            assertEquals("trip", movement.tripId)
            assertEquals("tag", movement.tagId)
            assertEquals(listOf(movement), store.movements.listActiveForTrip("trip"))
            assertEquals(listOf(movement), store.movements.listActiveForTag("tag"))
            assertEquals("2026-02-01", store.templates.getActive("rent")!!.nextDueDate)
            assertTrue(viewModel.state.value.duePrompts.isEmpty())
            assertEquals(8_000L, viewModel.state.value.month!!.paidExpenseCents)
            assertEquals(0L, viewModel.state.value.month!!.dueExpenseCents)
            assertEquals(TemplateMonthPaymentState.PAID, viewModel.state.value.monthlyPaymentStates["rent"])
            assertEquals(1L, viewModel.state.value.occurrenceCounts["rent"])
        }
    }

    // End-to-end regression for the reported bug: confirming a due occurrence of a shared
    // recurring template must carry the split forward (occurrenceSplit), not
    // silently create a plain expense. This exercises the read/carry-forward side against a
    // template whose split_config is actually populated, as createQuickTemplate now does.
    @Test
    fun confirmingDuePromptOnASharedTemplateCarriesTheSplitForward() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.people.create(
                PersonDraft(id = "laura", name = "Laura", avatar = null, color = null, notes = null),
                createdAt = NOW,
            )
            store.templates.create(
                monthlyTemplateDraft("dinner", nextDueDate = "2026-01-01").copy(
                    amountCents = 1_000,
                    splitConfig = TemplateSplitConfig(
                        entryMethod = "equal",
                        payer = "user",
                        lines = listOf(
                            TemplateSplitConfigLine(party = "user", owedAmountCents = 500),
                            TemplateSplitConfigLine(party = "laura", owedAmountCents = 500),
                        ),
                    ),
                ),
                createdAt = NOW,
            )
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            assertEquals(500L, viewModel.state.value.month!!.dueExpenseCents) // the owner's share

            val prompt = viewModel.state.value.duePrompts.single()
            viewModel.onConfirmClicked(prompt)
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()

            val movement = store.movements.listActive().single()
            assertTrue("confirmed occurrence must be shared, not a plain expense", movement.isShared)
            assertEquals(500L, store.people.getActive("laura")!!.balanceCents)
            assertEquals(500L, viewModel.state.value.month!!.paidExpenseCents)
        }
    }

    // Regression: the occurrence split used to drop the split entirely (KeepExisting -> plain personal
    // expense) whenever the confirmed amount didn't exactly equal the stored split_config sum --
    // which is the common case for a variable-amount template or one whose amount was edited since
    // the split was set. It must now rescale the split's line weights to the confirmed amount
    // (SplitCalculator.rescale) instead of silently losing the share.
    @Test
    fun confirmingADuePromptWithAnEditedAmountRescalesTheSplitInsteadOfDroppingIt() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.people.create(
                PersonDraft(id = "laura", name = "Laura", avatar = null, color = null, notes = null),
                createdAt = NOW,
            )
            store.templates.create(
                monthlyTemplateDraft("dinner", nextDueDate = "2026-01-01").copy(
                    amountCents = 1_000,
                    splitConfig = TemplateSplitConfig(
                        entryMethod = "equal",
                        payer = "user",
                        lines = listOf(
                            TemplateSplitConfigLine(party = "user", owedAmountCents = 500),
                            TemplateSplitConfigLine(party = "laura", owedAmountCents = 500),
                        ),
                    ),
                ),
                createdAt = NOW,
            )
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            val prompt = viewModel.state.value.duePrompts.single()
            viewModel.onConfirmClicked(prompt)
            viewModel.onConfirmFormChanged(viewModel.state.value.confirmPrompt!!.copy(amount = "12"))
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()

            val movement = store.movements.listActive().single()
            assertTrue("edited-amount occurrence must still be shared, not dropped to personal", movement.isShared)
            assertEquals(12_00L, movement.amountCents)
            assertEquals(600L, store.people.getActive("laura")!!.balanceCents)
        }
    }

    // Regression: an income allocated between the members of a shared account must be confirmed
    // with the same allocation its template holds, not as an income wholly the owner's.
    @Test
    fun confirmingAnAllocatedRecurringIncomeKeepsItsAllocation() = runTest(dispatcher) {
        freshStore().use { store ->
            store.people.create(
                PersonDraft(id = "laura", name = "Laura", avatar = null, color = null, notes = null),
                createdAt = NOW,
            )
            store.accounts.create(sharedAccountDraft("joint", "laura"), createdAt = NOW)
            store.templates.create(
                monthlyTemplateDraft("salary", nextDueDate = "2026-01-01").copy(
                    type = MovementType.INCOME,
                    accountId = "joint",
                    amountCents = 10_000,
                    splitConfig = TemplateSplitConfig(
                        entryMethod = "exact",
                        payer = "user",
                        lines = listOf(
                            TemplateSplitConfigLine(party = "user", owedAmountCents = 4_000),
                            TemplateSplitConfigLine(party = "laura", owedAmountCents = 6_000),
                        ),
                    ),
                ),
                createdAt = NOW,
            )
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            val prompt = viewModel.state.value.duePrompts.single()
            viewModel.onConfirmClicked(prompt)
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()

            val income = store.movements.listActive().single()
            assertEquals(MovementType.INCOME, income.type)
            assertEquals(10_000L, income.amountCents)
            assertTrue("confirmed income must keep its allocation", income.isShared)
            assertEquals(4_000L, income.userShareCents)
            val split = store.splits.getForMovement(income.id)!!
            assertEquals(
                listOf(4_000L, 6_000L),
                listOf(
                    split.lines.single { it.participantKind == SplitParticipantKind.USER }.owedAmountCents,
                    split.lines.single { it.personId == "laura" }.owedAmountCents,
                ),
            )
            // v_actual_income counts only the owner's line, and an allocated income owes no one.
            val totals = store.analysis.periodTotals(fromDate = "2026-01-01", toDate = "2026-01-02")
            assertEquals(4_000L, totals.actualIncomeCents)
            assertEquals(0L, store.people.getActive("laura")!!.balanceCents)
        }
    }

    // Regression: a second tap on the confirm action before the first write finished recorded the
    // occurrence twice and advanced the template twice.
    @Test
    fun confirmingTheSameDuePromptTwiceRecordsOneOccurrence() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2026-01-01"), createdAt = NOW)
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onConfirmClicked(viewModel.state.value.duePrompts.single())
            viewModel.onConfirmSaveClicked()
            assertTrue(viewModel.state.value.confirmPrompt!!.isSaving)
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()

            assertEquals(1, store.movements.listActive().size)
            assertEquals("2026-02-01", store.templates.getActive("rent")!!.nextDueDate)
            assertNull(viewModel.state.value.confirmPrompt)
        }
    }

    // Regression: unlike the pattern-detection confirm
    // path (toTemplateDraft(existing), above), the manual Edit-template form has no split_config
    // field of its own -- onSaveClicked used to always pass splitConfig = null, and
    // TemplateRepository.update is a full-row overwrite, so saving an unrelated edit (e.g. the
    // name) through "Més > Recurrents > Edit" silently wiped a shared template's split forever.
    @Test
    fun editingATemplateWithAnExistingSplitConfigPreservesIt() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.people.create(
                PersonDraft(id = "laura", name = "Laura", avatar = null, color = null, notes = null),
                createdAt = NOW,
            )
            val splitConfig = TemplateSplitConfig(
                entryMethod = "equal",
                payer = "user",
                lines = listOf(
                    TemplateSplitConfigLine(party = "user", owedAmountCents = 500),
                    TemplateSplitConfigLine(party = "laura", owedAmountCents = 500),
                ),
            )
            store.templates.create(
                monthlyTemplateDraft("dinner", nextDueDate = "2026-02-01").copy(
                    amountCents = 1_000,
                    splitConfig = splitConfig,
                ),
                createdAt = NOW,
            )
            val viewModel = viewModel(store)
            viewModel.onScreenShown()
            advanceUntilIdle()

            val template = viewModel.state.value.templates.single()
            viewModel.onEditClicked(template)
            viewModel.onFormChanged(
                viewModel.state.value.form!!.copy(name = "Sopar amb Laura"),
            )
            viewModel.onSaveClicked()
            advanceUntilIdle()

            assertNull(viewModel.state.value.form)
            val updated = store.templates.getActive("dinner")!!
            assertEquals("Sopar amb Laura", updated.name)
            assertEquals(splitConfig, updated.splitConfig)
        }
    }

    @Test
    fun undoSkipCannotRewindALaterPayment() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), NOW)
            store.templates.create(monthlyTemplateDraft("rent", "2026-01-01"), NOW)
            val revision = FinancialDataRevision()
            val vm = viewModel(store, today = LocalDate.parse("2026-02-10"), revision = revision)
            vm.onScreenShown()
            advanceUntilIdle()
            var undo: (suspend () -> Boolean)? = null
            vm.onSkipClicked(vm.state.value.duePrompts.single()) { undo = it }
            advanceUntilIdle()
            vm.onConfirmClicked(vm.state.value.duePrompts.single())
            vm.onConfirmSaveClicked()
            advanceUntilIdle()

            val beforeUndo = revision.value.value
            revision.applyUndo(requireNotNull(undo))
            advanceUntilIdle()
            assertEquals("2026-03-01", store.templates.getActive("rent")!!.nextDueDate)
            assertEquals("2026-02-01", store.movements.listActive().single().date)
            assertEquals(beforeUndo, revision.value.value)
        }
    }

    @Test
    fun sameTemplateReloadDiscardsOldHistoryAndRecountsArchivedPayments() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), NOW)
            val weekly = monthlyTemplateDraft("gym", "2026-01-12").copy(
                frequency = RecurrenceFrequency.WEEKLY, dayOfMonth = null, weekday = 0,
            )
            store.templates.create(weekly, NOW)
            store.movements.create(movementDraft("paid", "2026-01-05", 8000, "Gym").copy(templateId = "gym"), NOW)
            val queue = ArrayDeque<Runnable>()
            val io = java.util.concurrent.Executor { queue.addLast(it) }.asCoroutineDispatcher()
            val vm = viewModel(store, ioDispatcher = io)
            vm.onScreenShown()
            advanceUntilIdle()
            queue.removeFirst().run()
            advanceUntilIdle()
            assertEquals(TemplateMonthPaymentState.PARTIALLY_PAID, vm.state.value.monthlyPaymentStates["gym"])

            vm.onDetailOpened("gym")
            advanceUntilIdle()
            queue.removeFirst().run() // Old result is waiting for the UI thread.
            store.movements.archive("paid", NOW)
            vm.onScreenShown()
            advanceUntilIdle()
            assertTrue(requireNotNull(vm.state.value.historyDetail).isLoading)
            while (queue.isNotEmpty()) queue.removeFirst().run()
            advanceUntilIdle()
            assertTrue(requireNotNull(vm.state.value.historyDetail).movements.isEmpty())
            assertEquals(TemplateMonthPaymentState.PENDING, vm.state.value.monthlyPaymentStates["gym"])
        }
    }

    @Test
    fun skippingDuePromptAdvancesCursorWithoutMovement() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2026-01-01"), createdAt = NOW)
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onSkipClicked(viewModel.state.value.duePrompts.single())
            advanceUntilIdle()

            assertTrue(store.movements.listActive().isEmpty())
            assertEquals("2026-02-01", store.templates.getActive("rent")!!.nextDueDate)
            assertTrue(viewModel.state.value.duePrompts.isEmpty())
        }
    }

    // Regression for spec-guardian's F3 follow-up: RecurringAdvancer.advance's occurrence ceiling
    // must never throw on the caller's (UI) thread. onSkipAllClicked used to evaluate
    // advancedToToday(...) eagerly as an argument before entering the ioDispatcher/runCatching
    // block. In practice `toDuePrompts` already runCatching-guards the *listing* computation, so
    // the DuePrompt is built directly here (bypassing that list) to exercise onSkipAllClicked's
    // own advance() call in isolation, the way a `today()` value that moved on between listing
    // and tapping (e.g. crossing midnight) would in production.
    @Test
    fun skippingAllOnADecadesStaleTemplateSurfacesErrorInsteadOfCrashing() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(
                customDailyTemplateDraft("ancient", nextDueDate = "1900-01-01"),
                createdAt = NOW,
            )
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-15"))
            val template = store.templates.getActive("ancient")!!
            val prompt = DuePrompt(template = template, dueDate = template.nextDueDate, pendingCount = 1)

            // Must not throw synchronously here (the bug: advancedToToday() used to run on this
            // thread, outside any try/catch, before the ceiling's require() could be caught).
            viewModel.onSkipAllClicked(prompt)
            advanceUntilIdle()

            assertTrue(viewModel.state.value.errorMessage?.isNotBlank() == true)
            // Cursor must be unchanged: the failed advance must not silently no-op or partially apply.
            assertEquals("1900-01-01", store.templates.getActive("ancient")!!.nextDueDate)
        }
    }

    // A template changed elsewhere (another device, another screen) makes confirm and skip refuse
    // the stale snapshot; the screen reloads, so trying again works on what is stored now.
    @Test
    fun aConfirmOrSkipRefusedAsStaleReloadsSoTheRetryWorks() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", nextDueDate = "2026-01-01"), createdAt = NOW)
            val viewModel = viewModel(store, today = LocalDate.parse("2026-01-10"))
            viewModel.onScreenShown()
            advanceUntilIdle()

            store.templates.updateAmount("rent", 70_000, updatedAt = "2026-01-09T10:00:00Z")
            viewModel.onConfirmClicked(viewModel.state.value.duePrompts.single())
            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.confirmPrompt?.errorMessage != null)
            assertEquals("2026-01-01", store.templates.getActive("rent")!!.nextDueDate)

            viewModel.onConfirmSaveClicked()
            advanceUntilIdle()
            assertEquals(null, viewModel.state.value.confirmPrompt)
            assertEquals("2026-02-01", store.templates.getActive("rent")!!.nextDueDate)

            store.templates.updateAmount("rent", 71_000, updatedAt = "2026-01-09T11:00:00Z")
            fun nextPrompt() = viewModel.state.value.templates.single().let { DuePrompt(it, it.nextDueDate, pendingCount = 1) }
            viewModel.onSkipClicked(nextPrompt())
            advanceUntilIdle()
            assertTrue(viewModel.state.value.errorMessage != null)
            assertEquals("2026-02-01", store.templates.getActive("rent")!!.nextDueDate)

            viewModel.onSkipClicked(nextPrompt())
            advanceUntilIdle()
            assertEquals("2026-03-01", store.templates.getActive("rent")!!.nextDueDate)
        }
    }

    @Test
    fun `detecting recurring patterns populates the review list from unlinked history`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            monthlyMovementDates("2026-01-05", months = 4).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "netflix-$i", date = date, amountCents = 1200, name = "Netflix"),
                    createdAt = NOW,
                )
            }
            val viewModel = viewModel(store, today = LocalDate.parse("2026-04-10"))

            viewModel.onDetectRecurringClicked()
            advanceUntilIdle()

            val review = viewModel.state.value.detectionReview!!
            assertEquals(1, review.items.size)
            assertEquals("Netflix", review.items.single().candidate.name)
            assertTrue(review.items.single().accepted)
        }
    }

    @Test
    fun `confirming detected candidates only creates templates for the accepted ones`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            monthlyMovementDates("2026-01-05", months = 4).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "netflix-$i", date = date, amountCents = 1200, name = "Netflix"),
                    createdAt = NOW,
                )
            }
            monthlyMovementDates("2026-01-10", months = 4).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "spotify-$i", date = date, amountCents = 999, name = "Spotify"),
                    createdAt = NOW,
                )
            }
            val viewModel = viewModel(store, today = LocalDate.parse("2026-04-15"))
            viewModel.onDetectRecurringClicked()
            advanceUntilIdle()
            assertEquals(2, viewModel.state.value.detectionReview!!.items.size)

            val spotifyIndex = viewModel.state.value.detectionReview!!.items
                .indexOfFirst { it.candidate.name == "Spotify" }
            viewModel.onDetectionItemToggled(spotifyIndex, false)
            viewModel.onDetectionConfirmAllClicked()
            advanceUntilIdle()

            val created = store.templates.listActive()
            assertEquals(1, created.size)
            assertEquals("Netflix", created.single().name)
            assertNull(viewModel.state.value.detectionReview)
        }
    }

    // Regression: `onDetectionConfirmAllClicked` used to wrap the whole accepted-items loop in a
    // single `runCatching`, so one item failing silently abandoned every item after it, and
    // retrying could resubmit an already-succeeded NEW candidate with a fresh UUID -- a duplicate
    // template. A SQL trigger that rejects every insert past the first deterministically forces
    // the second candidate (sorted alphabetically after the first) to fail without needing to
    // predict its generated id.
    @Test
    fun `a failure applying one candidate does not abandon or duplicate the others on retry`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            monthlyMovementDates("2026-01-05", months = 4).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "netflix-$i", date = date, amountCents = 1200, name = "Netflix"),
                    createdAt = NOW,
                )
            }
            monthlyMovementDates("2026-01-10", months = 4).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "spotify-$i", date = date, amountCents = 999, name = "Spotify"),
                    createdAt = NOW,
                )
            }
            val viewModel = viewModel(store, today = LocalDate.parse("2026-04-15"))
            viewModel.onDetectRecurringClicked()
            advanceUntilIdle()
            assertEquals(2, viewModel.state.value.detectionReview!!.items.size)

            // "Netflix" sorts before "Spotify", so it's applied first; this trigger lets the
            // first insert through and rejects every insert after it.
            store.driver.execute(
                null,
                """
                CREATE TRIGGER reject_second_template
                BEFORE INSERT ON templates
                WHEN (SELECT COUNT(*) FROM templates) >= 1
                BEGIN
                    SELECT RAISE(ABORT, 'simulated failure for regression test');
                END;
                """.trimIndent(),
                0,
            )

            viewModel.onDetectionConfirmAllClicked()
            advanceUntilIdle()

            val afterFirstAttempt = store.templates.listActive()
            assertEquals(1, afterFirstAttempt.size)
            assertEquals("Netflix", afterFirstAttempt.single().name)
            val remainingReview = viewModel.state.value.detectionReview
            assertEquals(1, remainingReview?.items?.size)
            assertEquals("Spotify", remainingReview?.items?.single()?.candidate?.name)
            assertTrue(remainingReview?.items?.single()?.accepted == true)
            assertTrue(remainingReview?.errorMessage != null)

            // The blocker is resolved; retrying must only (re)apply the still-pending candidate,
            // never resubmit "Netflix" as a duplicate.
            store.driver.execute(null, "DROP TRIGGER reject_second_template", 0)
            viewModel.onDetectionConfirmAllClicked()
            advanceUntilIdle()

            val afterRetry = store.templates.listActive()
            assertEquals(2, afterRetry.size)
            assertEquals(1, afterRetry.count { it.name == "Netflix" })
            assertEquals(1, afterRetry.count { it.name == "Spotify" })
            assertNull(viewModel.state.value.detectionReview)
        }
    }

    @Test
    fun `confirming a new candidate links its source movements to the created template`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            monthlyMovementDates("2026-01-05", months = 4).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "netflix-$i", date = date, amountCents = 1200, name = "Netflix"),
                    createdAt = NOW,
                )
            }
            val viewModel = viewModel(store, today = LocalDate.parse("2026-04-10"))
            viewModel.onDetectRecurringClicked()
            advanceUntilIdle()
            viewModel.onDetectionConfirmAllClicked()
            advanceUntilIdle()
            val createdTemplateId = store.templates.listActive().single().id

            val netflixMovements = store.movements.listActive().filter { it.name == "Netflix" }
            assertEquals(4, netflixMovements.size)
            assertTrue(netflixMovements.all { it.templateId == createdTemplateId })

            // Re-running detection finds no leftover evidence for the same group -- the source
            // movements are now linked, so they're excluded up front rather than re-proposed as
            // an "Actualitza" candidate forever.
            viewModel.onDetectRecurringClicked()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.detectionReview!!.items.isEmpty())
            assertEquals(1, store.templates.listActive().size)
        }
    }

    // Regression: the pattern detector never carried split info through its NEW-candidate path —
    // RecurringCandidateMovement/DetectedRecurringCandidate had no split field at all, and
    // toTemplateDraft(existing) only ever read existing?.splitConfig (always null for NEW, since
    // there's no existing template to read from). Confirming a detected NEW candidate for a
    // recurring SHARED expense silently created a plain personal template. Fixed by resolving the
    // split from the most recent source movement (the same one the detector already treats as
    // representative for name/payee/lastDate) when applying a NEW candidate.
    @Test
    fun `confirming a new detected candidate for a shared recurring expense carries the split forward`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.people.create(
                PersonDraft(id = "laura", name = "Laura", avatar = null, color = null, notes = null),
                createdAt = NOW,
            )
            monthlyMovementDates("2026-01-05", months = 4).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "dinner-$i", date = date, amountCents = 1_000, name = "Sopar").copy(
                        splitWrite = MovementSplitWrite.Replace(
                            MovementSplitDraft(
                                entryMethod = SplitEntryMethod.EQUAL,
                                lines = listOf(
                                    SplitLineDraft(SplitParticipantKind.USER, personId = null, owedAmountCents = 500),
                                    SplitLineDraft(SplitParticipantKind.PERSON, personId = "laura", owedAmountCents = 500),
                                ),
                            ),
                        ),
                    ),
                    createdAt = NOW,
                )
            }
            val viewModel = viewModel(store, today = LocalDate.parse("2026-04-10"))
            viewModel.onDetectRecurringClicked()
            advanceUntilIdle()
            viewModel.onDetectionConfirmAllClicked()
            advanceUntilIdle()

            val created = store.templates.listActive().single()
            assertEquals(
                TemplateSplitConfig(
                    entryMethod = "equal",
                    payer = "user",
                    lines = listOf(
                        TemplateSplitConfigLine(party = "user", owedAmountCents = 500),
                        TemplateSplitConfigLine(party = "laura", owedAmountCents = 500),
                    ),
                ),
                created.splitConfig,
            )
        }
    }

    // Regression: the detection *review sheet* (before confirming anything) used to show only the
    // candidate's raw group total with no split awareness at all -- DetectedRecurringCandidate is
    // deliberately split-blind (correct layering), but that meant the review row for a shared
    // group looked identical to a personal one, hiding sharing from the user until after they'd
    // already confirmed it. The split preview must now be resolved and attached to the review item
    // itself, before any confirm action.
    @Test
    fun `the detection review sheet resolves a shared candidate's split before confirming`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.people.create(
                PersonDraft(id = "laura", name = "Laura", avatar = null, color = null, notes = null),
                createdAt = NOW,
            )
            monthlyMovementDates("2026-01-05", months = 4).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "dinner-$i", date = date, amountCents = 1_000, name = "Sopar").copy(
                        splitWrite = MovementSplitWrite.Replace(
                            MovementSplitDraft(
                                entryMethod = SplitEntryMethod.EQUAL,
                                lines = listOf(
                                    SplitLineDraft(SplitParticipantKind.USER, personId = null, owedAmountCents = 500),
                                    SplitLineDraft(SplitParticipantKind.PERSON, personId = "laura", owedAmountCents = 500),
                                ),
                            ),
                        ),
                    ),
                    createdAt = NOW,
                )
            }
            val viewModel = viewModel(store, today = LocalDate.parse("2026-04-10"))
            viewModel.onDetectRecurringClicked()
            advanceUntilIdle()

            val item = viewModel.state.value.detectionReview!!.items.single()
            assertEquals(
                TemplateSplitConfig(
                    entryMethod = "equal",
                    payer = "user",
                    lines = listOf(
                        TemplateSplitConfigLine(party = "user", owedAmountCents = 500),
                        TemplateSplitConfigLine(party = "laura", owedAmountCents = 500),
                    ),
                ),
                item.splitConfig,
            )
            // The group's amount (1000) already matches the split's stored sum here, so the
            // user's share is the unscaled stored value.
            assertEquals(500L, item.splitConfig?.userShareCents(item.candidate.amountCents!!))

            // Confirming still applies correctly -- the preview and the actual apply must agree.
            viewModel.onDetectionConfirmAllClicked()
            advanceUntilIdle()
            assertEquals(item.splitConfig, store.templates.listActive().single().splitConfig)
        }
    }

    // Companion to the above: a NEW candidate for a plain (non-shared) recurring expense must still
    // get a null split_config -- guards against the fix above over-eagerly resolving a split that
    // doesn't exist.
    @Test
    fun `confirming a new detected candidate for a plain recurring expense leaves split_config null`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            monthlyMovementDates("2026-01-05", months = 4).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "netflix-$i", date = date, amountCents = 1200, name = "Netflix"),
                    createdAt = NOW,
                )
            }
            val viewModel = viewModel(store, today = LocalDate.parse("2026-04-10"))
            viewModel.onDetectRecurringClicked()
            advanceUntilIdle()
            viewModel.onDetectionConfirmAllClicked()
            advanceUntilIdle()

            assertNull(store.templates.listActive().single().splitConfig)
        }
    }

    // Regression (spec-guardian + simplicity-guardian, independently): TemplateRepository.update
    // is a full-row overwrite. Confirming an "Actualitza" (UPDATE) candidate against a manually
    // configured template must not silently wipe fields the detector doesn't derive.
    @Test
    fun `confirming an update candidate preserves the existing template's untouched fields`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(
                TemplateDraft(
                    id = "existing-tpl",
                    type = MovementType.EXPENSE,
                    amountCents = 1200,
                    accountId = "checking",
                    destAccountId = null,
                    categoryId = null,
                    name = "Netflix",
                    payee = null,
                    notes = "Pla familiar",
                    splitConfig = null,
                    frequency = RecurrenceFrequency.MONTHLY,
                    intervalCount = null,
                    customUnit = null,
                    dayOfMonth = 5,
                    weekday = null,
                    nextDueDate = "2026-05-05",
                    amountIsVariable = false,
                    amountFlexCents = null,
                    dateFlexDays = 3,
                    leadNotificationDays = 2,
                    status = TemplateStatus.ACTIVE,
                ),
                createdAt = NOW,
            )
            monthlyMovementDates("2026-01-05", months = 4).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "netflix-$i", date = date, amountCents = 1200, name = "Netflix"),
                    createdAt = NOW,
                )
            }
            val viewModel = viewModel(store, today = LocalDate.parse("2026-04-10"))

            viewModel.onDetectRecurringClicked()
            advanceUntilIdle()
            val only = viewModel.state.value.detectionReview!!.items.single().candidate
            assertEquals(DetectedTemplateAction.UPDATE, only.action)
            assertEquals("existing-tpl", only.matchedTemplateId)

            viewModel.onDetectionConfirmAllClicked()
            advanceUntilIdle()

            val updated = store.templates.getActive("existing-tpl")!!
            assertEquals("Pla familiar", updated.notes)
            assertEquals(3L, updated.dateFlexDays)
            assertEquals(2L, updated.leadNotificationDays)
            assertTrue(store.movements.listActive().filter { it.name == "Netflix" }.all { it.templateId == "existing-tpl" })
        }
    }

    // Regression: `TemplateRepository.update`'s SQL omitted `status`, so confirming an
    // "Actualitza" candidate against a stale-but-still-ACTIVE template silently left it ACTIVE
    // even though the review row showed "Finalitzat" as the proposed status.
    @Test
    fun `confirming a stale update candidate actually ends the matched template`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(
                TemplateDraft(
                    id = "existing-tpl",
                    type = MovementType.EXPENSE,
                    amountCents = 1500,
                    accountId = "checking",
                    destAccountId = null,
                    categoryId = null,
                    name = "Gimnas antic",
                    payee = null,
                    notes = null,
                    splitConfig = null,
                    frequency = RecurrenceFrequency.MONTHLY,
                    intervalCount = null,
                    customUnit = null,
                    dayOfMonth = 5,
                    weekday = null,
                    nextDueDate = "2025-04-05",
                    amountIsVariable = false,
                    amountFlexCents = null,
                    dateFlexDays = null,
                    leadNotificationDays = null,
                    status = TemplateStatus.ACTIVE,
                ),
                createdAt = NOW,
            )
            monthlyMovementDates("2025-01-05", months = 3).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "old-$i", date = date, amountCents = 1500, name = "Gimnas antic"),
                    createdAt = NOW,
                )
            }
            val viewModel = viewModel(store, today = LocalDate.parse("2026-04-10"))

            viewModel.onDetectRecurringClicked()
            advanceUntilIdle()
            val only = viewModel.state.value.detectionReview!!.items.single().candidate
            assertEquals(DetectedTemplateAction.UPDATE, only.action)
            assertEquals(TemplateStatus.ENDED, only.suggestedStatus)

            viewModel.onDetectionConfirmAllClicked()
            advanceUntilIdle()

            assertEquals(TemplateStatus.ENDED, store.templates.getActive("existing-tpl")!!.status)
        }
    }

    @Test
    fun `a stale detected pattern proposes ended status when confirmed`() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            monthlyMovementDates("2025-01-05", months = 3).forEachIndexed { i, date ->
                store.movements.create(
                    movementDraft(id = "old-$i", date = date, amountCents = 1500, name = "Gimnas antic"),
                    createdAt = NOW,
                )
            }
            val viewModel = viewModel(store, today = LocalDate.parse("2026-04-10"))

            viewModel.onDetectRecurringClicked()
            advanceUntilIdle()
            assertEquals(TemplateStatus.ENDED, viewModel.state.value.detectionReview!!.items.single().candidate.suggestedStatus)

            viewModel.onDetectionConfirmAllClicked()
            advanceUntilIdle()

            assertEquals(TemplateStatus.ENDED, store.templates.listActive().single { it.name == "Gimnas antic" }.status)
        }
    }

    @Test
    fun openingHistoryShowsOnlyMovementsLinkedToTheSelectedTemplate() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("rent", "2026-02-01"), createdAt = NOW)
            store.templates.create(monthlyTemplateDraft("gym", "2026-02-05"), createdAt = NOW)
            store.movements.create(
                movementDraft("rent-jan", "2026-01-01", 8_000, "Lloguer").copy(templateId = "rent"),
                createdAt = NOW,
            )
            store.movements.create(
                movementDraft("gym-jan", "2026-01-05", 1_500, "Gimnàs").copy(templateId = "gym"),
                createdAt = NOW,
            )
            val viewModel = viewModel(store)
            viewModel.onScreenShown()
            advanceUntilIdle()

            viewModel.onDetailOpened("rent")
            advanceUntilIdle()

            val february = store.movements.countsByTemplate(java.time.YearMonth.of(2026, 2))
            assertEquals(1L, february.getValue("rent").total)
            assertEquals(0L, february.getValue("rent").thisMonth)
            val detail = viewModel.state.value.historyDetail!!
            assertEquals("rent", detail.templateId)
            assertEquals(listOf("rent-jan"), detail.movements.map { it.id })

            viewModel.onDetailOpened("gym")
            viewModel.onHistoryDismissed("rent")
            advanceUntilIdle()
            assertEquals("gym", viewModel.state.value.historyDetail?.templateId)
            viewModel.onHistoryDismissed("gym")
            assertNull(viewModel.state.value.historyDetail)

            viewModel.onDetailOpened("rent")
            viewModel.onHistoryDismissed("rent")
            viewModel.onScreenShown()
            advanceUntilIdle()
            assertNull(viewModel.state.value.historyDetail)
        }
    }

    @Test
    fun newTemplateStartsWithACompleteMonthlySchedule() = runTest(dispatcher) {
        freshStore().use { store ->
            val viewModel = viewModel(store, today = LocalDate.parse("2026-08-10"))

            viewModel.onAddClicked()

            val form = viewModel.state.value.form!!
            assertEquals("2026-08-10", form.nextDueDate)
            assertEquals("10", form.dayOfMonth)
            assertEquals(0, form.weekday)
        }
    }

    @Test
    fun changingTemplateTypeClearsFieldsThatNoLongerApply() = runTest(dispatcher) {
        freshStore().use { store ->
            store.accounts.create(accountDraft("checking"), createdAt = NOW)
            val viewModel = viewModel(store)
            viewModel.onAddClicked()

            viewModel.onFormChanged(
                viewModel.state.value.form!!.copy(
                    type = MovementType.TRANSFER,
                    categoryId = "old-category",
                    tripId = "old-trip",
                    tagId = "old-tag",
                    destinationAccountId = "savings",
                ),
            )
            val transfer = viewModel.state.value.form!!
            assertNull(transfer.categoryId)
            assertNull(transfer.tripId)
            assertNull(transfer.tagId)
            assertEquals("savings", transfer.destinationAccountId)

            viewModel.onFormChanged(transfer.copy(type = MovementType.EXPENSE))
            assertNull(viewModel.state.value.form!!.destinationAccountId)
        }
    }

    /** [months] consecutive monthly dates starting at [startDate], same day-of-month. */
    private fun monthlyMovementDates(startDate: String, months: Int): List<String> {
        val start = LocalDate.parse(startDate)
        return (0 until months).map { start.plusMonths(it.toLong()).toString() }
    }

    private fun movementDraft(id: String, date: String, amountCents: Long, name: String): MovementDraft =
        MovementDraft(
            id = id,
            type = MovementType.EXPENSE,
            amountCents = amountCents,
            date = date,
            accountId = "checking",
            destinationAccountId = null,
            categoryId = null,
            name = name,
            payee = null,
            notes = null,
            isOneTime = false,
        )

    private fun customDailyTemplateDraft(id: String, nextDueDate: String): TemplateDraft =
        TemplateDraft(
            id = id,
            type = MovementType.EXPENSE,
            amountCents = 100,
            accountId = "checking",
            destAccountId = null,
            categoryId = null,
            name = "Ancient",
            payee = null,
            notes = null,
            splitConfig = null,
            frequency = RecurrenceFrequency.CUSTOM,
            intervalCount = 1,
            customUnit = CustomRecurrenceUnit.DAYS,
            dayOfMonth = null,
            weekday = null,
            nextDueDate = nextDueDate,
            amountIsVariable = false,
            amountFlexCents = null,
            dateFlexDays = null,
            leadNotificationDays = null,
            status = TemplateStatus.ACTIVE,
        )

    private fun viewModel(
        store: TestStore,
        today: LocalDate = LocalDate.parse("2026-01-15"),
        revision: FinancialDataRevision = FinancialDataRevision(),
        ioDispatcher: CoroutineDispatcher = dispatcher,
    ): RecurringViewModel =
        RecurringViewModel(
            templateRepository = store.templates,
            accountRepository = store.accounts,
            categoryRepository = store.categories,
            tripRepository = store.trips,
            tagRepository = store.tags,
            movementRepository = store.movements,
            splitRepository = store.splits,
            personRepository = store.people,
            budgetRepository = store.budgets,
            ioDispatcher = ioDispatcher,
            today = { today },
            financialDataRevision = revision,
        )

    private fun monthlyTemplateDraft(id: String, nextDueDate: String): TemplateDraft =
        TemplateDraft(
            id = id,
            type = MovementType.EXPENSE,
            amountCents = 8_000,
            accountId = "checking",
            destAccountId = null,
            categoryId = null,
            name = "Lloguer",
            payee = null,
            notes = null,
            splitConfig = null,
            frequency = RecurrenceFrequency.MONTHLY,
            intervalCount = null,
            customUnit = null,
            dayOfMonth = 1,
            weekday = null,
            nextDueDate = nextDueDate,
            amountIsVariable = false,
            amountFlexCents = null,
            dateFlexDays = null,
            leadNotificationDays = null,
            status = TemplateStatus.ACTIVE,
        )

    /** A shared account between the app owner and [personId]. */
    private fun sharedAccountDraft(id: String, personId: String): AccountDraft =
        accountDraft(id).copy(
            isDefault = false,
            ownershipKind = AccountOwnershipKind.SHARED,
            members = listOf(
                AccountMemberDraft(SplitParticipantKind.USER, null, 5_000L, 5_000L),
                AccountMemberDraft(SplitParticipantKind.PERSON, personId, 5_000L, 5_000L),
            ),
        )

    private fun accountDraft(id: String): AccountDraft =
        AccountDraft(
            id = id,
            name = id,
            startingBalanceCents = 0,
            type = AccountType.BANK,
            icon = null,
            color = null,
            isDefault = true,
            displayOrder = 0,
            lowBalanceThresholdCents = null,
        )

    private fun freshStore(): TestStore {
        val driver = RepositoryTestSupport.newDriver()
        val database = GestorDatabase(driver)
        return TestStore(
            driver = driver,
            accounts = AccountRepository(database.accountsQueries, database.sharedAccountsQueries),
            budgets = BudgetRepository(database.budgetsQueries),
            analysis = AnalysisRepository(database.analysisQueries, database.analysisInsightsQueries),
            categories = CategoryRepository(database.categoriesQueries),
            trips = TripRepository(database.tripsQueries),
            tags = TagRepository(database.tagsQueries),
            templates = TemplateRepository(database.templatesQueries),
            movements = MovementRepository(database.movementsQueries, database.splitsQueries),
            people = PersonRepository(database.peopleQueries),
            splits = SplitRepository(database.splitsQueries),
        )
    }

    private class TestStore(
        val driver: JdbcSqliteDriver,
        val accounts: AccountRepository,
        val budgets: BudgetRepository,
        val analysis: AnalysisRepository,
        val categories: CategoryRepository,
        val trips: TripRepository,
        val tags: TagRepository,
        val templates: TemplateRepository,
        val movements: MovementRepository,
        val people: PersonRepository,
        val splits: SplitRepository,
    ) : AutoCloseable {
        override fun close() {
            driver.close()
        }
    }

    private companion object {
        const val NOW = "2026-01-01T00:00:00Z"
    }
}
