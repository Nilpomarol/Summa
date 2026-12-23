package com.gestorfinances.desktop

import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.PersonBalanceItem
import com.gestorfinances.app.data.repository.PersonBalanceItemType
import com.gestorfinances.app.data.repository.PersonRepository
import com.gestorfinances.app.data.repository.PersonSummary
import com.gestorfinances.app.data.repository.SettlementDirection
import com.gestorfinances.app.domain.rules.SettlementScope
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.parseEuroCents
import com.gestorfinances.app.ui.common.parseIsoDateOrNull
import com.gestorfinances.app.ui.people.PersonDebtMessage
import com.gestorfinances.app.ui.people.PersonFormState
import com.gestorfinances.app.ui.people.PersonSave
import com.gestorfinances.app.ui.people.SettlementFormState
import com.gestorfinances.app.ui.people.SettlementSave
import com.gestorfinances.app.ui.people.buildPersonDebtMessage
import com.gestorfinances.app.ui.people.check
import com.gestorfinances.app.ui.people.save
import com.gestorfinances.app.ui.people.settlementForm
import com.gestorfinances.app.ui.people.toFormState
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.serialization.Serializable

// What crosses to the interface, which mirrors these in desktop/src/data/api.ts.

/** What they owe the owner, or the owner them when negative, and what it is of. */
@Serializable
data class PersonRow(
    val id: String,
    val name: String,
    val color: String?,
    val notes: String?,
    val balanceCents: Long,
    val lastDate: String?,
    val entries: Int,
    val pending: List<PendingItem>,
    /** Paid ahead, for any debt and for recurring ones only, with the balance's sign. */
    val creditCents: Long,
    val recurringCreditCents: Long,
)

/** What others owe and what the owner does, both positive. */
@Serializable
data class PeopleView(val owedCents: Long, val owesCents: Long, val people: List<PersonRow>)

/** What the movement [id] did to the balance and what it left, unless they do not add up to it. */
@Serializable
data class PersonEntry(val id: String, val deltaCents: Long, val balanceCents: Long?)

/** Something not yet settled, or only in part. Its amounts have the balance's sign: with one person there can be some owed each way. */
@Serializable
data class PendingItem(val id: String, val type: PersonBalanceItemType, val title: String?, val date: String, val remainingCents: Long, val totalCents: Long)

@Serializable
data class PersonDetail(val entries: List<PersonEntry>)

/** The form of a payment, with the [color] of who it is with, and what is [pending] without it. */
@Serializable
data class SettlementView(val form: SettlementFormState, val color: String?, val pending: List<PendingItem>)

/** How much of what is pending in [id] a payment settles, positive. */
@Serializable
data class Covered(val id: String, val cents: Long)

/** What a payment would do: [leftCents] is still pending after it, or paid over it when negative. [recurringCents] is what a payment for recurring debt only could settle. */
@Serializable
data class CoverView(val covered: List<Covered>, val leftCents: Long, val recurringCents: Long)

/** What the interface asks about people, answered by the rules of `:core`. [undoing] is the ledger's. */
class PersonBook(database: GestorDatabase, private val undoing: ArrayDeque<() -> Unit>) {
    private val people = PersonRepository(database.peopleQueries)
    private val accounts = AccountRepository(database.accountsQueries, database.sharedAccountsQueries)
    private val movements = MovementRepository(database.movementsQueries, database.splitsQueries)

    fun view(): PeopleView {
        val all = people.listActive()
        return PeopleView(
            owedCents = all.sumOf { it.balanceCents.coerceAtLeast(0L) },
            owesCents = -all.sumOf { it.balanceCents.coerceAtMost(0L) },
            people = all.map {
                val items = people.balanceItemsForPerson(it.id)
                val message = buildPersonDebtMessage(items, it.balanceCents)
                PersonRow(
                    id = it.id,
                    name = it.name,
                    color = it.color,
                    notes = it.notes,
                    balanceCents = it.balanceCents,
                    lastDate = items.maxOfOrNull { item -> item.date },
                    entries = items.size,
                    pending = message.pending(),
                    creditCents = message.creditAllCents,
                    recurringCreditCents = message.creditRecurringCents,
                )
            },
        )
    }

    fun detail(id: String): PersonDetail {
        val person = stored(id)
        return PersonDetail(entriesOf(person, people.balanceItemsForPerson(id)))
    }

    /** Newest first. A balance after each one that did not add up would be worse than none. */
    private fun entriesOf(person: PersonSummary, items: List<PersonBalanceItem>): List<PersonEntry> {
        val recorded = movements.listActive().associate { it.id to it.createdAt }
        val known = items.filter { it.sourceId in recorded }.sortedWith(compareByDescending<PersonBalanceItem> { it.date }.thenByDescending { recorded[it.sourceId] })
        var balance = person.balanceCents.takeIf { left -> left == known.sumOf { it.effectCents } }
        return known.map { item -> PersonEntry(item.sourceId, item.effectCents, balance).also { balance = balance?.minus(item.effectCents) } }
    }

