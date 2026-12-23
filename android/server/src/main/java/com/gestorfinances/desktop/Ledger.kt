package com.gestorfinances.desktop

import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.repository.AccountOwnershipKind
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.CategoryRepository
import com.gestorfinances.app.data.repository.ContributionDirection
import com.gestorfinances.app.data.repository.DefaultCategory
import com.gestorfinances.app.data.repository.MovementActual
import com.gestorfinances.app.data.repository.MovementFiling
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.PersonDraft
import com.gestorfinances.app.data.repository.PersonRepository
import com.gestorfinances.app.data.repository.SplitRepository
import com.gestorfinances.app.data.repository.TagRepository
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TripRepository
import com.gestorfinances.app.data.repository.categoryForMovement
import com.gestorfinances.app.data.repository.supports
import com.gestorfinances.app.ui.accounts.newAccountForm
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.ownerFigureCents
import com.gestorfinances.app.ui.common.parseEuroCents
import com.gestorfinances.app.ui.common.signedAmountCents
import com.gestorfinances.app.ui.movements.MovementDeletion
import com.gestorfinances.app.ui.movements.MovementFormState
import com.gestorfinances.app.ui.movements.MovementReferences
import com.gestorfinances.app.ui.movements.MovementSave
import com.gestorfinances.app.ui.movements.MovementSaver
import com.gestorfinances.app.ui.movements.RefundFormState
import com.gestorfinances.app.ui.movements.RefundSave
import com.gestorfinances.app.ui.movements.SaveDecisions
import com.gestorfinances.app.ui.movements.SplitEditorCalculation
import com.gestorfinances.app.ui.movements.asNewMovement
import com.gestorfinances.app.ui.movements.check
import com.gestorfinances.app.ui.movements.edited
import com.gestorfinances.app.ui.movements.hasForm
import com.gestorfinances.app.ui.movements.newMovementForm
import com.gestorfinances.app.ui.movements.supportsTrip
import com.gestorfinances.app.ui.movements.toFormState
import com.gestorfinances.app.ui.tags.tripForNew
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs
import kotlinx.serialization.Serializable

// What crosses to the interface, which mirrors these in desktop/src/data/api.ts.

@Serializable
data class LedgerView(
    val movements: List<MovementRow>,
    val accounts: List<AccountItem>,
    val categories: List<CategoryItem>,
    val trips: List<NamedItem>,
    val tags: List<TagItem>,
    val people: List<NamedItem>,
)

@Serializable
data class TotalsInput(val ids: List<String>)

/** What came in and went out for the owner, as Anàlisi counts it: transfers are neither. */
@Serializable
data class Totals(val incomeCents: Long, val expenseCents: Long, val netCents: Long)

/** Some movements added up, together, by month (`YYYY-MM`) and by day. */
@Serializable
data class TotalsView(val all: Totals, val months: Map<String, Totals>, val days: Map<String, Totals>)

@Serializable
data class MovementRow(
    val id: String,
    val type: String,
    val date: String,
    val name: String?,
    val payee: String?,
    val notes: String?,
    /** Where the money left from, and [destAccountId] where it went: a withdrawal runs out of the shared account. */
    val accountId: String?,
    val destAccountId: String?,
    val categoryId: String?,
    val tripId: String?,
    val tagId: String?,
    val recurring: Boolean,
    /** The recurring item it is a payment of. */
    val templateId: String?,
    val oneTime: Boolean,
    val shared: Boolean,
    val withdrawal: Boolean,
    /** The person who paid the expense, when it was not the owner. */
    val payerId: String?,
    val peopleIds: List<String>,
    val refundsId: String?,
    /** As recorded; always positive. */
    val amountCents: Long,
    val refundedCents: Long,
    /** What the list leads with: see [ownerFigureCents]. */
    val figureCents: Long,
    /** The whole of it once refunds are taken off; always positive. */
    val totalCents: Long,
)

/** [archived] things are there because a movement still names them, not to be chosen. */
@Serializable
data class AccountItem(
    val id: String,
    val name: String,
    val color: String?,
    val shared: Boolean = false,
    /** The people it is shared with. */
    val memberIds: List<String> = emptyList(),
    val archived: Boolean = false,
)

