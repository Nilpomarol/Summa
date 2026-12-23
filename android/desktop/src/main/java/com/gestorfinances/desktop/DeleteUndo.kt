package com.gestorfinances.desktop

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.gestorfinances.app.data.FinancialDataRevision
import com.gestorfinances.app.ui.common.DeleteUndoHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What was deleted from the window and can still come back: each deletion is offered back in a
 * message for a while, and by Ctrl+Z, newest first, for as long as the window is open.
 */
internal class DeleteUndo(
    private val scope: CoroutineScope,
    private val host: SnackbarHostState,
    private val revision: FinancialDataRevision,
    private val deletedMessage: String,
    private val undoLabel: String,
) {
    private val pending = ArrayDeque<suspend () -> Boolean>()
    private var messages by mutableIntStateOf(0)

    /** While a message offers something back: no dialog should open over it on its own. */
    val showing: Boolean get() = messages > 0

    fun offer(undo: suspend () -> Boolean, message: String = deletedMessage) {
        pending.addLast(undo)
        scope.launch {
            messages++
            try {
                host.currentSnackbarData?.dismiss()
                val result = host.showSnackbar(message, actionLabel = undoLabel, withDismissAction = true, duration = SnackbarDuration.Long)
                if (result == SnackbarResult.ActionPerformed) run(undo)
            } finally {
                messages--
            }
        }
    }

    /** Brings the last deletion back; false when there is none. */
    fun undoLast(): Boolean {
        val undo = pending.lastOrNull() ?: return false
        host.currentSnackbarData?.dismiss()
        run(undo)
        return true
    }

    private fun run(undo: suspend () -> Boolean) {
        // Only once, whichever of the message and the keys came first.
        if (pending.remove(undo)) scope.launch { revision.applyUndo(undo) }
    }
}

/** What a page's delete dialog hands its undo to. */
internal val LocalDeleteUndo = staticCompositionLocalOf<DeleteUndoHandler> { {} }
