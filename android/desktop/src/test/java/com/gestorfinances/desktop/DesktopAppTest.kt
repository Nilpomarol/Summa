package com.gestorfinances.desktop

import com.gestorfinances.app.data.repository.MetaRepository
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.util.prefs.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopAppTest {
    private val dir: File = Files.createTempDirectory("summa-desktop-test").toFile()

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun closingBacksUpOnlyWhenThereIsAFolderAndSomethingChanged() {
        val node = Preferences.userRoot().node("com/gestorfinances/summa-test-${System.nanoTime()}")
        try {
            val settings = DesktopSettings(node)
            val db = DesktopDatabase(File(dir, "gestor-finances.db"))
            val folder = File(dir, "on-close")

            settings.backUpOnClose(db)
            assertFalse(folder.exists())

            settings.chooseBackupFolder(folder)
            settings.backUpOnClose(db)
            assertEquals(1, folder.list()!!.size)
            settings.backUpOnClose(db)
            assertEquals(1, folder.list()!!.size)

            // A backup that cannot be written is remembered until one works.
            MetaRepository(db.database.metaQueries).incrementSnapshotVersion()
            settings.chooseBackupFolder(File(File(dir, "a-file").apply { writeText("") }, "inside"))
            settings.backUpOnClose(db)
            assertTrue(DesktopSettings(node).backupOnCloseFailed)
            settings.chooseBackupFolder(folder)
            settings.backUpOnClose(db)
            assertFalse(DesktopSettings(node).backupOnCloseFailed)

            // What it remembers survives a restart.
            assertEquals(folder, DesktopSettings(node).backupFolder)
            assertEquals(settings.lastBackupAt, DesktopSettings(node).lastBackupAt)
            db.close()
        } finally {
            node.removeNode()
        }
    }

    @Test
    fun aPortHeldByAnotherProgramIsPassedOverAndASecondAppDefersToTheFirst() {
        ServerSocket(0).use { stranger ->
            val free = ServerSocket(0).use { it.localPort }
            val ports = listOf(stranger.localPort, free)

            val first = singleInstance(ports)!!
            assertNull(singleInstance(ports))

            val deadline = System.currentTimeMillis() + 2000
            while (first.value == 0 && System.currentTimeMillis() < deadline) Thread.sleep(20)
            assertEquals(1, first.value)
        }
    }
}