@Serializable
data class CategoryItem(
    val id: String,
    val name: String,
    val color: String?,
    val icon: String?,
    val parentId: String? = null,
    /** The kinds of movement it can be given to. */
    val types: List<String> = emptyList(),
    val archived: Boolean = false,
)

@Serializable
data class NamedItem(val id: String, val name: String, val archived: Boolean = false)

/** [tripIds] are the trips it can be used on. */
@Serializable
data class TagItem(val id: String, val name: String, val tripIds: List<String> = emptyList(), val archived: Boolean = false)

/** The movement to correct, or none for a new one, which starts in [accountId], under [categoryId], on [tripId], with [tagId], on a trip of its, and paid by [personId] for the owner, when they are said. */
@Serializable
data class OpenInput(val id: String? = null, val accountId: String? = null, val categoryId: String? = null, val tagId: String? = null, val tripId: String? = null, val personId: String? = null)

/** The form as it was, and as the person changed it. */
@Serializable
data class EditInput(val before: MovementFormState, val after: MovementFormState)

/** A movement's form, which the interface holds and sends back, with what its figures come to. */
@Serializable
data class FormView(val form: MovementFormState, val amountCents: Long?, val shares: SplitEditorCalculation?)

@Serializable
data class NewPersonInput(val name: String)

/** [type] is that of the movement it is for. */
@Serializable
data class NewCategoryInput(val name: String, val type: MovementType, val icon: String? = null, val color: String)

/** [id] is that of the one corrected. */
@Serializable
data class RefundInput(
    val expenseId: String,
    val amount: String,
    val actualAmount: String = "",
    val accountId: String? = null,
    val date: String,
    val notes: String = "",
    val id: String? = null,
)

/** A recorded refund to correct, of a [shared] expense or not, and what of the expense the others leave. */
@Serializable
data class RefundView(val form: RefundInput, val shared: Boolean, val leftCents: Long)

/** [rewind] answers whether a recurring payment is due again; null until it has been asked. */
@Serializable
data class DeleteInput(val ids: List<String>, val rewind: Boolean? = null)

enum class FiledBy { CATEGORY, TRIP, TAG, ACCOUNT }

/** Puts movements under [to], or under none. */
@Serializable
data class FileInput(val ids: List<String>, val by: FiledBy, val to: String? = null)

/** Names one thing: the one asked about, or the one just made. */
@Serializable
data class IdInput(val id: String)

/** Done when empty; otherwise nothing was written, and this says what is wrong, by the name of its rule in `:core`, or has to be answered first. */
@Serializable
data class Outcome(val problem: String? = null, val field: String? = null, val question: String? = null)

/** What the interface asks of the ledger, answered by the rules of `:core`. One request at a time. */
class Ledger(database: GestorDatabase) {
    private val movements = MovementRepository(database.movementsQueries, database.splitsQueries)
    private val accounts = AccountRepository(database.accountsQueries, database.sharedAccountsQueries)
    private val categories = CategoryRepository(database.categoriesQueries)
    private val people = PersonRepository(database.peopleQueries)
    private val trips = TripRepository(database.tripsQueries)
    private val tags = TagRepository(database.tagsQueries)
    private val splits = SplitRepository(database.splitsQueries)
    private val templates = TemplateRepository(database.templatesQueries)
    private val analysis = AnalysisRepository(database.analysisQueries, database.analysisInsightsQueries)
    private val saver = MovementSaver(movements, splits, templates)
    private val deletion = MovementDeletion(movements, accounts, templates)

    /** How to take back what was done to the list since the service started, last first. */
    private val undoing = ArrayDeque<() -> Unit>()

    val accountBook = AccountBook(database, undoing)
    val categoryBook = CategoryBook(database, undoing)
    val budgetBook = BudgetBook(database)
    val analysisBook = AnalysisBook(database)
    val tagBook = TagBook(database, undoing)
    val tripBook = TripBook(database, undoing)
    val personBook = PersonBook(database, undoing)
    val goalBook = GoalBook(database, undoing)
    val recurringBook = RecurringBook(database, undoing)
    val homeBook = HomeBook(database)

    /** What the open form chooses from: read once for all its edits, since every balance is worked out with it. */
    private var choices: MovementReferences? = null

