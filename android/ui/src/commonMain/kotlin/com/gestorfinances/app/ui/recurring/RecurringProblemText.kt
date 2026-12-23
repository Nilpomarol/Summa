package com.gestorfinances.app.ui.recurring

import com.gestorfinances.app.ui.movements.text
import org.jetbrains.compose.resources.StringResource

val TemplateFormState.errorRes: StringResource? get() = problem?.text
val ConfirmPromptState.errorRes: StringResource? get() = problem?.text
