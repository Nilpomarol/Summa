package com.gestorfinances.app.ui.accounts

import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AccountSummary
import com.gestorfinances.app.data.repository.GoalRepository
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.data.repository.TemplateStatus
import java.time.Instant

data class AccountArchiveCandidate(
    val account: AccountSummary,
    val activeTemplateCount: Int,
    /** Goals holding money in the account (or dedicated to it); they keep counting it once archived. */
    val goalNames: List<String> = emptyList(),
)

/** An account gone, with what bringing it back takes. */
class ArchivedAccount(
    internal val accountId: String,
    internal val deletedAt: String,
    internal val wasDefault: Boolean,
    internal val pausedTemplateIds: List<String>,
)

/** Takes an account out of use, its recurring items paused with it, for the phone and the desktop alike, and brings it back. */
class AccountArchiving(
    private val accountRepository: AccountRepository,
    private val movementRepository: MovementRepository,
    private val templateRepository: TemplateRepository,
    private val goalRepository: GoalRepository,
) {
    private fun activeTemplateIds(accountId: String): List<String> =
        templateRepository.listActive()
            .filter { it.status == TemplateStatus.ACTIVE && (it.accountId == accountId || it.destAccountId == accountId) }
            .map { it.id }

    /** What going takes with it, to be told before it is confirmed. */
    fun candidate(account: AccountSummary): AccountArchiveCandidate =
        AccountArchiveCandidate(
            account = account,
            activeTemplateCount = activeTemplateIds(account.id).size,
            goalNames = goalRepository.accountGoalReservations(account.id).map { it.name }.distinct(),
        )

    fun archive(account: AccountSummary): ArchivedAccount {
        val now = Instant.now().toString()
        val paused = activeTemplateIds(account.id)
        movementRepository.runInTransaction {
            paused.forEach { templateRepository.setStatus(it, TemplateStatus.PAUSED, updatedAt = now) }
            accountRepository.archive(account.id, archivedAt = now)
        }
        return ArchivedAccount(account.id, now, account.isDefault, paused)
    }

    fun undo(archived: ArchivedAccount) {
        val restoredAt = Instant.now().toString()
        movementRepository.runInTransaction {
            accountRepository.restore(
                id = archived.accountId,
                deletedAt = archived.deletedAt,
                restoredAt = restoredAt,
                wasDefault = archived.wasDefault,
            )
            archived.pausedTemplateIds.forEach {
                templateRepository.restoreActiveStatusAfterDelete(id = it, deletedAt = archived.deletedAt, restoredAt = restoredAt)
            }
        }
    }
}
