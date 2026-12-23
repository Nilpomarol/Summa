package com.gestorfinances.app.ui.tags

import com.gestorfinances.ui.resources.Res
import com.gestorfinances.ui.resources.tag_validation_name_required
import com.gestorfinances.ui.resources.tag_validation_scope_exclusive
import com.gestorfinances.ui.resources.tag_validation_trip_required
import org.jetbrains.compose.resources.StringResource

val TagFormState.errorRes: StringResource?
    get() = when (problem) {
        null -> null
        TagProblem.TAG_NAME_REQUIRED -> Res.string.tag_validation_name_required
        TagProblem.TAG_TRIP_REQUIRED -> Res.string.tag_validation_trip_required
        TagProblem.TAG_SCOPE_EXCLUSIVE -> Res.string.tag_validation_scope_exclusive
    }
