package com.gestorfinances.desktop

import com.gestorfinances.app.data.repository.AccountDraft
import com.gestorfinances.app.data.repository.AccountRepository
import com.gestorfinances.app.data.repository.AccountType
import com.gestorfinances.app.data.sync.SyncKey
import com.gestorfinances.app.data.sync.SyncLinkException
import com.gestorfinances.app.data.sync.syncRound
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLinkTest {
    private val dir: File = Files.createTempDirectory("summa-phone-test").toFile()
    private val executor = Executors.newSingleThreadExecutor()
    private val computer = DesktopDatabase(File(dir, "pc/gestor-finances.db"))
    private val phone = DesktopDatabase(File(dir, "phone/gestor-finances.db"))
    private val port = ServerSocket(0).use { it.localPort }
    private val links = mutableListOf<PhoneLink>()

    @After
    fun tearDown() {
        links.forEach { it.close() }
        executor.shutdownNow()
        computer.close()
        phone.close()
        dir.deleteRecursively()
    }

    private fun link() = PhoneLink(computer, SettingsBook(computer), executor, port).also { links += it }

    /** As the interface's requests do: in the one thread that has the data. */
    private fun <Answer> PhoneLink.ask(question: PhoneLink.() -> Answer): Answer = executor.submit(Callable { question() }).get()

    private fun round(code: String) = syncRound(InetSocketAddress("127.0.0.1", port), SyncKey(code), phone, File(dir, "base.db"), null)

    private fun accounts(of: DesktopDatabase) = AccountRepository(of.database.accountsQueries, of.database.sharedAccountsQueries)

    private fun DesktopDatabase.account(id: String) =
        accounts(this).create(AccountDraft(id, id, 0, AccountType.BANK, null, null, false, 0, null), "2026-10-01T10:00:00Z")

    /** The computer notes a round just after the phone has its answer. */
    private fun PhoneLink.await(until: (PhoneView) -> Boolean): PhoneView {
        repeat(100) { ask { view() }.let { if (until(it)) return it }; Thread.sleep(50) }
        throw AssertionError("It never came: ${ask { view() }}")
    }

    @Test
    fun whatThePhoneChangesArrivesAndIsTold() {
        val link = link()
        assertNull(link.ask { view() }.code)
        link.ask { newCode() }
        val code = link.ask { view() }.code!!

        computer.account("here")
        round(code)
        assertEquals(listOf("here"), accounts(phone).listActive().map { it.id })
        // Nothing of the phone's was new, so no page has to be read again.
        assertEquals(0, link.await { it.lastAt != null }.arrived)

        phone.account("there")
        round(code)
        link.await { it.arrived == 1 }
        assertEquals(setOf("here", "there"), accounts(computer).listActive().map { it.id }.toSet())

        // Kept for the next start; and a new code leaves the phone with the old one out.
        assertEquals(code, SettingsBook(computer).syncCode)
        link.ask { newCode() }
        assertEquals(SyncLinkException.Reason.WRONG_CODE, assertThrows(SyncLinkException::class.java) { round(code) }.reason)
        link.ask { stop() }
        assertEquals(SyncLinkException.Reason.NOT_FOUND, assertThrows(SyncLinkException::class.java) { round(code) }.reason)
    }

    @Test
    fun theAppStaysInTheTrayOnlyWhileItListens() {
        val link = link()
        assertFalse(link.ask { closing() }.stays)
        link.ask { newCode() }
        assertEquals(ClosingView(stays = true, tell = true), link.ask { closing() })
        assertEquals(ClosingView(stays = true, tell = false), link.ask { closing() })

        // With another program on the port there is nothing to stay for, until it is free.
        val second = link()
        assertEquals("PORT", second.ask { view() }.problem)
        assertFalse(second.ask { closing() }.stays)
        link.close()
        assertNull(second.ask { view() }.problem)
        assertTrue(second.ask { closing() }.stays)

        second.ask { keepListening(false) }
        assertFalse(second.ask { closing() }.stays)
    }
}
