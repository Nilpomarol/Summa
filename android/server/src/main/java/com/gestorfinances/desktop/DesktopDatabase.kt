package com.gestorfinances.desktop

import app.cash.sqldelight.Query
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.JdbcDriver
import com.gestorfinances.app.data.backup.BACKUP_EXTENSION
import com.gestorfinances.app.data.backup.BackupException
import com.gestorfinances.app.data.backup.BackupFileOperations
import com.gestorfinances.app.data.backup.BackupMetadata
import com.gestorfinances.app.data.backup.BackupSnapshotValidator
import com.gestorfinances.app.data.backup.BackupValidationError
import com.gestorfinances.app.data.backup.BackupValidationResult
import com.gestorfinances.app.data.backup.PendingBackupRestore
import com.gestorfinances.app.data.db.GestorDatabase
import com.gestorfinances.app.data.db.sharedAccountIntegrityStatements
import com.gestorfinances.app.data.repository.MetaRepository
import com.gestorfinances.app.data.sync.ConflictChoice
import com.gestorfinances.app.data.sync.JdbcSqlSession
import com.gestorfinances.app.data.sync.MergeResult
import com.gestorfinances.app.data.sync.SyncDevice
import com.gestorfinances.app.data.sync.mergeDatabase
import java.io.File
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.sqlite.SQLiteConfig

/** The file was written by a newer version of the app: this one cannot open it. */
class NewerSchemaException(current: Long, latest: Long) :
    IllegalStateException("Database schema $current is newer than this app supports ($latest)")

/**
 * Keeps its connection open: SQLDelight's own driver opens the file and reads the whole schema again
 * for each query, which took most of the time of every request. Nobody listens for changes here.
 */
private class OneConnection(real: Connection) : JdbcDriver() {
    private val connection = KeptStatements(real)

    override fun getConnection() = connection
    override fun closeConnection(connection: Connection) = Unit
    override fun addListener(vararg queryKeys: String, listener: Query.Listener) = Unit
    override fun removeListener(vararg queryKeys: String, listener: Query.Listener) = Unit
    override fun notifyListeners(vararg queryKeys: String) = Unit
    override fun close() = connection.close()
}

/** Keeps its last reads ready to be asked again: SQLite took about as long to read their SQL as to answer them. One thread uses it at a time. */
private class KeptStatements(private val real: Connection) : Connection by real {
    private val kept = object : LinkedHashMap<String, PreparedStatement>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, PreparedStatement>) =
            (size > STATEMENTS && eldest.key !in inUse).also { if (it) eldest.value.close() }
    }
    private val inUse = mutableSetOf<String>()

    override fun prepareStatement(sql: String): PreparedStatement {
        val read = sql.startsWith("SELECT") || sql.startsWith("WITH")
        // Or asked for again while its rows are still being read.
        if (!read || !inUse.add(sql)) return real.prepareStatement(sql)
        val statement = try {
            kept.getOrPut(sql) { real.prepareStatement(sql) }
        } catch (error: Exception) {
            inUse -= sql
            throw error
        }
        return object : PreparedStatement by statement {
            override fun close() {
                if (!inUse.remove(sql)) return
                if (!statement.isClosed) statement.clearParameters()
            }
        }
    }

    private companion object {
        const val STATEMENTS = 200
    }
}

/**
 * The desktop app's database file: created on first run, migrated when an older file is opened,
 * and replaceable by a `.gfbackup` snapshot from this app or the phone.
 */