    private fun references(movements: List<MovementSummary> = this.movements.listActive()) = MovementReferences(
        accounts = accounts.listActive(),
        categories = categories.listActive(),
        people = people.listActive(),
        trips = trips.listActive(),
        tags = tags.listActive(),
        movements = movements,
        templates = templates.listActive(),
    )

    fun view(): LedgerView {
        val all = references()
        val involved = movements.peopleByMovement()
        // Movements keep naming what was archived since, so those names travel with them.
        val named = all.movements
        return LedgerView(
            movements = named.map { it.toRow(involved[it.id].orEmpty().map { person -> person.id }) },
            accounts = all.accounts.map {
                AccountItem(it.id, it.name, it.color, it.ownershipKind == AccountOwnershipKind.SHARED, it.members.mapNotNull { member -> member.personId })
            }.plusArchived(
                named.mapNotNull { m -> m.accountId?.let { AccountItem(it, m.accountName.orEmpty(), m.accountColor, archived = true) } } +
                    named.mapNotNull { m -> m.destinationAccountId?.let { AccountItem(it, m.destinationAccountName.orEmpty(), m.destinationAccountColor, archived = true) } },
            ) { it.id },
            categories = all.categories.map { category ->
                val types = listOf(MovementType.EXPENSE, MovementType.INCOME).filter(category::supports).map { it.dbValue }
                CategoryItem(category.id, category.name, category.color, category.icon, category.parentId, types)
            }.plusArchived(
                named.mapNotNull { m -> m.categoryId?.let { CategoryItem(it, m.categoryName.orEmpty(), m.categoryColor, m.categoryIcon, archived = true) } },
            ) { it.id },
            trips = all.trips.map { NamedItem(it.id, it.name) }.plusArchived(
                named.mapNotNull { m -> m.tripId?.let { NamedItem(it, m.tripName.orEmpty(), archived = true) } },
            ) { it.id },
            tags = all.tags.map { tag -> TagItem(tag.id, tag.name, all.trips.filter(tag::supportsTrip).map { it.id }) }.plusArchived(
                named.mapNotNull { m -> m.tagId?.let { TagItem(it, m.tagName.orEmpty(), archived = true) } },
            ) { it.id },
            people = all.people.map { NamedItem(it.id, it.name) }.plusArchived(
                involved.values.flatten().map { NamedItem(it.id, it.name, archived = true) },
            ) { it.id },
        )
    }

    /** What the movements in sight, or the ones picked, come to. */
    fun totals(input: TotalsInput): TotalsView {
        val ids = input.ids.toSet()
        val counted = analysis.actualByMovement().filter { it.movementId in ids }
        return TotalsView(counted.total(), counted.groupBy { it.date.take(7) }.mapValues { it.value.total() }, counted.groupBy { it.date }.mapValues { it.value.total() })
    }

    /** The form of a new movement, or of the one [OpenInput.id] names. */
    fun open(input: OpenInput): FormView {
        val fresh = references(movements = emptyList()).also { choices = it }
        val tag = input.tagId?.let { id -> fresh.tags.first { it.id == id } }
        return viewOf(
            input.id?.let { formOf(stored(it)) } ?: newMovementForm(
                fresh.accounts, fresh.trips, tripId = input.tripId ?: tag?.let { trips.tripForNew(it, LocalDate.now()) }, debtPayerPersonId = input.personId, presetAccountId = input.accountId,
                categories = fresh.categories, presetCategoryId = input.categoryId, presetTag = tag,
            ),
        )
    }

    /** The form after an edit, with all that follows from it. */
    fun edit(input: EditInput): FormView {
        val known = choices ?: references(movements = emptyList()).also { choices = it }
        return viewOf(known.edited(input.before, input.after))
    }

    private fun viewOf(form: MovementFormState): FormView {
        val amount = parseEuroCents(form.amount, allowNegative = false)
        return FormView(form, amount, form.splitEditor?.calculation(amount))
    }

    /** Records the movement a form describes, or corrects the one it was opened from. */
    fun save(form: MovementFormState): Outcome = save(form, references())

    fun createPerson(input: NewPersonInput): IdInput {
        val person = PersonDraft(UUID.randomUUID().toString(), named(input.name), avatar = null, color = null, notes = null)
        people.create(person, createdAt = Instant.now().toString())
        choices = null
        return IdInput(person.id)
    }

