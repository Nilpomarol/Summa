package com.gestorfinances.desktop

import com.gestorfinances.app.data.sync.SYNC_PORT
import com.gestorfinances.app.ui.accounts.AccountFormState
import com.gestorfinances.app.ui.accounts.ContributionFormState
import com.gestorfinances.app.ui.categories.CategoryFormState
import com.gestorfinances.app.ui.goals.AllocationFormState
import com.gestorfinances.app.ui.goals.GoalFormState
import com.gestorfinances.app.ui.people.PersonFormState
import com.gestorfinances.app.ui.people.SettlementFormState
import com.gestorfinances.app.ui.recurring.ConfirmPromptState
import com.gestorfinances.app.ui.recurring.TemplateFormState
import com.gestorfinances.app.ui.tags.TagFormState
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.prefs.Preferences
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val json = Json { encodeDefaults = true }

/**
 * The desktop interface's way to the data in [file]: JSON over HTTP on this computer only, and only
 * for who has [key]. Requests are answered one at a time, so a save never runs beside another. A file
 * that does not open is no reason not to answer: the interface asks how it went first (`/api/start`).
 */
class Server(
    file: File,
    key: String,
    port: Int = 0,
    private val syncPort: Int = SYNC_PORT,
) : AutoCloseable {
    private inner class Data(val database: DesktopDatabase) {
        val settings = SettingsBook(database)
        val phone = PhoneLink(database, settings, executor, syncPort)

        /** Another one after a restore, which replaces the database under it. */
        var ledger = Ledger(database.database)
    }

    private val file = file.absoluteFile
    private val authorization = "Bearer $key".toByteArray()
    private val executor = Executors.newSingleThreadExecutor()
    private var data: Data? = null

    /** Why there is no [data]. */
    private var failure: Exception? = null
    private val rescue = Rescue(this.file)
    private val opened: Data get() = checkNotNull(data) { "The database is not open." }
    private val ledger get() = opened.ledger
    private val settings get() = opened.settings
    private val phone get() = opened.phone
    private val restoring: Restoring get() = data?.settings ?: rescue
    private val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0)

    /** The one asked for, or the free one found when that was 0. */
    val port: Int get() = http.address.port

    init {
        open()
        get("/api/start") { json.encodeToString(start()) }
        post("/api/start/again") { json.encodeToString(Outcome().also { if (data == null) open() }) }
        post("/api/start/first") { json.encodeToString(ledger.begin(json.decodeFromString(it))) }
        get("/api/ledger") { json.encodeToString(ledger.view()) }
        post("/api/movements/totals") { json.encodeToString(ledger.totals(json.decodeFromString(it))) }
        post("/api/movements/form/open") { json.encodeToString(ledger.open(json.decodeFromString(it))) }
        post("/api/movements/form/edit") { json.encodeToString(ledger.edit(json.decodeFromString(it))) }
        post("/api/movements/save") { json.encodeToString(ledger.save(json.decodeFromString(it))) }
        post("/api/movements/refund/open") { json.encodeToString(ledger.openRefund(json.decodeFromString<IdInput>(it).id)) }
        post("/api/movements/refund") { json.encodeToString(ledger.refund(json.decodeFromString(it))) }
        post("/api/movements/delete") { json.encodeToString(ledger.delete(json.decodeFromString(it))) }
        post("/api/movements/duplicate") { json.encodeToString(ledger.duplicate(json.decodeFromString<IdInput>(it).id)) }
        post("/api/movements/file") { json.encodeToString(Outcome().also { _ -> ledger.file(json.decodeFromString(it)) }) }
        get("/api/accounts") { json.encodeToString(ledger.accountBook.view()) }
        post("/api/accounts/statement") { json.encodeToString(ledger.accountBook.statement(json.decodeFromString<IdInput>(it).id)) }
        post("/api/accounts/flow") { json.encodeToString(ledger.accountBook.flow(json.decodeFromString(it))) }
        post("/api/accounts/form/open") { json.encodeToString(ledger.accountBook.open(json.decodeFromString(it))) }
        post("/api/accounts/form/edit") { json.encodeToString(ledger.accountBook.edit(json.decodeFromString(it))) }
        post("/api/accounts/save") { json.encodeToString(ledger.accountBook.save(json.decodeFromString<AccountFormState>(it))) }
        post("/api/accounts/order") { json.encodeToString(Outcome().also { _ -> ledger.accountBook.reorder(json.decodeFromString(it)) }) }
        post("/api/accounts/archive/ask") { json.encodeToString(ledger.accountBook.archiveCandidate(json.decodeFromString<IdInput>(it).id)) }
        post("/api/accounts/archive") { json.encodeToString(Outcome().also { _ -> ledger.accountBook.archive(json.decodeFromString<IdInput>(it).id) }) }
        post("/api/contributions/open") { json.encodeToString(ledger.accountBook.openContribution(json.decodeFromString<IdInput>(it).id)) }
        post("/api/contributions/save") { json.encodeToString(ledger.accountBook.save(json.decodeFromString<ContributionFormState>(it))) }
        post("/api/categories") { json.encodeToString(ledger.categoryBook.view(json.decodeFromString(it))) }
        post("/api/categories/concepts") { json.encodeToString(ledger.categoryBook.concepts(json.decodeFromString(it))) }
        post("/api/categories/form/open") { json.encodeToString(ledger.categoryBook.open(json.decodeFromString(it))) }
        post("/api/categories/form/edit") { json.encodeToString(ledger.categoryBook.edit(json.decodeFromString(it))) }
        post("/api/categories/save") { json.encodeToString(ledger.categoryBook.save(json.decodeFromString<CategoryFormState>(it))) }
        post("/api/categories/limit/open") { json.encodeToString(ledger.categoryBook.openLimit(json.decodeFromString<IdInput>(it).id)) }
        post("/api/categories/limit/save") { json.encodeToString(ledger.categoryBook.saveLimit(json.decodeFromString(it))) }
        post("/api/categories/limit/remove") { json.encodeToString(Outcome().also { _ -> ledger.categoryBook.removeLimit(json.decodeFromString<IdInput>(it).id) }) }
        post("/api/categories/archive/ask") { json.encodeToString(ledger.categoryBook.archiveCandidate(json.decodeFromString<IdInput>(it).id)) }
        post("/api/categories/archive") { json.encodeToString(Outcome().also { _ -> ledger.categoryBook.archive(json.decodeFromString<IdInput>(it).id) }) }
        post("/api/analysis") { json.encodeToString(ledger.analysisBook.view(json.decodeFromString(it))) }
        post("/api/analysis/movements") { json.encodeToString(ledger.analysisBook.movements(json.decodeFromString(it))) }
        post("/api/home") { json.encodeToString(ledger.homeBook.view(json.decodeFromString(it), settings)) }
        post("/api/budgets/month") { json.encodeToString(ledger.budgetBook.month(json.decodeFromString(it))) }
        get("/api/budgets/months") { json.encodeToString(ledger.budgetBook.months()) }
        get("/api/budgets/plan/open") { json.encodeToString(ledger.budgetBook.open()) }
        post("/api/budgets/plan/edit") { json.encodeToString(ledger.budgetBook.edit(json.decodeFromString(it))) }
        post("/api/budgets/plan/save") { json.encodeToString(ledger.budgetBook.save(json.decodeFromString<PlanForm>(it))) }
        get("/api/tags") { json.encodeToString(ledger.tagBook.view()) }
        post("/api/tags/form/open") { json.encodeToString(ledger.tagBook.open(json.decodeFromString<OpenInput>(it).id)) }
        post("/api/tags/save") { json.encodeToString(ledger.tagBook.save(json.decodeFromString<TagFormState>(it))) }
        post("/api/tags/archive") { json.encodeToString(Outcome().also { _ -> ledger.tagBook.archive(json.decodeFromString<IdInput>(it).id) }) }
        get("/api/trips") { json.encodeToString(ledger.tripBook.view()) }
        post("/api/trips/detail") { json.encodeToString(ledger.tripBook.detail(json.decodeFromString(it))) }
        post("/api/trips/form/open") { json.encodeToString(ledger.tripBook.open(json.decodeFromString<OpenInput>(it).id)) }
        post("/api/trips/save") { json.encodeToString(ledger.tripBook.save(json.decodeFromString<TripFormView>(it))) }
        post("/api/trips/budget") { json.encodeToString(ledger.tripBook.setBudget(json.decodeFromString(it))) }
        post("/api/trips/archive") { json.encodeToString(Outcome().also { _ -> ledger.tripBook.archive(json.decodeFromString<IdInput>(it).id) }) }
        get("/api/goals") { json.encodeToString(ledger.goalBook.view()) }
        post("/api/goals/detail") { json.encodeToString(ledger.goalBook.detail(json.decodeFromString<IdInput>(it).id)) }
        post("/api/goals/form/open") { json.encodeToString(ledger.goalBook.open(json.decodeFromString<OpenInput>(it).id)) }
        post("/api/goals/save") { json.encodeToString(ledger.goalBook.save(json.decodeFromString<GoalFormState>(it))) }
        post("/api/goals/status") { json.encodeToString(Outcome().also { _ -> ledger.goalBook.setStatus(json.decodeFromString<GoalStatusInput>(it)) }) }
        post("/api/goals/complete") { json.encodeToString(ledger.goalBook.complete(json.decodeFromString<CompleteInput>(it))) }
        post("/api/goals/archive") { json.encodeToString(Outcome().also { _ -> ledger.goalBook.archive(json.decodeFromString<IdInput>(it).id) }) }
        post("/api/goals/allocation/open") { json.encodeToString(ledger.goalBook.openAllocation(json.decodeFromString<AllocationInput>(it))) }
        post("/api/goals/allocation/save") { json.encodeToString(ledger.goalBook.save(json.decodeFromString<AllocationFormState>(it))) }
        post("/api/goals/allocation/archive") { json.encodeToString(ledger.goalBook.archiveAllocation(json.decodeFromString<IdInput>(it).id)) }
        get("/api/recurring") { json.encodeToString(ledger.recurringBook.view()) }
        post("/api/recurring/month") { json.encodeToString(ledger.recurringBook.month(json.decodeFromString(it))) }
        post("/api/recurring/payments") { json.encodeToString(ledger.recurringBook.payments(json.decodeFromString<IdInput>(it).id)) }
        post("/api/recurring/form/open") { json.encodeToString(ledger.recurringBook.open(json.decodeFromString<OpenInput>(it).id)) }
        post("/api/recurring/form/edit") { json.encodeToString(ledger.recurringBook.edit(json.decodeFromString(it))) }
        post("/api/recurring/save") { json.encodeToString(ledger.recurringBook.save(json.decodeFromString<TemplateFormState>(it))) }
        post("/api/recurring/status") { json.encodeToString(Outcome().also { _ -> ledger.recurringBook.setStatus(json.decodeFromString(it)) }) }
        post("/api/recurring/archive") { json.encodeToString(Outcome().also { _ -> ledger.recurringBook.archive(json.decodeFromString<IdInput>(it).id) }) }
        post("/api/recurring/occurrence/open") { json.encodeToString(ledger.recurringBook.openOccurrence(json.decodeFromString<IdInput>(it).id)) }
        post("/api/recurring/occurrence/edit") { json.encodeToString(ledger.recurringBook.viewOf(json.decodeFromString<ConfirmPromptState>(it))) }
        post("/api/recurring/occurrence/save") { json.encodeToString(ledger.recurringBook.save(json.decodeFromString<ConfirmPromptState>(it))) }
        post("/api/recurring/skip") { json.encodeToString(Outcome().also { _ -> ledger.recurringBook.skip(json.decodeFromString(it)) }) }
        post("/api/recurring/recorded") { json.encodeToString(ledger.recurringBook.recorded(json.decodeFromString<IdInput>(it).id)) }
        post("/api/recurring/past") { json.encodeToString(ledger.recurringBook.past(json.decodeFromString<IdInput>(it).id)) }
        post("/api/recurring/link") { json.encodeToString(Outcome().also { _ -> ledger.recurringBook.link(json.decodeFromString(it)) }) }
        post("/api/recurring/detect") { json.encodeToString(ledger.recurringBook.detect()) }
        post("/api/recurring/follow") { json.encodeToString(Outcome().also { _ -> ledger.recurringBook.follow(json.decodeFromString(it)) }) }
        get("/api/people") { json.encodeToString(ledger.personBook.view()) }
        post("/api/people/detail") { json.encodeToString(ledger.personBook.detail(json.decodeFromString<IdInput>(it).id)) }
        post("/api/people/form/open") { json.encodeToString(ledger.personBook.open(json.decodeFromString<OpenInput>(it).id)) }
        post("/api/people/save") { json.encodeToString(ledger.personBook.save(json.decodeFromString<PersonFormState>(it))) }
        post("/api/people/archive") { json.encodeToString(Outcome().also { _ -> ledger.personBook.archive(json.decodeFromString<IdInput>(it).id) }) }
        post("/api/people/settlement/open") { json.encodeToString(ledger.personBook.openSettlement(json.decodeFromString<IdInput>(it).id)) }
        post("/api/people/settlement/correct") { json.encodeToString(ledger.personBook.correctSettlement(json.decodeFromString<IdInput>(it).id)) }
        post("/api/people/settlement/cover") { json.encodeToString(ledger.personBook.cover(json.decodeFromString<SettlementFormState>(it))) }
        post("/api/people/settlement/save") { json.encodeToString(ledger.personBook.save(json.decodeFromString<SettlementFormState>(it))) }
        post("/api/people/create") { json.encodeToString(ledger.createPerson(json.decodeFromString(it))) }
        post("/api/categories/create") { json.encodeToString(ledger.createCategory(json.decodeFromString(it))) }
        post("/api/undo") { json.encodeToString(Outcome().also { ledger.undo() }) }
        get("/api/settings") { json.encodeToString(settings.view()) }
        post("/api/settings/backup") { json.encodeToString(settings.choose(json.decodeFromString(it))) }
        post("/api/settings/backup/now") { json.encodeToString(settings.backUp()) }
        post("/api/settings/folder") { json.encodeToString(Outcome().also { _ -> data?.settings?.openFolder(json.decodeFromString(it)) ?: SettingsBook.show(this.file.parentFile) }) }
        post("/api/settings/folder/pick") { json.encodeToString(PickedFolder(pickFolder(File(json.decodeFromString<PickedFolder>(it).folder.orEmpty()))?.path)) }
        post("/api/settings/restore/open") { json.encodeToString(restoring.prepareRestore(json.decodeFromString(it))) }
        post("/api/settings/restore/discard") { json.encodeToString(Outcome().also { restoring.discardRestore() }) }
        post("/api/settings/restore") {
            val outcome = try {
                restoring.restore()
            } finally {
                data?.let { it.ledger = Ledger(it.database.database) }
            }
            if (data == null) open()
            json.encodeToString(if (data == null) Outcome("BACKUP_RESTORE_APPLY_FAILED") else outcome)
        }
        get("/api/phone") { json.encodeToString(phone.view()) }
        post("/api/phone/code") { json.encodeToString(Outcome().also { phone.newCode() }) }
        post("/api/phone/stop") { json.encodeToString(Outcome().also { phone.stop() }) }
        post("/api/phone/keep") { json.encodeToString(Outcome().also { _ -> phone.keepListening(json.decodeFromString<KeepInput>(it).on) }) }
        // Asked by the window itself. One that stays has its backup once it has been answered, so the window need not wait for it.
        post("/api/closing") {
            val closing = data?.phone?.closing() ?: ClosingView(stays = false, tell = false)
            if (closing.stays) executor.execute(settings::backUpOnClose)
            json.encodeToString(closing)
        }
        http.executor = executor
        http.start()
    }

    private fun open() {
        try {
            data = Data(DesktopDatabase(file))
            failure = null
        } catch (error: Exception) {
            error.printStackTrace()
            failure = error
        }
    }

    private fun start(): StartView = when (val error = failure) {
        null -> StartView(if (ledger.isNew) "FIRST" else "READY", databaseFile = file.path)
        else -> StartView(if (error is NewerSchemaException) "NEWER" else "BROKEN", error.message, file.path, SettingsBook.copiesIn(SettingsBook.backupFolder(file)))
    }

    private fun get(path: String, answer: () -> String) = handle("GET", path) { answer() }

    private fun post(path: String, answer: (String) -> String) = handle("POST", path, answer)

    private fun handle(method: String, path: String, answer: (String) -> String) {
        http.createContext(path) { exchange ->
            exchange.use {
                val given = exchange.requestHeaders.getFirst("Authorization").orEmpty().toByteArray()
                when {
                    !MessageDigest.isEqual(given, authorization) -> exchange.respond(401, "")
                    exchange.requestURI.path != path -> exchange.respond(404, "")
                    exchange.requestMethod != method -> exchange.respond(405, "")
                    else -> try {
                        exchange.respond(200, answer(exchange.requestBody.readBytes().decodeToString()))
                    } catch (error: IllegalArgumentException) {
                        // Not something the interface lets happen: a request it should not have sent.
                        exchange.respond(400, error.message.orEmpty())
                    } catch (error: Exception) {
                        error.printStackTrace()
                        exchange.respond(500, error.message ?: error.javaClass.simpleName)
                    }
                }
            }
        }
    }

    private fun HttpExchange.respond(status: Int, body: String) {
        val bytes = body.toByteArray()
        responseHeaders["Content-Type"] = if (status == 200) "application/json; charset=utf-8" else "text/plain; charset=utf-8"
        sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    /** Lets a save under way finish, and leaves a backup if there is something new to keep. */
    override fun close() {
        data?.phone?.close()
        http.stop(0)
        executor.shutdown()
        executor.awaitTermination(10, TimeUnit.SECONDS)
        data?.run {
            settings.backUpOnClose()
            database.close()
        }
    }
}