class DesktopDatabase(
    val file: File,
    private val inspector: JdbcBackupDatabaseInspector = JdbcBackupDatabaseInspector(),
    private val fileOperations: BackupFileOperations = BackupFileOperations(),
) : AutoCloseable, SyncDevice {
    private var driver: SqlDriver = openDriver(file)

    /** Replaced by a restore: read it again rather than keeping it or its queries. */
    var database: GestorDatabase = GestorDatabase(driver)
        private set

    /** What the last restore replaced, so it can be undone by restoring this file. */
    val safetyCopy: File get() = File(file.parentFile, "before-restore$BACKUP_EXTENSION")

    fun snapshotVersion(): Long =
        MetaRepository(database.metaQueries).load().snapshotVersion.toLongOrNull() ?: 0L

    /** Copies [source] aside and validates the copy; nothing in the live database changes. */
    fun prepareRestore(source: File): PendingBackupRestore {
        val temp = File(file.parentFile, "restore-${System.nanoTime()}$BACKUP_EXTENSION")
        try {
            fileOperations.copySynced(source, temp)
            val inspection = inspector.inspect(temp.absolutePath)
            val result = BackupSnapshotValidator(GestorDatabase.Schema.version).validate(
                displayName = source.name,
                createdAtUtc = null,
                lastModifiedMillis = source.lastModified(),
                currentSnapshotVersion = snapshotVersion(),
                inspection = inspection,
            )
            return when (result) {
                is BackupValidationResult.Valid -> PendingBackupRestore(temp.absolutePath, result.metadata)
                is BackupValidationResult.Invalid -> throw BackupException(result.error)
            }
        } catch (error: Exception) {
            temp.delete()
            throw error as? BackupException ?: BackupException(BackupValidationError.UNREADABLE, error)
        }
    }

    fun discardRestore(pending: PendingBackupRestore) {
        File(pending.tempPath).delete()
    }

    /**
     * Replaces the database with [pending], keeping what it replaces as [safetyCopy]. A restored
     * file that cannot be opened (one whose migration fails) is replaced by that copy again, so the
     * app is left on the data it had, and the failure is thrown.
     */
    fun applyRestore(pending: PendingBackupRestore): BackupMetadata {
        val source = File(pending.tempPath)
        try {
            // A failed safety copy (a damaged current database) does not stop the restore.
            val saved = runCatching { fileOperations.createVacuumSnapshot(driver, safetyCopy) }.isSuccess
            var open = true
            fun reopen() {
                driver = openDriver(file)
                database = GestorDatabase(driver)
                open = true
            }
            try {
                try {
                    fileOperations.replaceDatabaseFromBackup(
                        source,
                        file,
                        closeDatabase = {
                            closeWatcher()
                            driver.close()
                            open = false
                        },
                    )
                } finally {
                    reopen()
                }
            } catch (error: Exception) {
                if (!open && saved) {
                    fileOperations.replaceDatabaseFromBackup(safetyCopy, file, closeDatabase = {})
                    reopen()
                }
                throw error
            }
        } finally {
            source.delete()
        }
        return pending.metadata
    }

    /**
     * Writes a validated snapshot of the database into [folder] and returns it. The name follows
     * the phone's (snapshot version, then when it was taken) under a prefix of its own, so in a
     * shared folder neither app prunes the other's backups.
     */
    fun exportBackup(folder: File, now: Instant = Instant.now()): File {
        folder.mkdirs()
        val meta = MetaRepository(database.metaQueries)
        val previous = snapshotVersion()
        val version = meta.incrementSnapshotVersion()
        val target = File(folder, "$BACKUP_PREFIX${"%012d".format(Locale.ROOT, version)}-${BACKUP_TIMESTAMP.format(now)}$BACKUP_EXTENSION")
        try {
            fileOperations.createVacuumSnapshot(driver, target)
            val result = BackupSnapshotValidator(GestorDatabase.Schema.version).validate(
                displayName = target.name,
                createdAtUtc = now,
                lastModifiedMillis = target.lastModified(),
                currentSnapshotVersion = previous,
                inspection = inspector.inspect(target.absolutePath),
            )
            if (result is BackupValidationResult.Invalid) throw BackupException(result.error)
        } catch (error: Exception) {
            target.delete()
            throw error
        }
        return target
    }

    /**
     * Deletes this app's own backups in [folder] beyond the newest [keep]; anything else there is
     * left alone. Newest is by the time in the name, not the snapshot version before it: restoring
     * an older backup takes the version back, and the next backup must not be the first to go.
     */
    fun pruneBackups(folder: File, keep: Int = 10) {
        backups(folder).drop(keep).forEach { it.delete() }
    }

    override val schemaVersion: String get() = MetaRepository(database.metaQueries).load().schemaVersion

    override val tempDir: File get() = file.parentFile

    override fun snapshot(into: File) {
        fileOperations.createVacuumSnapshot(driver, into)
    }

    // A connection of its own: SQLite's data_version only counts what other connections write.
    private var watcher: JdbcSqlSession? = null

    @Synchronized
    override fun changeCounter(): Long {
        val session = watcher ?: JdbcSqlSession(file).also { watcher = it }
        return session.query("PRAGMA data_version").single().single()!!.toLong()
    }

    @Synchronized
    private fun closeWatcher() {
        watcher?.close()
        watcher = null
    }

    /** Merges another device's copy into this database, record by record; see [mergeDatabase]. */
    override fun merge(theirs: File, base: File?, choice: ConflictChoice?): MergeResult =
        JdbcSqlSession(file).use { mergeDatabase(it, ::JdbcSqlSession, theirs, base, choice) }

    /** When the database last changed on disk, its write-ahead log included. */
    fun modifiedStamp(): Long = maxOf(file.lastModified(), File(file.path + "-wal").lastModified())

    override fun close() {
        closeWatcher()
        driver.close()
    }

    companion object {
        const val BACKUP_PREFIX = "gestor-finances-desktop-backup-v1-"
        private val BACKUP_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssX", Locale.ROOT).withZone(ZoneOffset.UTC)

        /** This app's own backups in [folder], the newest first. */
        fun backups(folder: File): List<File> =
            folder.listFiles { file -> file.name.startsWith(BACKUP_PREFIX) && file.name.endsWith(BACKUP_EXTENSION) }
                .orEmpty()
                .sortedWith(compareByDescending<File> { it.name.substringAfterLast('-') }.thenByDescending { it.name })

        /** When one of [backups] was made, by its name; null if it was renamed. */
        fun backupTime(backup: File): Instant? =
            runCatching { BACKUP_TIMESTAMP.parse(backup.name.substringAfterLast('-').removeSuffix(BACKUP_EXTENSION), Instant::from) }.getOrNull()

        /** `%APPDATA%\Summa` on Windows; the home directory elsewhere. */
        fun defaultFile(): File {
            val base = System.getenv("APPDATA")?.let(::File) ?: File(System.getProperty("user.home"))
            return File(File(base, "Summa"), "gestor-finances.db")
        }

        /** What the backup [source] is; one that this app cannot restore is told by a [BackupException]. */
        fun check(source: File): BackupMetadata {
            val result = BackupSnapshotValidator(GestorDatabase.Schema.version).validate(
                displayName = source.name,
                createdAtUtc = null,
                lastModifiedMillis = source.lastModified(),
                currentSnapshotVersion = 0L,
                inspection = JdbcBackupDatabaseInspector().inspect(source.absolutePath),
            )
            return when (result) {
                is BackupValidationResult.Valid -> result.metadata
                is BackupValidationResult.Invalid -> throw BackupException(result.error)
            }
        }

        /**
         * Puts the backup [source] where [file], which cannot be opened, is. That file is not
         * deleted: it is moved beside itself under another name, which is returned.
         */
        fun restoreOver(file: File, source: File): File {
            check(source)
            // Whole beside it before anything moves: a full disk leaves it all as it was, never no file, which would be taken for a first run.
            val next = File(file.path + ".new")
            BackupFileOperations().copySynced(source, next)
            val kept = File(file.parentFile, "unreadable-${System.currentTimeMillis()}.db")
            listOf("", "-wal", "-shm").forEach { suffix ->
                val part = File(file.path + suffix)
                if (part.exists()) Files.move(part.toPath(), File(kept.path + suffix).toPath())
            }
            Files.move(next.toPath(), file.toPath())
            return kept
        }

        /** What [file] held before the last migration of its schema. */
        fun migrationCopy(file: File): File = File(file.parentFile, "before-migration$BACKUP_EXTENSION")

        private fun openDriver(file: File): SqlDriver {
            file.parentFile.mkdirs()
            val properties = SQLiteConfig().apply {
                enforceForeignKeys(true)
                busyTimeout = 5000
            }.toProperties()
            val driver = OneConnection(DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}", properties))
            try {
                prepareSchema(driver, file)
            } catch (error: Exception) {
                driver.close()
                throw error
            }
            return driver
        }

        /**
         * Brings the file to the current schema. The version is read from `meta`, which every
         * migration updates, so a snapshot from the phone needs no separate stamping.
         */
        private fun prepareSchema(driver: SqlDriver, file: File) {
            val latest = GestorDatabase.Schema.version
            val hasMeta = driver.queryString("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'meta'") != null
            val current = if (hasMeta) {
                driver.queryString("SELECT value FROM meta WHERE key = 'schema_version'")?.toLongOrNull()
                    ?: error("Database has no readable schema version")
            } else {
                null
            }
            val transacter = GestorDatabase(driver)
            when {
                current == null -> transacter.transaction {
                    GestorDatabase.Schema.create(driver)
                    sharedAccountIntegrityStatements().forEach { driver.execute(null, it, 0) }
                }
                current > latest -> throw NewerSchemaException(current, latest)
                current < latest -> {
                    // What the file held, restorable like any backup, should the migration go wrong
                    // in a way its transaction does not undo. A failed copy does not stop the app.
                    runCatching { BackupFileOperations().createVacuumSnapshot(driver, migrationCopy(file)) }
                    transacter.transaction {
                        GestorDatabase.Schema.migrate(driver, current, latest)
                    }
                }
            }
            driver.execute(null, "PRAGMA user_version = $latest", 0)
        }

        private fun SqlDriver.queryString(sql: String): String? =
            executeQuery(
                identifier = null,
                sql = sql,
                mapper = { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getString(0) else null) },
                parameters = 0,
            ).value
    }
}
