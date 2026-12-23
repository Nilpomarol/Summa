package com.gestorfinances.desktop

import com.gestorfinances.app.data.repository.DefaultCategory
import com.gestorfinances.app.domain.rules.PaceObservation
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.sql.DriverManager
import java.time.LocalDate
import java.util.prefs.Preferences
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the interface is told before there is any data, and how it gets to have some. */
class StartTest {
    private val dir = Files.createTempDirectory("summa-start").toFile()
    private val file = File(dir, "gestor-finances.db")
    private val first = FirstInput(" Banc ", "1.250,50", "#2F6B4F", DefaultCategory.entries.associateWith { it.name })

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun Server.ask(path: String, body: String? = null): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/api/$path")).header("Authorization", "Bearer secret")
        body?.let { request.POST(HttpRequest.BodyPublishers.ofString(it)) }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun Server.start() = Json.decodeFromString<StartView>(ask("start").body())
    private fun Server.begin(input: FirstInput) = ask("start/first", Json.encodeToString(input))
    private inline fun <reified Answer> HttpResponse<String>.told() = Json.decodeFromString<Answer>(body())

    @Test
    fun theFirstAccountComesWithTheCategoriesToStartWithAndOnlyOnce() {
        Server(file, "secret").use { server ->
            assertEquals("FIRST", server.start().state)
            assertEquals("NAME_REQUIRED", server.begin(first.copy(name = " ")).told<Outcome>().problem)
            assertEquals("STARTING_BALANCE_INVALID", server.begin(first.copy(startingBalance = "molt")).told<Outcome>().problem)
            assertEquals("FIRST", server.start().state)
            assertTrue(server.ask("ledger").told<LedgerView>().categories.isEmpty())

            assertEquals(Outcome(), server.begin(first).told<Outcome>())
            assertEquals("READY", server.start().state)
            val account = server.ask("accounts").told<AccountsView>().accounts.single()
            assertEquals(Triple("Banc", 125_050L, true), Triple(account.name, account.balanceCents, account.default))
            assertEquals(DefaultCategory.entries.map { it.name }.toSet(), server.ask("ledger").told<LedgerView>().categories.map { it.name }.toSet())
            assertEquals(400, server.begin(first).statusCode())
        }
    }

    @Test
    fun whatTheAppBeforeRememberedIsTakenOverOnce() {
        val prefs = Preferences.userRoot().node("com/gestorfinances/summa-test-${System.nanoTime()}")
        try {
            SettingsBook.adopt(file, prefs)
            assertEquals(emptyList<String>(), dir.list().orEmpty().toList())

            val folder = File(dir, "còpies").path
            mapOf(
                "backupFolder" to folder, "backupOnClose" to "false", "syncCode" to "ABCD-EFGH", "syncId" to "1a2b3c4d", "lastSyncAt" to "2026-12-23T10:00:00Z",
                "trayNoticeShown" to "true", "paceFirst" to "2026-12-01", "paceLast" to "2026-12-05", "theme" to "DARK",
            ).forEach(prefs::put)
            SettingsBook.adopt(file, prefs)
            DesktopDatabase(file).use { database ->
                with(SettingsBook(database)) {
                    assertEquals(listOf("ABCD-EFGH", "1a2b3c4d", "2026-12-23T10:00:00Z", true, true), listOf(syncCode, syncId, lastSyncAt, trayTold, keepListening))
                    assertEquals(listOf(folder, false, false), view().run { listOf(backupFolder, backupOnClose, backupFailed) })
                    assertEquals(PaceObservation(LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-05")), pace)
                    syncCode = null
                }
                // What is changed here since stays.
                SettingsBook.adopt(file, prefs)
                assertEquals(null, SettingsBook(database).syncCode)
            }
            assertEquals("ABCD-EFGH", prefs.get("syncCode", null))
        } finally {
            prefs.removeNode()
        }
    }

    @Test
    fun aFileThatDoesNotOpenIsToldAndGivesWayToABackup() {
        val folder = File(dir, "copies")
        Server(file, "secret").use { server ->
            server.begin(first)
            assertEquals(Outcome(), server.ask("settings/backup", Json.encodeToString(BackupChoice(folder.path, true))).told<Outcome>())
        }
        file.writeText("not a database".repeat(100))

        Server(file, "secret").use { server ->
            val broken = server.start()
            assertEquals("BROKEN", broken.state)
            assertTrue(broken.detail!!.isNotBlank())
            assertEquals(500, server.ask("ledger").statusCode())
            assertEquals(ClosingView(stays = false, tell = false), server.ask("closing", "null").told<ClosingView>())
            assertEquals("BACKUP_UNREADABLE", server.ask("settings/restore/open", Json.encodeToString(RestoreInput("gone.gfbackup"))).told<RestoreView>().problem)
            assertEquals(400, server.ask("settings/restore", "{}").statusCode())
            server.ask("start/again", "{}")
            assertEquals("BROKEN", server.start().state)

            assertEquals(null, server.ask("settings/restore/open", Json.encodeToString(RestoreInput(broken.copies.first().name))).told<RestoreView>().problem)
            assertEquals(Outcome(), server.ask("settings/restore", "{}").told<Outcome>())
            assertEquals("READY", server.start().state)
            assertEquals("Banc", server.ask("accounts").told<AccountsView>().accounts.single().name)
        }
        assertTrue(dir.listFiles()!!.single { it.name.startsWith("unreadable-") }.readText().startsWith("not a database"))
        assertTrue(dir.listFiles()!!.none { it.name == "rescue.gfbackup" || it.name.endsWith(".db.new") })
    }

    @Test
    fun aFileFromALaterVersionIsToldApartAndLeftAlone() {
        Server(file, "secret").use { it.begin(first) }
        DriverManager.getConnection("jdbc:sqlite:$file").use { it.createStatement().execute("UPDATE meta SET value = '999' WHERE key = 'schema_version'") }
        val before = file.readBytes()
        Server(file, "secret").use { assertEquals("NEWER", it.start().state) }
        assertTrue(before.contentEquals(file.readBytes()))
    }
}