/**
 * `<database file> [port]`, or `--installed` from the installed app, for the real one. It is always
 * said, never assumed, so that nothing else opens the real data by accident.
 *
 * The app that starts it writes the key as the first line of its input and holds that open: when the
 * input ends, because the app quit or died, so does the service. For development the key can be in
 * `SUMMA_KEY` instead, and it runs until stopped; `SUMMA_SYNC_PORT` lets it listen for a simulated phone
 * beside the app in use, which has the usual port.
 */
fun main(args: Array<String>) {
    val file = when (val named = requireNotNull(args.firstOrNull()) { "Name the database file." }) {
        "--installed" -> DesktopDatabase.defaultFile().also(::adoptSettings)
        else -> File(named)
    }
    val developmentKey = System.getenv("SUMMA_KEY")
    val key = requireNotNull((developmentKey ?: readlnOrNull())?.takeIf { it.isNotBlank() }) { "No key was given." }
    val server = Server(file, key, args.getOrNull(1)?.toInt() ?: 0, System.getenv("SUMMA_SYNC_PORT")?.toInt() ?: SYNC_PORT)
    println("Listening on ${server.port}")
    if (developmentKey != null) return
    while (System.`in`.read() >= 0) Unit
    server.close()
}

/** `SUMMA_PROFILE` names other preferences than the real ones, for a trial; pair it with another `APPDATA` for the data. */
private fun adoptSettings(database: File) {
    // Without them the app still opens: the folder and the pairing can be chosen again.
    runCatching { SettingsBook.adopt(database, Preferences.userRoot().node("com/gestorfinances/summa" + System.getenv("SUMMA_PROFILE").orEmpty())) }
        .onFailure { it.printStackTrace() }
}
