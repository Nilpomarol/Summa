package com.gestorfinances.app.ui.goals

import com.gestorfinances.ui.resources.Res
import com.gestorfinances.ui.resources.goal_funding_conflict
import com.gestorfinances.ui.resources.goal_validation_account_required
import com.gestorfinances.ui.resources.goal_validation_allocation_nonzero
import com.gestorfinances.ui.resources.goal_validation_date_required
import com.gestorfinances.ui.resources.goal_validation_name_required
import com.gestorfinances.ui.resources.goal_validation_release_too_large
import com.gestorfinances.ui.resources.goal_validation_target_positive
import org.jetbrains.compose.resources.StringResource

val GoalFormState.errorRes: StringResource? get() = problem?.text
val AllocationFormState.errorRes: StringResource? get() = problem?.text

private val GoalProblem.text: StringResource
    get() = when (this) {
        GoalProblem.GOAL_NAME_REQUIRED -> Res.string.goal_validation_name_required
        GoalProblem.GOAL_TARGET_POSITIVE -> Res.string.goal_validation_target_positive
        GoalProblem.GOAL_ACCOUNT_REQUIRED -> Res.string.goal_validation_account_required
        GoalProblem.GOAL_FUNDING_CONFLICT -> Res.string.goal_funding_conflict
        GoalProblem.ALLOCATION_AMOUNT -> Res.string.goal_validation_allocation_nonzero
        GoalProblem.ALLOCATION_DATE -> Res.string.goal_validation_date_required
        GoalProblem.RELEASE_TOO_LARGE -> Res.string.goal_validation_release_too_large
    }
