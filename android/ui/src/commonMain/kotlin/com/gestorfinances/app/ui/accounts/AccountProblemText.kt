package com.gestorfinances.app.ui.accounts

import com.gestorfinances.app.ui.movements.text
import com.gestorfinances.ui.resources.Res
import com.gestorfinances.ui.resources.account_validation_low_balance_invalid
import com.gestorfinances.ui.resources.account_validation_name_required
import com.gestorfinances.ui.resources.account_validation_shared_history
import com.gestorfinances.ui.resources.account_validation_shared_members
import com.gestorfinances.ui.resources.account_validation_shared_percentages
import com.gestorfinances.ui.resources.account_validation_starting_balance_invalid
import org.jetbrains.compose.resources.StringResource

val AccountFormState.errorRes: StringResource? get() = problem?.text
val ContributionFormState.errorRes: StringResource? get() = problem?.text

private val AccountProblem.text: StringResource
    get() = when (this) {
        AccountProblem.NAME_REQUIRED -> Res.string.account_validation_name_required
        AccountProblem.STARTING_BALANCE_INVALID -> Res.string.account_validation_starting_balance_invalid
        AccountProblem.LOW_BALANCE_INVALID -> Res.string.account_validation_low_balance_invalid
        AccountProblem.SHARED_MEMBERS -> Res.string.account_validation_shared_members
        AccountProblem.SHARED_PERCENTAGES -> Res.string.account_validation_shared_percentages
        AccountProblem.SHARED_HISTORY -> Res.string.account_validation_shared_history
    }
