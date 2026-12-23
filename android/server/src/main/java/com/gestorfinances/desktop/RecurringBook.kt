package com.gestorfinances.desktop

import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.BudgetRepository
import com.gestorfinances.app.data.repository.CategoryRepository
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.PersonRepository
import com.gestorfinances.app.data.repository.SplitRepository
import com.gestorfinances.app.data.repository.TagRepository
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.TemplateSummary
import com.gestorfinances.app.data.repository.TripRepository
import com.gestorfinances.app.data.repository.occurrenceSplit
import com.gestorfinances.app.data.repository.userOccurrenceAmountCents
import com.gestorfinances.app.data.repository.userShareCents
import com.gestorfinances.app.domain.rules.CustomRecurrenceUnit
import com.gestorfinances.app.domain.rules.DetectedTemplateAction
import com.gestorfinances.app.domain.rules.RecurrenceFrequency
import com.gestorfinances.app.domain.rules.RecurrenceRule
import com.gestorfinances.app.domain.rules.RecurringMatcher
import com.gestorfinances.app.ui.common.ownerFigureCents
import com.gestorfinances.app.ui.common.parseEuroCents
import com.gestorfinances.app.ui.movements.MovementReferences
import com.gestorfinances.app.ui.movements.SplitEditorCalculation
import com.gestorfinances.app.ui.recurring.ConfirmPromptState
import com.gestorfinances.app.ui.recurring.ConfirmSave
import com.gestorfinances.app.ui.recurring.DetectedItem
import com.gestorfinances.app.ui.recurring.DuePrompt
import com.gestorfinances.app.ui.recurring.RecurringItems
import com.gestorfinances.app.ui.recurring.TemplateMonthPaymentState
import com.gestorfinances.app.ui.recurring.monthlyPaymentStates
import com.gestorfinances.app.ui.recurring.TemplateFormState
import com.gestorfinances.app.ui.recurring.TemplateSave
import com.gestorfinances.app.ui.recurring.check
import com.gestorfinances.app.ui.recurring.confirmForm
import com.gestorfinances.app.ui.recurring.datesFrom
import com.gestorfinances.app.ui.recurring.edited
import com.gestorfinances.app.ui.recurring.newTemplateForm
import com.gestorfinances.app.ui.recurring.save
import com.gestorfinances.app.ui.recurring.splitTotalCents
import com.gestorfinances.app.ui.recurring.timesInYear
import com.gestorfinances.app.ui.recurring.toDuePrompts
import com.gestorfinances.app.ui.recurring.toFormState
import com.gestorfinances.app.ui.recurring.upcomingDates
import com.gestorfinances.app.ui.recurring.withFrequencyDefaults
import com.gestorfinances.app.ui.recurring.yearlyCents
import kotlin.math.abs
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

// What crosses to the interface, which mirrors these in desktop/src/data/api.ts.

@Serializable
data class RecurringRow(
    val id: String,
    val type: String,
    val status: TemplateStatus,
    val name: String?,
    val payee: String?,
    val notes: String?,
    val accountId: String,
    val destAccountId: String?,
    val categoryId: String?,
    val tripId: String?,
    val tagId: String?,
    val personId: String?,
    val frequency: RecurrenceFrequency,
    val interval: Long?,
    val unit: CustomRecurrenceUnit?,
    val dayOfMonth: Long?,
    val nextDate: String,
    /** Until its next date, or since when negative. */
    val days: Long,
    /** How many it may come early or late. */
    val marginDays: Long,
    /** How many occurrences are to be recorded by now, and whether the first should have come already. */
    val due: Int,
    val late: Boolean,
    /** What an occurrence is expected to come to for the owner, and in all; not known until there is one. */
    val amountCents: Long?,
    val totalCents: Long?,
    val approximate: Boolean,
    /** What it comes to for the owner in a year, and a month's part of it, while it goes on. */
    val yearlyCents: Long?,
    val monthlyCents: Long?,
    val payments: Long,
    /** How its occurrences of this month stand. */
    val thisMonth: TemplateMonthPaymentState,
    /** The dates after its next one: those due too, and some to come. */
    val following: List<String>,
)

/** What goes on in a category, or of a type that has none, comes to a month. */
@Serializable
data class RecurringGroup(val type: String, val categoryId: String?, val monthlyCents: Long)

