package com.gestorfinances.app.ui.accounts

import com.gestorfinances.app.data.repository.AccountDraft
import com.gestorfinances.app.data.repository.AccountMemberDraft
import com.gestorfinances.app.data.repository.AccountOwnershipKind
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.AccountType
import com.gestorfinances.app.data.repository.PersonSummary
import com.gestorfinances.app.data.repository.SplitParticipantKind
import com.gestorfinances.app.ui.common.formatEuroInput
import com.gestorfinances.app.ui.common.parseEuroCents
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import kotlinx.serialization.Serializable

/** What keeps an account form from being saved; the interface words it. */
enum class AccountProblem {
    NAME_REQUIRED,
    STARTING_BALANCE_INVALID,
    LOW_BALANCE_INVALID,
    SHARED_MEMBERS,
    SHARED_PERCENTAGES,
    SHARED_HISTORY,
}

/** Identifies which field an account-form validation error belongs to. */
enum class AccountFormField {
    NAME,
    STARTING_BALANCE,
    LOW_BALANCE_THRESHOLD,
    OWNERSHIP,
    MEMBERS,
}

@Serializable
data class AccountFormState(
    val id: String? = null,
    val name: String = "",
    val startingBalance: String = "0",
    val type: AccountType = AccountType.BANK,
    val colorHex: String? = null,
    val iconKey: String? = null,
    val isDefault: Boolean = false,
    val displayOrder: Long = 0,
    val lowBalanceThreshold: String = "",
    val showAdvanced: Boolean = false,
    val ownershipKind: AccountOwnershipKind = AccountOwnershipKind.PERSONAL,
    val members: List<AccountMemberFormState> = emptyList(),
    /** Every member has the same part, worked out; otherwise the percentages are typed. */
    val equalShares: Boolean = true,
    /** With typed percentages, expenses are divided otherwise than the balance. */
    val separateExpenses: Boolean = false,
    /** An existing account's balance now, which ownership is a share of; null for a new account. */
    val currentBalanceCents: Long? = null,
    val problem: AccountProblem? = null,
    val errorField: AccountFormField? = null,
    val errorMessage: String? = null,
)

/** Someone who is, or could be, a member; the owner has no [personId]. */
@Serializable
data class AccountMemberFormState(
    val personId: String?,
    val name: String,
    val enabled: Boolean,
    val ownershipPercent: String,
    val defaultExpensePercent: String,
)

/** A new account goes after the others, and is the default one only when there is none. */
fun newAccountForm(accounts: List<AccountSummary>, people: List<PersonSummary>, colorHex: String): AccountFormState =
    AccountFormState(
        colorHex = colorHex,
        iconKey = defaultIconKeyForType(AccountType.BANK),
        isDefault = accounts.none { it.isDefault },
        displayOrder = (accounts.maxOfOrNull { it.displayOrder } ?: -1L) + 1L,
        members = defaultMemberForms(people),
    )

/** [defaultColorHex] is for an account that never had one. */
fun AccountSummary.toFormState(people: List<PersonSummary>, defaultColorHex: String): AccountFormState {
    // A personal account has no members yet: making it shared starts from the owner alone.
    val forms = if (members.isEmpty()) {
        defaultMemberForms(people)
    } else {
        val present = members.mapNotNull { it.personId }.toSet()
        members.map {
            AccountMemberFormState(
                personId = it.personId,
                name = it.personName.orEmpty(),
                enabled = true,
                ownershipPercent = it.ownershipBasisPoints.toPercentInput(),
                defaultExpensePercent = it.defaultExpenseBasisPoints.toPercentInput(),
            )
        } + people.filter { it.id !in present }.map { AccountMemberFormState(it.id, it.name, false, "0,00", "0,00") }
    }
    return AccountFormState(
        id = id,
        name = name,
        startingBalance = formatEuroInput(startingBalanceCents),
        type = type,
        colorHex = color ?: defaultColorHex,
        iconKey = icon ?: defaultIconKeyForType(type),
        isDefault = isDefault,
        displayOrder = displayOrder,
        lowBalanceThreshold = lowBalanceThresholdCents?.let(::formatEuroInput) ?: "",
        ownershipKind = ownershipKind,
        currentBalanceCents = currentBalanceCents,
        members = forms,
        equalShares = forms == forms.splitEqually(),
        separateExpenses = forms.any { it.enabled && it.ownershipPercent != it.defaultExpensePercent },
    )
}

