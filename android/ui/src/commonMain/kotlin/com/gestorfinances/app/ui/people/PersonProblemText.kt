package com.gestorfinances.app.ui.people

import com.gestorfinances.app.ui.movements.MovementProblem
import com.gestorfinances.app.ui.movements.text
import com.gestorfinances.ui.resources.Res
import com.gestorfinances.ui.resources.person_validation_name_required
import com.gestorfinances.ui.resources.settlement_validation_account_required
import org.jetbrains.compose.resources.StringResource

val PersonFormState.errorRes: StringResource?
    get() = when (problem) {
        null -> null
        PersonProblem.PERSON_NAME_REQUIRED -> Res.string.person_validation_name_required
    }

val SettlementFormState.errorRes: StringResource?
    get() = if (problem == MovementProblem.ACCOUNT_REQUIRED) Res.string.settlement_validation_account_required else problem?.text
