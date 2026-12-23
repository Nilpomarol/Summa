package com.gestorfinances.desktop

import com.gestorfinances.app.data.backup.BackupException
import com.gestorfinances.app.data.backup.BackupValidationError
import com.gestorfinances.app.data.repository.DefaultCategory
import java.io.File
import java.io.IOException
import kotlinx.serialization.Serializable

/**
 * What the interface has before it: the data (`READY`), none yet (`FIRST`), or a file that does not
 * open, because a later Summa wrote it (`NEWER`) or for what [detail] says (`BROKEN`).
 */
@Serializable
data class StartView(
    val state: String,
    val detail: String? = null,
    val databaseFile: String,
    /** The backups to go back to, for a file that does not open. */
    val copies: List<BackupCopy> = emptyList(),
)

/** The first account, and the names of the categories to start with. */
@Serializable
data class FirstInput(val name: String, val startingBalance: String, val color: String, val categories: Map<DefaultCategory, String>)

/** Puts a backup where [file], which cannot be opened, is; that one is kept beside it under another name. */
class Rescue(private val file: File) : Restoring {
    private val ready = File(file.absoluteFile.parentFile, "rescue.gfbackup")

    override fun prepareRestore(input: RestoreInput): RestoreView {
        discardRestore()
        return input.checked(SettingsBook.backupFolder(file)) { source ->
            try {
                DesktopDatabase.check(source).also { source.copyTo(ready) }
            } catch (error: IOException) {
                throw BackupException(BackupValidationError.UNREADABLE, error)
            }
        }
    }

    override fun discardRestore() {
        ready.delete()
    }

    override fun restore(): Outcome {
        require(ready.exists()) { "No backup was made ready." }
        return try {
            DesktopDatabase.restoreOver(file.absoluteFile, ready)
            Outcome()
        } catch (error: Exception) {
            error.printStackTrace()
            Outcome("BACKUP_RESTORE_APPLY_FAILED")
        } finally {
            discardRestore()
        }
    }
}