    /** Nothing was ever recorded here. */
    val isNew: Boolean get() = !accounts.hasAnyAccount()

    /** The first account and the categories to start with, both or neither. */
    fun begin(input: FirstInput): Outcome {
        require(isNew) { "There is an account already." }
        val form = newAccountForm(emptyList(), people.listActive(), input.color).copy(name = input.name, startingBalance = input.startingBalance)
        lateinit var outcome: Outcome
        accounts.runInTransaction {
            outcome = accountBook.save(form)
            if (outcome.problem == null && categories.listActive().isEmpty()) {
                categories.createAll(DefaultCategory.entries.map { it.draft(input.categories.getValue(it)) }, createdAt = now())
            }
        }
        return outcome
    }

    fun createCategory(input: NewCategoryInput): IdInput {
        val category = categoryForMovement(UUID.randomUUID().toString(), named(input.name), input.type, input.icon, input.color, categories.listActive())
        categories.create(category, createdAt = Instant.now().toString())
        choices = null
        return IdInput(category.id)
    }

    private fun named(name: String) = name.trim().also { require(it.isNotEmpty()) { "It needs a name." } }

    /** A new movement like [id], dated today. Asked for as a copy, so it is not warned of as one. */
    fun duplicate(id: String): Outcome =
        save(formOf(stored(id)).asNewMovement(LocalDate.now()).copy(saveDecisions = SaveDecisions(duplicateAccepted = true)), references())

    private fun save(form: MovementFormState, references: MovementReferences): Outcome =
        when (val save = saver.check(form, references)) {
            is MovementSave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
            is MovementSave.Ask -> Outcome(question = save.question.name)
            is MovementSave.Ready -> Outcome().also { save.write() }
        }

    fun openRefund(id: String): RefundView {
        val refund = stored(id)
        val expense = stored(requireNotNull(refund.refundsExpenseId) { "Not a refund." })
        val form = RefundInput(
            id = id,
            expenseId = expense.id,
            amount = formatEuroInput(refund.amountCents),
            actualAmount = movements.refundsForExpense(expense.id).single { it.id == id }.actualRefundCents?.let(::formatEuroInput).orEmpty(),
            accountId = refund.accountId,
            date = refund.date,
            notes = refund.notes.orEmpty(),
        )
        return RefundView(form, expense.isShared, (expense.netAmountCents + refund.amountCents).coerceAtLeast(0L))
    }

    fun refund(input: RefundInput): Outcome {
        val expense = stored(input.expenseId)
        require(expense.type == MovementType.EXPENSE) { "Only an expense can be refunded." }
        val corrected = input.id?.let(::stored)
        require(corrected == null || corrected.refundsExpenseId == expense.id) { "A refund stays with its expense." }
        val form = RefundFormState(
            expenseId = expense.id,
            expenseName = "",
            expenseIsShared = expense.isShared,
            remainingCents = expense.netAmountCents,
            refundId = corrected?.id,
            amount = input.amount,
            actualAmount = input.actualAmount,
            accountId = input.accountId,
            date = input.date,
            notes = input.notes,
        )
        return when (val save = form.check(accounts.listActive())) {
            is RefundSave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
            is RefundSave.Ready -> Outcome().also {
                val at = Instant.now().toString()
                if (corrected == null) movements.createRefund(save.draft, createdAt = at) else movements.updateRefund(save.draft, updatedAt = at)
            }
        }
    }