/** What the active expenses come to by the year, and a month's part of it. The [groups] have what costs the most first, then what comes in, then what only moves. */
@Serializable
data class RecurringView(val monthlyCents: Long, val yearlyCents: Long, val groups: List<RecurringGroup>, val items: List<RecurringRow>)

/** A month, as `YYYY-MM`. */
@Serializable
data class MonthInput(val month: String)

/** An occurrence of item [id]: recorded as [movementId], or not yet, and then [due] when it should be. */
@Serializable
data class MonthEntry(val id: String, val date: String, val cents: Long?, val movementId: String? = null, val due: Boolean = false)

/** What a category's recurring expenses came to in a month, and what they still will. */
@Serializable
data class CategoryMonth(val categoryId: String?, val paidCents: Long, val dueCents: Long)

/** What was paid and received in a month and what is still to be, the expenses by category too. The [entries] leave out the one each item with something due waits for first, which its row tells. */
@Serializable
data class RecurringMonthView(
    val month: String,
    val paidCents: Long,
    val dueCents: Long,
    val receivedCents: Long,
    val dueIncomeCents: Long,
    val categories: List<CategoryMonth>,
    val entries: List<MonthEntry>,
)

@Serializable
data class Payment(val id: String, val date: String, val cents: Long)

/** Payments in a row alike: at the same price, [changeCents] more than before, or else in the same [year]. */
@Serializable
data class PaymentStage(val priceCents: Long?, val changeCents: Long?, val year: Int?, val totalCents: Long, val payments: List<Payment>)

/** Every payment of an item, the oldest first. */
@Serializable
data class PaymentsView(val totalCents: Long, val stages: List<PaymentStage>)

/** As a movement's: the form, which the interface holds and sends back, with what its figures come to: its first [dates] and, once it could be saved, what a year of it is. */
@Serializable
data class TemplateFormView(val form: TemplateFormState, val amountCents: Long?, val shares: SplitEditorCalculation?, val dates: List<String>, val yearlyCents: Long?)

@Serializable
data class TemplateEditInput(val before: TemplateFormState, val after: TemplateFormState)

@Serializable
data class TemplateStatusInput(val id: String, val status: TemplateStatus)

/** The owner has no [personId]. */
@Serializable
data class Share(val personId: String?, val cents: Long)

/**
 * The form that records an occurrence, and how what it says is divided. It was expected to come to
 * [expectedCents], which is an [average] of the last ones or what the item says, and differs by [differenceCents].
 */
@Serializable
data class OccurrenceView(
    val form: ConfirmPromptState,
    val shares: List<Share>,
    val expectedCents: Long?,
    val average: Boolean,
    val lastCents: Long?,
    val differenceCents: Long?,
)

/** Passes over the next occurrence or, with [all], every one due. */
@Serializable
data class SkipInput(val id: String, val all: Boolean = false)

/** Movements of no item that could be payments of one; [suggestedIds] has one for each date it was expected on. */
@Serializable
data class CandidatesView(val ids: List<String>, val suggestedIds: List<String>)

/** Makes [movementIds] payments of the item; [asNext] when it is the one it was waiting for. */
@Serializable
data class LinkInput(val id: String, val movementIds: List<String>, val asNext: Boolean = false)

@Serializable
data class DetectedRow(
    val type: String,
    val name: String?,
    val payee: String?,
    val categoryId: String?,
    val accountId: String,
    val frequency: RecurrenceFrequency,
    val occurrences: Int,
    val amountCents: Long?,
    val totalCents: Long?,
    val approximate: Boolean,
    /** It corrects an item there is already, which came to [beforeCents]. */
    val update: Boolean,
    val beforeCents: Long?,
    /** It has not come for a while. */
    val ended: Boolean,
)

/** Which of what was last detected to follow, by their place in it. */
@Serializable
data class FollowInput(val picked: List<Int>)

/** What the interface asks about recurring items, answered by the rules of `:core`. [undoing] is the ledger's. */
class RecurringBook(database: GestorDatabase, private val undoing: ArrayDeque<() -> Unit>) {
    private val templates = TemplateRepository(database.templatesQueries)
    private val movements = MovementRepository(database.movementsQueries, database.splitsQueries)
    private val accounts = AccountRepository(database.accountsQueries, database.sharedAccountsQueries)
    private val categories = CategoryRepository(database.categoriesQueries)
    private val people = PersonRepository(database.peopleQueries)
    private val trips = TripRepository(database.tripsQueries)
    private val tags = TagRepository(database.tagsQueries)
    private val budgets = BudgetRepository(database.budgetsQueries)
    private val items = RecurringItems(templates, movements, accounts, SplitRepository(database.splitsQueries))

