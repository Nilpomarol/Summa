package com.gestorfinances.desktop

import com.gestorfinances.app.data.sync.ConflictChoice
import com.gestorfinances.app.data.sync.MergeResult
import com.gestorfinances.app.data.sync.SyncDevice
import com.gestorfinances.app.data.sync.SyncKey
import com.gestorfinances.app.data.sync.SyncServer
import com.gestorfinances.app.data.sync.newPairingCode
import java.io.File
import java.net.BindException
import java.net.InetAddress
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.Serializable

@Serializable
data class PhoneView(
    /** What the phone was paired with; null while sync is off. */
    val code: String?,
    /** Why this computer cannot listen: `PORT` when another program has the port, as the app in use does, or `OTHER`. */
    val problem: String?,
    /** The phone is there right now, in step and waiting for changes. */
    val connected: Boolean,
    val lastAt: String?,
    /** Closing the window leaves the app in the tray, still listening. */
    val keepListening: Boolean,
    /** Goes up each time the phone's changes are written here, for the pages to read again. */
    val arrived: Int,
)

@Serializable
data class KeepInput(val on: Boolean)

/** What closing the window does: whether the app [stays] in the tray, and whether to [tell] so, which is done once. */
@Serializable
data class ClosingView(val stays: Boolean, val tell: Boolean)

/**
 * This computer's side of sync: listens for the phone for as long as there is a pairing code. The
 * phone does the merging and hands back the result. Everything that touches the data waits its turn
 * in [executor], where the interface's requests are answered, and so must whoever calls this.
 */
class PhoneLink(
    private val database: DesktopDatabase,
    private val settings: SettingsBook,
    private val executor: ExecutorService,
    private val port: Int,
) : AutoCloseable {
    private class Listener(val server: SyncServer, val present: AtomicBoolean)

    private var listener: Listener? = null
    private var problem: String? = null
    private var arrived = 0

    private val device = object : SyncDevice {
        override val schemaVersion: String get() = alone { database.schemaVersion }
        override val tempDir: File get() = database.tempDir
        override fun snapshot(into: File) = alone { database.snapshot(into) }
        override fun merge(theirs: File, base: File?, choice: ConflictChoice?): MergeResult = alone { database.merge(theirs, base, choice) }
        override fun changeCounter(): Long = alone { database.changeCounter() }
    }

    init {
        listen()
    }

    fun view(): PhoneView {
        // The port may be free by now.
        if (problem != null) listen()
        return PhoneView(settings.syncCode, problem, listener?.present?.get() == true, settings.lastSyncAt, settings.keepListening, arrived)
    }

    /** Turns sync on under a fresh code; a phone paired with an earlier one has to be paired again. */
    fun newCode() {
        settings.syncCode = newPairingCode()
        listen()
    }

    fun stop() {
        settings.syncCode = null
        listen()
    }

    fun keepListening(on: Boolean) {
        settings.keepListening = on
    }

    fun closing(): ClosingView {
        val stays = listener != null && settings.keepListening
        val tell = stays && !settings.trayTold
        if (tell) settings.trayTold = true
        return ClosingView(stays, tell)
    }

    private fun listen() {
        close()
        problem = null
        val code = settings.syncCode ?: return
        val present = AtomicBoolean()
        try {
            val name = runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("PC")
            val server = SyncServer(SyncKey(code), device, settings.syncId, name, onRound = { changed -> executor.execute { completed(changed) } }, port = port, onPresence = present::set)
            listener = Listener(server, present)
        } catch (error: Exception) {
            problem = if (error is BindException) "PORT" else "OTHER".also { error.printStackTrace() }
        }
    }

    private fun completed(changed: Boolean) {
        settings.lastSyncAt = Instant.now().toString()
        if (changed) arrived++
    }

    private fun <Answer> alone(work: () -> Answer): Answer = try {
        executor.submit(Callable(work)).get()
    } catch (error: ExecutionException) {
        throw error.cause ?: error
    }

    override fun close() {
        listener?.server?.close()
        listener = null
    }
}
