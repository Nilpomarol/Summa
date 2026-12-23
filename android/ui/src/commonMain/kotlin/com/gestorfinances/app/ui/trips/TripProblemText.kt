package com.gestorfinances.app.ui.trips

import com.gestorfinances.ui.resources.Res
import com.gestorfinances.ui.resources.movement_validation_account_required
import com.gestorfinances.ui.resources.trip_validation_date_order
import com.gestorfinances.ui.resources.trip_validation_end_date_invalid
import com.gestorfinances.ui.resources.trip_validation_name_required
import com.gestorfinances.ui.resources.trip_validation_start_date_invalid
import org.jetbrains.compose.resources.StringResource

val TripFormState.errorRes: StringResource?
    get() = when (problem) {
        null -> null
        TripProblem.TRIP_NAME_REQUIRED -> Res.string.trip_validation_name_required
        TripProblem.START_DATE_INVALID -> Res.string.trip_validation_start_date_invalid
        TripProblem.END_DATE_INVALID -> Res.string.trip_validation_end_date_invalid
        TripProblem.DATE_ORDER -> Res.string.trip_validation_date_order
        TripProblem.ACCOUNT_REQUIRED -> Res.string.movement_validation_account_required
    }
