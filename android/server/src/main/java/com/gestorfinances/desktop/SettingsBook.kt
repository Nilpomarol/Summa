package com.gestorfinances.desktop

import com.gestorfinances.app.data.backup.BackupException
import com.gestorfinances.app.data.backup.BackupMetadata
import com.gestorfinances.app.data.backup.PendingBackupRestore
import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.domain.rules.PaceObservation
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.Properties
import java.util.UUID
import java.util.prefs.Preferences
import kotlinx.serialization.Serializable

@Serializable
data class SettingsView(
    val backupFolder: String?,
    val backupOnClose: Boolean,
    /** The last backup's instant, and how many days ago it was. */
    val lastBackupAt: String?,
    val lastBackupDays: Int?,
    /** There is none, or it is too old to count on. */
    val backupDue: Boolean,
    /** The last one made on closing could not be written. */
    val backupFailed: Boolean,
    val databaseFile: String,
    /** Where a restore leaves what it replaces. */
    val safetyCopy: String,
    val schemaVersion: Int,
    /** The backups in the folder, the newest first; none while it cannot be reached. */
    val copies: List<BackupCopy>,
)

/** One of this computer's backups: its file's name, when it was made and its size. */
@Serializable
data class BackupCopy(val name: String, val at: String, val bytes: Long)

@Serializable
data class PickedFolder(val folder: String?)

@Serializable
data class BackupChoice(val folder: String, val onClose: Boolean)

/** A backup just made, by its file's name, or why there is none. */
@Serializable
data class BackupOutcome(val problem: String? = null, val file: String? = null)