    /** What the last look at the history found, which [follow] chooses from. */
    private var detected: List<DetectedItem> = emptyList()

    fun view(): RecurringView {
        val today = LocalDate.now()
        val month = YearMonth.from(today)
        val all = templates.listActive()
        val due = all.toDuePrompts(today).associateBy { it.template.id }
        val payments = movements.countsByTemplate(month)
        val states = all.monthlyPaymentStates(month, payments)
        val yearlyCents = all.filter { it.status == TemplateStatus.ACTIVE && it.type == MovementType.EXPENSE }.sumOf { it.yearlyCents(today) ?: 0L }
        return RecurringView(
            monthlyCents = yearlyCents / 12,
            yearlyCents = yearlyCents,
            groups = all.filter { it.status == TemplateStatus.ACTIVE }.groupBy { it.type to it.categoryId }
                .map { (of, items) -> RecurringGroup(of.first.dbValue, of.second, items.sumOf { it.yearlyCents(today) ?: 0L } / 12) }
                .sortedWith(compareBy<RecurringGroup> { listOf("expense", "income", "transfer", "settlement").indexOf(it.type) }.thenByDescending { it.monthlyCents }),
            items = all.sortedBy { it.nextDueDate }.map { it.toRow(today, due[it.id], payments[it.id]?.total ?: 0L, states.getValue(it.id)) },
        )
    }

    fun month(input: MonthInput): RecurringMonthView {
        val today = LocalDate.now()
        val month = YearMonth.parse(input.month)
        val all = templates.listActive()
        val money = budgets.recurringMonth(month, today, all)
        val recorded = movements.listActive()
            .filter { it.templateId != null && it.date.startsWith(month.toString()) }
            .map { MonthEntry(requireNotNull(it.templateId), it.date, it.paidCents(), movementId = it.id) }
        val expected = all.filter { it.status == TemplateStatus.ACTIVE }.flatMap { item ->
            val expects = item.amountCents.takeIf { item.type == MovementType.INCOME } ?: item.expectedAmountCents
            item.upcomingDates().takeWhile { it <= month.atEndOfMonth() }
                .map { it to (it <= today.plusDays(item.marginDays)) }
                .filterIndexed { place, (_, due) -> place > 0 || !due }
                .filter { (date, _) -> YearMonth.from(date) == month }
                .map { (date, due) -> MonthEntry(item.id, date.toString(), expects?.let(item::userOccurrenceAmountCents), due = due) }
                .toList()
        }
        return RecurringMonthView(
            month = month.toString(),
            paidCents = money.paidExpenseCents,
            dueCents = money.dueExpenseCents,
            receivedCents = money.receivedIncomeCents,
            dueIncomeCents = money.dueIncomeCents,
            categories = money.categories.map { CategoryMonth(it.categoryId, it.paidCents, it.dueCents) },
            entries = (recorded + expected).sortedBy { it.date },
        )
    }

    /** By price while that says something; one that is different almost every time, by year. */
    fun payments(id: String): PaymentsView {
        val item = stored(id)
        val all = movements.listActive().filter { it.templateId == id }.sortedBy { it.date }
        val prices = all.fold(emptyList<List<MovementSummary>>()) { runs, payment ->
            if (runs.lastOrNull()?.last()?.priceCents() == payment.priceCents()) runs.dropLast(1) + listOf(runs.last() + payment) else runs + listOf(listOf(payment))
        }
        val byPrice = !item.amountIsVariable && prices.size * 2 <= all.size + 1
        val runs = if (byPrice) prices else all.groupBy { it.date.take(4) }.values.toList()
        return PaymentsView(
            totalCents = all.sumOf { it.paidCents() },
            stages = runs.mapIndexed { place, run ->
                val price = run.first().priceCents().takeIf { byPrice }
                PaymentStage(
                    priceCents = price,
                    changeCents = if (price == null || place == 0) null else price - runs[place - 1].first().priceCents(),
                    year = if (byPrice) null else run.first().date.take(4).toInt(),
                    totalCents = run.sumOf { it.paidCents() },
                    payments = run.map { Payment(it.id, it.date, it.paidCents()) },
                )
            },
        )
    }

