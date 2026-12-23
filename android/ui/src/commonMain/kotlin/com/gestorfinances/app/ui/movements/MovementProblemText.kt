package com.gestorfinances.app.ui.movements

import com.gestorfinances.ui.resources.Res
import com.gestorfinances.ui.resources.movement_validation_account_required
import com.gestorfinances.ui.resources.movement_validation_amount_positive
import com.gestorfinances.ui.resources.movement_validation_amount_required
import com.gestorfinances.ui.resources.movement_validation_category_invalid
import com.gestorfinances.ui.resources.movement_validation_context_required
import com.gestorfinances.ui.resources.movement_validation_date_invalid
import com.gestorfinances.ui.resources.movement_validation_date_required
import com.gestorfinances.ui.resources.movement_validation_destination_required
import com.gestorfinances.ui.resources.movement_validation_income_owner
import com.gestorfinances.ui.resources.movement_validation_preserved_payer_amount
import com.gestorfinances.ui.resources.movement_validation_refunded_expense_type
import com.gestorfinances.ui.resources.movement_validation_shared_transfer
import com.gestorfinances.ui.resources.movement_validation_transfer_same_account
import com.gestorfinances.ui.resources.refund_validation_actual_over
import com.gestorfinances.ui.resources.settlement_validation_person_required
import com.gestorfinances.ui.resources.split_validation_participant_required
import com.gestorfinances.ui.resources.split_validation_payer_required
import com.gestorfinances.ui.resources.split_validation_reconcile
import com.gestorfinances.ui.resources.split_validation_total_positive
import com.gestorfinances.ui.resources.tag_validation_trip_required
import com.gestorfinances.ui.resources.template_validation_allocation_kept
import com.gestorfinances.ui.resources.template_validation_amount_required
import com.gestorfinances.ui.resources.template_validation_anchor_invalid
import com.gestorfinances.ui.resources.template_validation_date_flex_invalid
import com.gestorfinances.ui.resources.template_validation_interval_required
import com.gestorfinances.ui.resources.template_validation_person_required
import org.jetbrains.compose.resources.StringResource

val MovementFormState.errorRes: StringResource? get() = problem?.text
val RefundFormState.errorRes: StringResource? get() = problem?.text
val SplitEditorCalculation.errorRes: StringResource? get() = problem?.text

internal val MovementProblem.text: StringResource
    get() = when (this) {
        MovementProblem.AMOUNT_REQUIRED -> Res.string.movement_validation_amount_required
        MovementProblem.AMOUNT_POSITIVE -> Res.string.movement_validation_amount_positive
        MovementProblem.DATE_REQUIRED -> Res.string.movement_validation_date_required
        MovementProblem.DATE_INVALID -> Res.string.movement_validation_date_invalid
        MovementProblem.TYPE_WITHOUT_FORM -> Res.string.movement_validation_context_required
        MovementProblem.REFUNDED_EXPENSE_TYPE -> Res.string.movement_validation_refunded_expense_type
        MovementProblem.PERSON_REQUIRED -> Res.string.settlement_validation_person_required
        MovementProblem.PRESERVED_PAYER_AMOUNT -> Res.string.movement_validation_preserved_payer_amount
        MovementProblem.ACCOUNT_REQUIRED -> Res.string.movement_validation_account_required
        MovementProblem.DESTINATION_REQUIRED -> Res.string.movement_validation_destination_required
        MovementProblem.TRANSFER_SAME_ACCOUNT -> Res.string.movement_validation_transfer_same_account
        MovementProblem.SHARED_TRANSFER -> Res.string.movement_validation_shared_transfer
        MovementProblem.CATEGORY_INVALID -> Res.string.movement_validation_category_invalid
        MovementProblem.TAG_NEEDS_TRIP -> Res.string.tag_validation_trip_required
        MovementProblem.INCOME_OWNER -> Res.string.movement_validation_income_owner
        MovementProblem.SPLIT_TOTAL -> Res.string.split_validation_total_positive
        MovementProblem.SPLIT_PARTICIPANT -> Res.string.split_validation_participant_required
        MovementProblem.SPLIT_PAYER -> Res.string.split_validation_payer_required
        MovementProblem.SPLIT_RECONCILE -> Res.string.split_validation_reconcile
        MovementProblem.REFUND_ACTUAL_OVER -> Res.string.refund_validation_actual_over
        MovementProblem.AMOUNT_OR_VARIABLE -> Res.string.template_validation_amount_required
        MovementProblem.ALLOCATION_KEPT -> Res.string.template_validation_allocation_kept
        MovementProblem.SETTLEMENT_PERSON -> Res.string.template_validation_person_required
        MovementProblem.SCHEDULE_DAY -> Res.string.template_validation_anchor_invalid
        MovementProblem.SCHEDULE_INTERVAL -> Res.string.template_validation_interval_required
        MovementProblem.SCHEDULE_MARGIN -> Res.string.template_validation_date_flex_invalid
    }
