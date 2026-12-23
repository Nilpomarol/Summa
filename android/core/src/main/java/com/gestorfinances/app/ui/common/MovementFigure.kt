package com.gestorfinances.app.ui.common

import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.SettlementDirection

fun MovementSummary.signedAmountCents(): Long =
    when (type) {
        MovementType.EXPENSE -> -netAmountCents
        MovementType.SETTLEMENT ->
            if (settlementDirection == SettlementDirection.USER_TO_PERSON) -amountCents else amountCents
        else -> amountCents
    }

/**
 * The figure a list leads with: the owner's own part of what is shared or of what somebody else
 * paid (nothing, if they had none), and the whole of anything else. What leaves is negative.
 */
fun MovementSummary.ownerFigureCents(): Long = when {
    paidByPerson -> -netUserShareCents.coerceAtLeast(0L)
    isShared && type == MovementType.INCOME -> userShareCents
    isShared && type == MovementType.EXPENSE -> -netUserShareCents
    else -> signedAmountCents()
}