    /** What a payment came to for the owner once refunds are taken off or, when it is neither spent nor earned, what moved. */
    private fun MovementSummary.paidCents() = if (type == MovementType.EXPENSE || type == MovementType.INCOME) abs(ownerFigureCents()) else amountCents

    /** The owner's part as it was charged. */
    private fun MovementSummary.priceCents() = if (isShared) userShareCents else amountCents

    private fun TemplateSummary.toRow(today: LocalDate, due: DuePrompt?, payments: Long, thisMonth: TemplateMonthPaymentState): RecurringRow {
        val days = ChronoUnit.DAYS.between(today, LocalDate.parse(nextDueDate))
        val yearly = yearlyCents(today).takeIf { status == TemplateStatus.ACTIVE }
        return RecurringRow(
            id = id,
            type = type.dbValue,
            status = status,
            name = name,
            payee = payee,
            notes = notes,
            accountId = accountId,
            destAccountId = destAccountId,
            categoryId = categoryId,
            tripId = tripId,
            tagId = tagId,
            personId = personId,
            frequency = frequency,
            interval = intervalCount,
            unit = customUnit,
            dayOfMonth = dayOfMonth,
            nextDate = nextDueDate,
            days = days,
            marginDays = marginDays,
            due = due?.pendingCount ?: 0,
            late = due != null && days < -marginDays,
            amountCents = expectedAmountCents?.let(::userOccurrenceAmountCents),
            totalCents = expectedAmountCents,
            approximate = amountIsVariable,
            yearlyCents = yearly,
            monthlyCents = yearly?.div(12),
            payments = payments,
            thisMonth = thisMonth,
            following = upcomingDates().drop(1).take((due?.pendingCount ?: 0).coerceAtMost(12) + 3).map { it.toString() }.toList(),
        )
    }

    private fun references() = MovementReferences(
        accounts = accounts.listActive(),
        categories = categories.listActive(),
        people = people.listActive(),
        trips = trips.listActive(),
        tags = tags.listActive(),
        movements = emptyList(),
        templates = templates.listActive(),
    )

    /** The form of the item, or of a new one. */
    fun open(id: String?): TemplateFormView {
        val item = id?.let(::stored) ?: return viewOf(references().newTemplateForm(LocalDate.now()))
        val refund = if (item.type == MovementType.EXPENSE && item.expectedRefundCents == null) templates.suggestedRefund(item.id) else null
        return viewOf(item.toFormState().copy(suggestedRefund = refund))
    }

    /** The form after an edit, with all that follows from it. */
    fun edit(input: TemplateEditInput): TemplateFormView {
        val (before, after) = input
        val form = references().edited(before, after)
        // The phone's own fields do these two as they are touched.
        val split = before.splitEditor?.takeIf { form.accountId == before.accountId && form.type == before.type }
        return viewOf(
            form.copy(splitEditor = if (split == null) form.splitEditor else form.splitEditor?.adjustedFrom(split, form.splitTotalCents))
                .let { if (it.frequency == before.frequency) it else it.withFrequencyDefaults(it.frequency) },
        )
    }

    private fun viewOf(form: TemplateFormState): TemplateFormView {
        val dates = runCatching { LocalDate.parse(form.nextDueDate) }.getOrNull()?.let { first ->
            RecurrenceRule(form.frequency, form.dayOfMonth.trim().toIntOrNull(), form.intervalCount.trim().toLongOrNull(), form.customUnit).datesFrom(first)
        }
        // A schedule still being filled in has no dates to tell.
        val times = dates?.let { runCatching { it.timesInYear(LocalDate.now()) }.getOrNull() }
        val draft = (form.check(references()) as? TemplateSave.Ready)?.draft
        val share = draft?.amountCents?.let { draft.splitConfig?.userShareCents(it) ?: it }
        return TemplateFormView(
            form = form,
            amountCents = parseEuroCents(form.amount, allowNegative = false),
            shares = form.splitEditor?.calculation(form.splitTotalCents),
            dates = if (times == null) emptyList() else dates.take(3).map { it.toString() }.toList(),
            yearlyCents = if (times == null) null else share?.times(times),
        )
    }

    fun save(form: TemplateFormState): Outcome = when (val save = form.check(references())) {
        is TemplateSave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
        is TemplateSave.Ready -> Outcome().also { templates.save(form, save.draft, now()) }
    }

    fun setStatus(input: TemplateStatusInput) {
        stored(input.id)
        templates.setStatus(input.id, input.status, updatedAt = now())
    }