    /**
     * Puts movements under one category, trip, tag or account: all of them, or none if it does not
     * suit one. Only where nothing else follows from it: an account of one's own, since a shared one
     * brings its shares with it.
     */
    fun file(input: FileInput) {
        val chosen = input.ids.map(::stored)
        require(chosen.all { it.type == MovementType.EXPENSE || it.type == MovementType.INCOME }) { "Only expenses and income are filed." }
        val change: (MovementSummary) -> MovementFiling = when (input.by) {
            FiledBy.CATEGORY -> {
                val category = input.to?.let { requireNotNull(categories.getActive(it)) { "No such category." } }
                require(category == null || chosen.all { category.supports(it.type) }) { "That category is not for these movements." }
                ({ it.filing().copy(categoryId = category?.id) })
            }
            FiledBy.TRIP -> {
                val trip = input.to?.let { id -> requireNotNull(trips.getActive(id)) { "No such trip." } }
                val fitting = tags.listActive().filter { it.supportsTrip(trip) }.map { it.id }.toSet()
                ({ it.filing().copy(tripId = trip?.id, tagId = it.tagId.takeIf { tag -> it.tripId == trip?.id || tag in fitting }) })
            }
            FiledBy.TAG -> {
                val tag = input.to?.let { id -> requireNotNull(tags.getActive(id)) { "No such tag." } }
                val fitting = trips.listActive().filter { tag?.supportsTrip(it) == true }.map { it.id }.toSet()
                require(tag == null || chosen.all { it.tripId in fitting }) { "That tag is not for these movements." }
                ({ it.filing().copy(tagId = tag?.id) })
            }
            FiledBy.ACCOUNT -> {
                val own = accounts.listActive().filter { it.ownershipKind != AccountOwnershipKind.SHARED }.map { it.id }.toSet()
                require(input.to in own && chosen.all { it.accountId in own }) { "That account is not for these movements." }
                ({ it.filing().copy(accountId = input.to) })
            }
        }
        val before = chosen.associate { it.id to it.filing() }
        val after = chosen.associate { it.id to change(it) }
        movements.file(after, updatedAt = Instant.now().toString())
        // One changed again since stays as it was left.
        undoing.addLast { movements.file(before.filterKeys { movements.getActive(it)?.filing() == after[it] }, updatedAt = Instant.now().toString()) }
    }

    fun delete(input: DeleteInput): Outcome {
        val chosen = input.ids.map(::stored)
        val rewind = chosen.singleOrNull()?.let(deletion::rewindOf)
        if (rewind != null && input.rewind == null) return Outcome(question = "DUE_AGAIN")
        val gone = deletion.delete(chosen, rewind.takeIf { input.rewind == true })
        undoing.addLast { deletion.undo(gone) }
        return Outcome()
    }

    /** Takes back the last deletion or filing not yet undone, if any, whatever it was of. */
    fun undo() {
        val last = undoing.lastOrNull() ?: return
        last()
        undoing.removeLast()
    }

    private fun stored(id: String): MovementSummary = requireNotNull(movements.getActive(id)) { "No such movement." }

    private fun formOf(movement: MovementSummary): MovementFormState {
        require(movement.type.hasForm) { "This movement is corrected where it was recorded." }
        val split = if (movement.isShared || movement.paidByPerson) splits.getForMovement(movement.id) else null
        val refunded = movement.type == MovementType.EXPENSE && movements.refundsForExpense(movement.id).isNotEmpty()
        return movement.toFormState(split, movement.templateId?.let(templates::getActive)).copy(hasActiveRefunds = refunded)
    }
}

private fun MovementSummary.filing() = MovementFiling(categoryId, tripId, tagId, accountId)

private fun List<MovementActual>.total(): Totals {
    val (income, expense) = sumOf { it.incomeCents } to sumOf { it.expenseCents }
    return Totals(income, expense, income - expense)
}

private fun <T> List<T>.plusArchived(named: List<T>, id: (T) -> String): List<T> = (this + named).distinctBy(id)

private fun MovementSummary.toRow(people: List<String>): MovementRow {
    val withdrawal = contributionDirection == ContributionDirection.OUT
    return MovementRow(
        id = id,
        type = type.dbValue,
        date = date,
        name = name,
        payee = payee,
        notes = notes,
        accountId = if (withdrawal) destinationAccountId else accountId,
        destAccountId = if (withdrawal) accountId else destinationAccountId,
        categoryId = categoryId,
        tripId = tripId,
        tagId = tagId,
        recurring = isRecurring,
        templateId = templateId,
        oneTime = isOneTime,
        shared = isShared,
        withdrawal = withdrawal,
        payerId = payerId.takeIf { paidByPerson },
        peopleIds = people,
        refundsId = refundsExpenseId,
        amountCents = amountCents,
        refundedCents = refundedCents,
        figureCents = ownerFigureCents(),
        totalCents = abs(signedAmountCents()),
    )
}
