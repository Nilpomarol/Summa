package com.gestorfinances.app.ui.categories

import com.gestorfinances.ui.resources.Res
import com.gestorfinances.ui.resources.category_validation_name_required
import com.gestorfinances.ui.resources.category_validation_parent_has_children
import com.gestorfinances.ui.resources.category_validation_parent_invalid
import org.jetbrains.compose.resources.StringResource

val CategoryFormState.errorRes: StringResource?
    get() = when (problem) {
        null -> null
        CategoryProblem.CATEGORY_NAME_REQUIRED -> Res.string.category_validation_name_required
        CategoryProblem.PARENT_INVALID -> Res.string.category_validation_parent_invalid
        CategoryProblem.PARENT_HAS_CHILDREN -> Res.string.category_validation_parent_has_children
    }