/**
 * The form as the person left it in [next], one change on from this one, with what follows from that
 * change to its members: equal parts stay equal, and between two members what one has the other has not.
 */
fun AccountFormState.edited(next: AccountFormState): AccountFormState {
    val before = members.associateBy { it.personId }
    val index = next.members.indexOfFirst { it != before[it.personId] }
    val now = next.members.getOrNull(index)
    val was = now?.let { before[it.personId] }
    val changed = when {
        next.equalShares && !equalShares -> next.members.splitEqually()
        separateExpenses && !next.separateExpenses -> next.members.map { it.copy(defaultExpensePercent = it.ownershipPercent) }
        now == null -> next.members
        now.enabled != (was?.enabled ?: false) -> next.members.withMember(index, now.enabled, equal = next.equalShares)
        was != null && now.ownershipPercent != was.ownershipPercent ->
            next.members.withPercent(index, now.ownershipPercent, ownership = true, expenses = !next.separateExpenses)
        was != null && now.defaultExpensePercent != was.defaultExpensePercent ->
            next.members.withPercent(index, now.defaultExpensePercent, ownership = false, expenses = true)
        else -> next.members
    }
    // The icon goes with the type until another is chosen.
    val icon = if (next.type != type && next.iconKey == defaultIconKeyForType(type)) defaultIconKeyForType(next.type) else next.iconKey
    return next.copy(members = changed, iconKey = icon)
}

sealed interface AccountSave {
    data class Invalid(val problem: AccountProblem, val field: AccountFormField) : AccountSave
    data class Ready(val draft: AccountDraft) : AccountSave
}

/** Whether the form can be saved by what it says; [AccountRepository.save] knows the rest. */
fun AccountFormState.check(): AccountSave {
    val startingBalance = parseEuroCents(startingBalance, allowNegative = true)
    val threshold = lowBalanceThreshold.takeIf { it.isNotBlank() }?.let { parseEuroCents(it, allowNegative = true) }
    val shared = ownershipKind == AccountOwnershipKind.SHARED
    val memberDrafts = memberDraftsOrNull()
    return when {
        name.isBlank() -> AccountSave.Invalid(AccountProblem.NAME_REQUIRED, AccountFormField.NAME)
        startingBalance == null -> AccountSave.Invalid(AccountProblem.STARTING_BALANCE_INVALID, AccountFormField.STARTING_BALANCE)
        lowBalanceThreshold.isNotBlank() && threshold == null ->
            AccountSave.Invalid(AccountProblem.LOW_BALANCE_INVALID, AccountFormField.LOW_BALANCE_THRESHOLD)
        shared && members.count { it.enabled } < 2 -> AccountSave.Invalid(AccountProblem.SHARED_MEMBERS, AccountFormField.MEMBERS)
        memberDrafts == null -> AccountSave.Invalid(AccountProblem.SHARED_PERCENTAGES, AccountFormField.MEMBERS)
        else -> AccountSave.Ready(
            AccountDraft(
                id = id ?: UUID.randomUUID().toString(),
                name = name.trim(),
                startingBalanceCents = startingBalance,
                type = type,
                icon = iconKey,
                color = colorHex,
                isDefault = isDefault,
                displayOrder = displayOrder,
                lowBalanceThresholdCents = threshold,
                ownershipKind = ownershipKind,
                members = memberDrafts,
            ),
        )
    }
}

/**
 * Writes what [form] checked to, or answers why not: un-sharing is refused rather than silently
 * stranding the expenses and contributions that named the account as shared.
 */
fun AccountRepository.save(form: AccountFormState, draft: AccountDraft, at: String): AccountSave.Invalid? {
    if (form.id == null) {
        create(draft, createdAt = at)
        return null
    }
    if (draft.ownershipKind == AccountOwnershipKind.PERSONAL && hasSharedHistory(draft.id)) {
        return AccountSave.Invalid(AccountProblem.SHARED_HISTORY, AccountFormField.OWNERSHIP)
    }
    update(draft, updatedAt = at)
    return null
}