    /** Only one with no payments: the others are ended, so theirs keep saying what they were. */
    fun archive(id: String) {
        stored(id)
        require(movements.activeMovementIdsForTemplate(id).isEmpty()) { "It has payments." }
        val gone = items.delete(id)
        undoing.addLast { items.undo(gone) }
    }

    /** The form that records what is due of the item or, when nothing is, its next occurrence ahead of its date. */
    fun openOccurrence(id: String): OccurrenceView {
        val item = stored(id)
        require(item.status == TemplateStatus.ACTIVE) { "It is not going on." }
        val next = listOf(item).toDuePrompts(LocalDate.now()).firstOrNull() ?: DuePrompt(item, item.nextDueDate, pendingCount = 1)
        return viewOf(next.confirmForm())
    }

    fun viewOf(form: ConfirmPromptState): OccurrenceView {
        val cents = parseEuroCents(form.amount, allowNegative = false)?.takeIf { it > 0L }
        val item = stored(form.templateId)
        return OccurrenceView(
            form = form,
            shares = cents?.let { form.splitConfig?.occurrenceSplit(it) }?.lines.orEmpty().map { Share(it.personId, it.owedAmountCents) },
            expectedCents = item.expectedAmountCents,
            average = item.amountIsVariable && item.recentAmountCents != null,
            lastCents = movements.listActive().filter { it.templateId == item.id }.maxByOrNull { it.date }?.amountCents,
            differenceCents = item.expectedAmountCents?.let { cents?.minus(it) },
        )
    }

    fun save(form: ConfirmPromptState): Outcome = when (val save = form.check()) {
        is ConfirmSave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
        is ConfirmSave.Ready -> Outcome().also {
            val recorded = items.record(stored(form.templateId), form, save)
            undoing.addLast { items.undo(recorded) }
        }
    }

    fun skip(input: SkipInput) {
        val skipped = items.skip(stored(input.id), upTo = LocalDate.now().takeIf { input.all })
        undoing.addLast { items.undo(skipped) }
    }

    /** Movements that could be the occurrence the item waits for, recorded by hand; the nearest to its date is suggested. */
    fun recorded(id: String): CandidatesView {
        val ids = RecurringMatcher.recordedCandidates(stored(id), movements.listActive()).map { it.id }
        return CandidatesView(ids, ids.take(1))
    }

    /** Movements that could be payments it had before. */
    fun past(id: String): CandidatesView {
        val item = stored(id)
        val all = movements.listActive()
        val candidates = RecurringMatcher.pastCandidates(item, all, LocalDate.now())
        return CandidatesView(candidates.map { it.id }, RecurringMatcher.onePerOccurrence(item, candidates, all.filter { it.templateId == id }).toList())
    }

    fun link(input: LinkInput) {
        val item = stored(input.id)
        if (input.asNext) return items.linkAsNext(item, input.movementIds.single())
        items.linkPayments(item, input.movementIds.map { requireNotNull(movements.getActive(it)) { "No such movement." } })
    }

    fun detect(): List<DetectedRow> {
        detected = items.detect(LocalDate.now())
        val known = templates.listActive().associateBy { it.id }
        return detected.map { (candidate, split) ->
            DetectedRow(
                type = candidate.type.dbValue,
                name = candidate.name,
                payee = candidate.payee,
                categoryId = candidate.categoryId,
                accountId = candidate.accountId,
                frequency = candidate.frequency,
                occurrences = candidate.occurrenceCount,
                amountCents = candidate.amountCents?.let { split?.userShareCents(it)?.let(::abs) ?: it },
                totalCents = candidate.amountCents,
                approximate = candidate.amountIsVariable,
                update = candidate.action == DetectedTemplateAction.UPDATE,
                beforeCents = known[candidate.matchedTemplateId]?.let { item -> item.expectedAmountCents?.let(item::userOccurrenceAmountCents) },
                ended = candidate.suggestedStatus != TemplateStatus.ACTIVE,
            )
        }
    }

    /** Each on its own, so one that cannot be followed does not keep the others from it. */
    fun follow(input: FollowInput) {
        val failed = input.picked.map { detected[it].candidate }.mapNotNull { runCatching { items.follow(it) }.exceptionOrNull() }
        detected = emptyList()
        failed.firstOrNull()?.let { throw it }
    }

    private fun stored(id: String): TemplateSummary = requireNotNull(templates.getActive(id)) { "No such recurring item." }
}