/** One of the backups in the folder, by its [name], or any other file as the interface read it: [content] in base 64, and when it last changed. */
@Serializable
data class RestoreInput(val name: String, val modifiedMillis: Long = 0, val content: String? = null) {
    /** What [check] makes of the file it speaks of: one in [folder], or its content for as long as it is being checked. */
    fun checked(folder: File?, check: (File) -> BackupMetadata): RestoreView {
        val dir = Files.createTempDirectory("summa-restore").toFile()
        return try {
            RestoreView(at = check(source(folder, dir)).createdAtUtc.toString())
        } catch (error: BackupException) {
            RestoreView(problem = "BACKUP_${error.reason.name}")
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun source(folder: File?, dir: File): File {
        // Only the name, wherever it claims to be.
        val name = File(name).name
        return if (content == null) File(requireNotNull(folder) { "No folder was chosen." }, name) else File(dir, name).also {
            it.writeBytes(Base64.getDecoder().decode(content))
            it.setLastModified(modifiedMillis)
        }
    }
}

/** A backup ready to replace the data once it is accepted and when it was made, or what is wrong with it. */
@Serializable
data class RestoreView(val problem: String? = null, val at: String? = null)

/** Going back to a backup: it is checked first, and replaces the data once accepted. */
interface Restoring {
    fun prepareRestore(input: RestoreInput): RestoreView
    fun discardRestore()
    fun restore(): Outcome
}

@Serializable
data class FolderInput(val backups: Boolean)

/**
 * What this computer remembers about the app, and the backups. It is kept in a file beside the
 * database, not in it, so a restore does not change it and each database has its own: the one for
 * development can never touch the real one's.
 */
class SettingsBook(private val db: DesktopDatabase) : Restoring {
    private val file = settingsFile(db.file)
    private val values = read(file)
    private var pending: PendingBackupRestore? = null

    private val folder: File? get() = values.getProperty(FOLDER)?.let(::File)
    private val onClose: Boolean get() = values.getProperty(ON_CLOSE) != "false"

    /** Since when the month's spending has been too fast; one day alone is not told. */
    var pace: PaceObservation?
        get() = values.getProperty(PACE)?.split('/')?.map(LocalDate::parse)?.let { (first, last) -> PaceObservation(first, last) }
        set(value) { if (value != pace) remember(PACE to value?.run { "$first/$last" }) }

    /** The code the phone was paired with; while there is one, the app listens for the phone. */
    var syncCode: String?
        get() = values.getProperty(SYNC_CODE)
        set(value) = remember(SYNC_CODE to value)

    /** Which computer this is to a phone paired with several; made once and kept. */
    val syncId: String
        get() = values.getProperty(SYNC_ID) ?: UUID.randomUUID().toString().take(8).also { remember(SYNC_ID to it) }

    var lastSyncAt: String?
        get() = values.getProperty(LAST_SYNC_AT)
        set(value) = remember(LAST_SYNC_AT to value)

    var keepListening: Boolean
        get() = values.getProperty(KEEP_LISTENING) != "false"
        set(value) = remember(KEEP_LISTENING to value.toString())

    /** The owner has been told, once, that closing the window leaves the app in the tray. */
    var trayTold: Boolean
        get() = values.getProperty(TRAY_TOLD) != null
        set(value) = remember(TRAY_TOLD to if (value) "true" else null)

    fun view(): SettingsView {
        val last = values.getProperty(LAST_AT)
        val days = last?.let { ChronoUnit.DAYS.between(Instant.parse(it).atZone(ZoneId.systemDefault()).toLocalDate(), LocalDate.now()).toInt() }
        return SettingsView(
            backupFolder = folder?.path,
            backupOnClose = onClose,
            lastBackupAt = last,
            lastBackupDays = days,
            backupDue = days == null || days >= STALE_BACKUP_DAYS,
            backupFailed = values.getProperty(FAILED) != null,
            databaseFile = db.file.absolutePath,
            safetyCopy = db.safetyCopy.absolutePath,
            schemaVersion = GestorDatabase.Schema.version.toInt(),
            copies = copiesIn(folder),
        )
    }

    /** The folder is made if it is not there; one that cannot be written in is refused now, not on the day it is needed. A new one gets its first backup at once. */
    fun choose(input: BackupChoice): Outcome {
        val chosen = File(input.folder.trim().removeSurrounding("\""))
        if (!chosen.isAbsolute) return Outcome("BACKUP_FOLDER_INVALID", "FOLDER")
        if (runCatching { chosen.mkdirs(); File.createTempFile("summa", null, chosen).delete() }.isFailure) return Outcome("BACKUP_FOLDER_UNAVAILABLE", "FOLDER")
        val before = folder
        remember(FOLDER to chosen.path, ON_CLOSE to input.onClose.toString())
        val problem = if (chosen == before) null else backUp().problem
        return if (problem == null) Outcome() else Outcome(problem, "FOLDER")
    }

    fun backUp(): BackupOutcome {
        val target = folder ?: return BackupOutcome("BACKUP_FOLDER_INVALID")
        val now = Instant.now()
        return try {
            val made = db.exportBackup(target, now)
            db.pruneBackups(target)
            remember(LAST_AT to now.toString(), LAST_STAMP to db.modifiedStamp().toString(), FAILED to null)
            BackupOutcome(file = made.name)
        } catch (error: Exception) {
            error.printStackTrace()
            BackupOutcome("BACKUP_FOLDER_UNAVAILABLE")
        }
    }

    /** Only with a folder chosen, the option on, and something changed since the last one; a failure is told the next time. */
    fun backUpOnClose() {
        val last = values.getProperty(LAST_STAMP)?.toLong() ?: 0L
        if (folder == null || !onClose || db.modifiedStamp() <= last) return
        if (backUp().problem != null) remember(FAILED to "true")
    }

    /** Checks a copy of the file; nothing changes until [restore]. */
    override fun prepareRestore(input: RestoreInput): RestoreView {
        discardRestore()
        return input.checked(folder) { source -> db.prepareRestore(source).also { pending = it }.metadata }
    }

    override fun discardRestore() {
        pending?.let(db::discardRestore)
        pending = null
    }

    /** Puts the backup in the place of the data. Either way the database is another one afterwards. */
    override fun restore(): Outcome {
        val ready = requireNotNull(pending) { "No backup was made ready." }
        pending = null
        return try {
            db.applyRestore(ready)
            Outcome()
        } catch (error: Exception) {
            error.printStackTrace()
            Outcome("BACKUP_RESTORE_APPLY_FAILED")
        }
    }

    /** Opens one of the two folders Settings names in Windows' own explorer. */
    fun openFolder(input: FolderInput) {
        show(if (input.backups) requireNotNull(folder) { "No folder was chosen." } else db.file.absoluteFile.parentFile)
    }

    private fun remember(vararg changes: Pair<String, String?>) {
        changes.forEach { (key, value) -> if (value == null) values.remove(key) else values.setProperty(key, value) }
        write(file, values)
    }

    companion object {
        /** The folder the backups go to, as it is remembered beside [database], which need not open. */
        fun backupFolder(database: File): File? = read(settingsFile(database)).getProperty(FOLDER)?.let(::File)

        fun show(folder: File) {
            ProcessBuilder("explorer.exe", folder.path).start()
        }

        fun copiesIn(folder: File?): List<BackupCopy> =
            folder?.let(DesktopDatabase::backups).orEmpty().mapNotNull { copy -> DesktopDatabase.backupTime(copy)?.let { BackupCopy(copy.name, it.toString(), copy.length()) } }

        /**
         * Takes over what the app before this one remembered in [prefs], the user's preferences: where
         * the backups go and the pairing, so that the phone need not be paired again. Once, before
         * there are settings beside [database]; [prefs] stay as they are.
         */
        fun adopt(database: File, prefs: Preferences) {
            val file = settingsFile(database)
            if (file.exists() || prefs.keys().isEmpty()) return
            val values = Properties()
            listOf(FOLDER, ON_CLOSE, LAST_AT, LAST_STAMP, FAILED, SYNC_CODE, SYNC_ID, LAST_SYNC_AT, KEEP_LISTENING)
                .forEach { key -> prefs.get(key, null)?.let { values.setProperty(key, it) } }
            if (values[FAILED] == "false") values.remove(FAILED)
            if (prefs.getBoolean("trayNoticeShown", false)) values.setProperty(TRAY_TOLD, "true")
            val first = prefs.get("paceFirst", null)
            val last = prefs.get("paceLast", null)
            if (first != null && last != null) values.setProperty(PACE, "$first/$last")
            file.parentFile.mkdirs()
            write(file, values)
        }

        private fun settingsFile(database: File) = File(database.absoluteFile.parentFile, "settings.properties")

        private fun read(file: File) = Properties().apply { if (file.exists()) file.reader().use(::load) }

        /** Written whole before it takes the old one's place, so a power cut leaves one or the other. */
        private fun write(file: File, values: Properties) {
            val next = File(file.path + ".new")
            next.writer().use { values.store(it, null) }
            Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }

        private const val FOLDER = "backupFolder"
        private const val ON_CLOSE = "backupOnClose"
        private const val LAST_AT = "lastBackupAt"
        private const val LAST_STAMP = "lastBackupStamp"
        private const val FAILED = "backupOnCloseFailed"
        private const val PACE = "spendingTooFast"
        private const val SYNC_CODE = "syncCode"
        private const val SYNC_ID = "syncId"
        private const val LAST_SYNC_AT = "lastSyncAt"
        private const val KEEP_LISTENING = "keepListening"
        private const val TRAY_TOLD = "trayTold"
        private const val STALE_BACKUP_DAYS = 7
    }
}