private fun AccountFormState.memberDraftsOrNull(): List<AccountMemberDraft>? {
    if (ownershipKind == AccountOwnershipKind.PERSONAL) return emptyList()
    val drafts = members.filter { it.enabled }.map { member ->
        AccountMemberDraft(
            participantKind = if (member.personId == null) SplitParticipantKind.USER else SplitParticipantKind.PERSON,
            personId = member.personId,
            ownershipBasisPoints = member.ownershipPercent.toBasisPointsOrNull() ?: return null,
            defaultExpenseBasisPoints = member.defaultExpensePercent.toBasisPointsOrNull() ?: return null,
        )
    }
    return drafts.takeIf {
        it.sumOf(AccountMemberDraft::ownershipBasisPoints) == 10_000L &&
            it.sumOf(AccountMemberDraft::defaultExpenseBasisPoints) == 10_000L
    }
}

private fun String.toBasisPointsOrNull(): Long? =
    runCatching {
        replace(',', '.').toBigDecimalOrNull()?.multiply(BigDecimal(100))
            ?.setScale(0, RoundingMode.UNNECESSARY)?.longValueExact()?.takeIf { it in 0..10_000 }
    }.getOrNull()

private fun Long.toPercentInput(): String = "%d,%02d".format(this / 100, this % 100)

/**
 * Basis-point total of one percentage column across the enabled members, or null when any of
 * them is unreadable. The form editor shows it live so 100% is reached before saving, not after.
 */
fun List<AccountMemberFormState>.basisPointTotal(
    column: (AccountMemberFormState) -> String,
): Long? = filter { it.enabled }
    .fold(0L) { total, member -> total + (column(member).toBasisPointsOrNull() ?: return null) }

/** Spreads 100% evenly over the enabled members, giving the leftover basis points to the first. */
fun List<AccountMemberFormState>.splitEqually(): List<AccountMemberFormState> {
    val enabledCount = count { it.enabled }
    if (enabledCount == 0) return this
    val share = 10_000L / enabledCount
    var leftover = 10_000L - share * enabledCount
    return map { member ->
        if (!member.enabled) return@map member
        val percent = (share + leftover).toPercentInput()
        leftover = 0L
        member.copy(ownershipPercent = percent, defaultExpensePercent = percent)
    }
}

/**
 * A percentage typed for the member at [index], into either column or both; between two members
 * the other takes the rest of the hundred.
 */
fun List<AccountMemberFormState>.withPercent(
    index: Int,
    value: String,
    ownership: Boolean,
    expenses: Boolean,
): List<AccountMemberFormState> {
    fun AccountMemberFormState.set(percent: String) = copy(
        ownershipPercent = if (ownership) percent else ownershipPercent,
        defaultExpensePercent = if (expenses) percent else defaultExpensePercent,
    )
    val enabled = indices.filter { this[it].enabled }
    val other = enabled.singleOrNull { it != index }?.takeIf { enabled.size == 2 }
    val rest = value.toBasisPointsOrNull()?.let { (10_000L - it).toPercentInput() }
    return mapIndexed { i, member ->
        when {
            i == index -> member.set(value)
            i == other && rest != null -> member.set(rest)
            else -> member
        }
    }
}

/**
 * The member at [index] in or out of the account. With [equal] parts the hundred is shared out
 * evenly again; with typed percentages the others keep theirs and the totals say what is off.
 */
fun List<AccountMemberFormState>.withMember(index: Int, enabled: Boolean, equal: Boolean): List<AccountMemberFormState> =
    mapIndexed { i, member ->
        if (i == index) member.copy(enabled = enabled, ownershipPercent = "0,00", defaultExpensePercent = "0,00") else member
    }.let { if (equal) it.splitEqually() else it }

/** Making an account shared makes nobody a member: the owner chooses who is, then how to split. */
fun defaultMemberForms(people: List<PersonSummary>): List<AccountMemberFormState> =
    listOf(AccountMemberFormState(null, "", true, "100,00", "100,00")) +
        people.map { AccountMemberFormState(it.id, it.name, false, "0,00", "0,00") }

private fun defaultIconKeyForType(type: AccountType): String =
    when (type) {
        AccountType.BANK -> "account_balance"
        AccountType.CASH -> "payments"
        AccountType.SAVINGS -> "savings"
        AccountType.INVESTMENT -> "trending_up"
        AccountType.OTHER -> "wallet"
    }