    /** The form of the person, or of a new one. */
    fun open(id: String?): PersonFormState = id?.let { stored(it).toFormState() } ?: PersonFormState()

    fun save(form: PersonFormState): Outcome = when (val save = form.check()) {
        is PersonSave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
        is PersonSave.Ready -> Outcome().also { people.save(form, save.draft, now()) }
    }

    fun openSettlement(id: String): SettlementView {
        val person = stored(id)
        val form = requireNotNull(person.settlementForm(accounts.listActive(), LocalDate.now())) { "Nothing is pending with them." }
        return SettlementView(form, person.color, buildPersonDebtMessage(people.balanceItemsForPerson(id), person.balanceCents).pending())
    }

    /** The form of the settlement [id], to correct it. */
    fun correctSettlement(id: String): SettlementView {
        val movement = requireNotNull(movements.getActive(id)?.takeIf { it.type == MovementType.SETTLEMENT }) { "No such settlement." }
        val person = stored(movements.peopleByMovement().getValue(id).single().id)
        val items = people.balanceItemsForPerson(person.id)
        val recorded = items.single { it.sourceId == id }
        val direction = if (recorded.type == PersonBalanceItemType.SETTLEMENT_IN) SettlementDirection.PERSON_TO_USER else SettlementDirection.USER_TO_PERSON
        val without = person.balanceCents - recorded.effectCents
        val form = SettlementFormState(
            id = id,
            personId = person.id,
            personName = person.name,
            outstandingCents = without.owed(direction).coerceAtLeast(0L),
            direction = direction,
            scope = recorded.scope ?: SettlementScope.ALL,
            amount = formatEuroInput(movement.amountCents),
            accountId = movement.accountId,
            date = movement.date,
            notes = movement.notes.orEmpty(),
        )
        return SettlementView(form, person.color, buildPersonDebtMessage(items - recorded, without).pending())
    }

    /** What the payment in [form] would settle if it were saved, by the rules that will explain the balance then. An amount or a date that cannot be read settles nothing. */
    fun cover(form: SettlementFormState): CoverView {
        val person = stored(form.personId)
        val all = people.balanceItemsForPerson(person.id)
        // The one being corrected is not there while it is.
        val recorded = all.find { it.sourceId == form.id }
        val items = all.filter { it != recorded }
        val balance = person.balanceCents - (recorded?.effectCents ?: 0L)
        val cents = parseEuroCents(form.amount, allowNegative = false)?.takeIf { it > 0L && parseIsoDateOrNull(form.date.trim()) != null } ?: 0L
        val inward = form.direction == SettlementDirection.PERSON_TO_USER
        val payment = PersonBalanceItem(
            sourceId = "",
            type = if (inward) PersonBalanceItemType.SETTLEMENT_IN else PersonBalanceItemType.SETTLEMENT_OUT,
            date = form.date.trim(),
            title = null,
            categoryId = null,
            categoryName = null,
            effectCents = if (inward) -cents else cents,
            isRecurring = false,
            scope = form.scope,
        )
        val before = buildPersonDebtMessage(items, balance).residuals
        val after = if (cents == 0L) before else buildPersonDebtMessage(if (recorded == null) items + payment else all.map { if (it == recorded) payment else it }, balance + payment.effectCents).residuals
        val left = after.associate { it.item.sourceId to abs(it.remainingCents) }
        return CoverView(
            covered = before.map { Covered(it.item.sourceId, abs(it.remainingCents) - (left[it.item.sourceId] ?: 0L)) },
            leftCents = balance.owed(form.direction) - cents,
            recurringCents = before.filter { it.item.isRecurring && it.remainingCents > 0L == inward }.sumOf { abs(it.remainingCents) },
        )
    }

    fun save(form: SettlementFormState): Outcome = when (val save = form.check(accounts.listActive())) {
        is SettlementSave.Invalid -> Outcome(problem = save.problem.name, field = save.field.name)
        is SettlementSave.Ready -> Outcome().also {
            if (form.id == null) movements.createSettlement(save.draft, createdAt = now()) else movements.updateSettlement(save.draft, updatedAt = now())
        }
    }

    fun archive(id: String) {
        stored(id)
        val at = now()
        people.archive(id, archivedAt = at)
        undoing.addLast { people.restore(id, deletedAt = at, restoredAt = now()) }
    }

    private fun stored(id: String): PersonSummary = requireNotNull(people.getActive(id)) { "No such person." }
}

private fun PersonDebtMessage.pending() = residuals.map { (item, remaining) -> PendingItem(item.sourceId, item.type, item.title, item.date, remaining, item.effectCents) }

/** What a balance comes to for who pays in this [direction]: negative when it is the other who owes. */
private fun Long.owed(direction: SettlementDirection) = if (direction == SettlementDirection.PERSON_TO_USER) this else -this
