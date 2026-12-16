package com.gestorfinances.app.ui.common

/** The host publishes the change once, after undo reports a successful write. */
typealias DeleteUndoHandler = (undo: suspend () -> Boolean) -> Unit
