package com.gestorfinances.app.ui.movements

import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.domain.rules.RecurringAdvancer
import com.gestorfinances.app.domain.rules.toRecurrenceRule
import java.time.Instant
import java.time.LocalDate

/** A recurring item's due date taken back to the movement being deleted, as the item was when that was offered. */
data class DueDateRewind(val templateId: String, val nextDueDate: String, val templateUpdatedAt: String)

/** A deletion done, with what bringing it back takes. */
class DeletedMovements(
    internal val movements: List<MovementSummary>,
    internal val deletedAt: String,
    internal val rewind: DueDateRewind?,
)

/** Deletes movements recoverably, for the phone and the desktop alike, and brings them back. */
class MovementDeletion(
    private val movementRepository: MovementRepository,
    private val accountRepository: AccountRepository,
    private val templateRepository: TemplateRepository?,
) {
    /**
     * Offered only when [movement] is provably the immediate prior occurrence of a still-ACTIVE
     * item: its due date can then go back to this movement's. Paused and ended items are left out:
     * their due date isn't in play, so silently rewinding it would be confusing, not useful.
     */
    fun rewindOf(movement: MovementSummary): DueDateRewind? =
        movement.templateId?.let { templateRepository?.getActive(it) }
            ?.takeIf { template ->
                template.status == TemplateStatus.ACTIVE &&
                    RecurringAdvancer.isImmediatePriorOccurrence(
                        template.toRecurrenceRule(),
                        LocalDate.parse(movement.date),
                        LocalDate.parse(template.nextDueDate),
                    )
            }
            ?.let { DueDateRewind(it.id, it.nextDueDate, it.updatedAt) }

    /** [rewind] is a choice about one occurrence, so it goes with deleting that movement alone. */
    fun delete(movements: List<MovementSummary>, rewind: DueDateRewind? = null): DeletedMovements {
        val now = Instant.now().toString()
        movementRepository.runInTransaction {
            movements.forEach { movement ->
                if (movement.type == MovementType.CONTRIBUTION) {
                    accountRepository.archiveContribution(movement.id, archivedAt = now)
                } else {
                    movementRepository.archive(movement.id, archivedAt = now)
                }
            }
            if (rewind != null) {
                val rewound = requireNotNull(templateRepository).updateCursorIfUnchanged(
                    id = rewind.templateId,
                    expectedDueDate = rewind.nextDueDate,
                    expectedUpdatedAt = rewind.templateUpdatedAt,
                    nextDueDate = movements.single().date,
                    updatedAt = now,
                )
                check(rewound) { "Schedule changed during deletion" }
            }
        }
        return DeletedMovements(movements, now, rewind)
    }

    /** A due date that moved on since the deletion stays where it is. */
    fun undo(deleted: DeletedMovements) {
        val restoredAt = Instant.now().toString()
        movementRepository.runInTransaction {
            deleted.movements.forEach { movement ->
                if (movement.type == MovementType.CONTRIBUTION) {
                    accountRepository.restoreContribution(movement.id, deleted.deletedAt, restoredAt)
                } else {
                    movementRepository.restore(movement.id, deleted.deletedAt, restoredAt)
                }
            }
            deleted.rewind?.let { rewind ->
                requireNotNull(templateRepository).updateCursorIfUnchanged(
                    id = rewind.templateId,
                    expectedDueDate = deleted.movements.single().date,
                    expectedUpdatedAt = deleted.deletedAt,
                    nextDueDate = rewind.nextDueDate,
                    updatedAt = restoredAt,
                )
            }
        }
    }
}
