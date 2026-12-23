package com.gestorfinances.app.ui.budgets

import android.graphics.Bitmap
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.gestorfinances.app.data.db.PlanDetails
import com.gestorfinances.app.data.repository.BudgetMonthPlan
import com.gestorfinances.app.data.repository.PlanRest
import com.gestorfinances.app.data.repository.BudgetPeriod
import com.gestorfinances.app.data.repository.BudgetScope
import com.gestorfinances.app.data.repository.BudgetSummary
import com.gestorfinances.app.data.repository.CategoryKind
import com.gestorfinances.app.data.repository.CategoryNature
import com.gestorfinances.app.data.repository.CategoryRecord
import com.gestorfinances.app.data.repository.DefaultPlanInclusions
import com.gestorfinances.app.data.repository.MovementType
import com.gestorfinances.app.domain.rules.RecurrenceFrequency
import com.gestorfinances.app.data.repository.TemplateStatus
import com.gestorfinances.app.data.repository.TemplateSummary
import com.gestorfinances.app.domain.rules.Bill
import com.gestorfinances.app.domain.rules.MonthPlan
import com.gestorfinances.app.domain.rules.PlanPart
import com.gestorfinances.app.domain.rules.planWeeks
import com.gestorfinances.app.ui.theme.GestorFinancesTheme
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** UI fixtures only: no personal database or app startup. */
class BudgetsContentTest {
    @get:Rule val compose = createComposeRule()
    private var opened: String? = null
    private val dark = mutableStateOf(false)
    private val saving = mutableStateOf(false)
    private val today = LocalDate.of(2026, 12, 19)
    private val month = YearMonth.from(today)
    private val state = mutableStateOf(BudgetsUiState())

    @Test
    fun withoutAPlanTheHeroShowsTheMonthsSpendingAndOffersOne() {
        show(BudgetMonthPlan(
            total = null,
            compartments = emptyList(),
            plan = MonthPlan(PlanPart(null, 12000), emptyMap(), 0, 0, 12000, 0, 0, 0, null, emptyList(), 0, 0,
                weeks = planWeeks(month, today, null, listOf(today to 12000L))),
            inclusions = DefaultPlanInclusions,
            overlappingBudgetIds = emptySet(),
        ))
        compose.onNodeWithText("Defineix quant vols estalviar i què pots gastar cada setmana.").assertIsDisplayed()
        compose.onNodeWithText("Edita").assertDoesNotExist()
        compose.onNodeWithText("Crea el pressupost").performClick()
        compose.runOnIdle { assertEquals("plan", opened) }
        compose.onNodeWithText("Nou límit").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("part", opened) }
        capture("budget-empty.png")
    }

    @Test
    fun theMonthIsABarThatTellsEachPartAndItsTabs() {
        show(planned())
        compose.onNodeWithText("1.120,00\u00A0€").assertIsDisplayed()
        compose.onNodeWithText("de 1.500,00\u00A0€").assertIsDisplayed()
        capture("budget-light.png")
        // A part tells itself, opens what is behind it, and is let go with another tap.
        val fun_ = compose.onNodeWithContentDescription("Oci: 75,00\u00A0€")
        fun_.performClick()
        compose.onNodeWithText("Superat en 15,00\u00A0€").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("fun", opened) }
        capture("budget-picked.png")
        fun_.performClick()
        compose.onNodeWithText("Toca un color per saber què és").assertIsDisplayed()
        compose.onNodeWithContentDescription("Estalvi: 400,00\u00A0€").performClick()
        compose.onNodeWithText("Si gastes tot el límit").assertIsDisplayed()
        compose.onNodeWithContentDescription("Per gastar: 260,00\u00A0€").performClick()
        compose.onNodeWithText("Aquesta setmana, 62,00\u00A0€").assertIsDisplayed()
        // A finger drawn along it stops at whatever is under it.
        compose.onNodeWithContentDescription("Menjar: 210,00\u00A0€").performTouchInput { swipe(center, center + Offset(width * 3f, 0f), 300) }
        compose.onNodeWithText("Dins d’altres categories").assertIsDisplayed()
        // The exceeded limit comes before the one that takes more.
        val over = compose.onNodeWithText("Oci").performScrollTo().fetchSemanticsNode().positionInRoot.y
        assertTrue(over < compose.onNodeWithText("Menjar").fetchSemanticsNode().positionInRoot.y)
        compose.onNodeWithText("Altres").performScrollTo()
        compose.onNodeWithText("Regals").performScrollTo().assertIsDisplayed()
        capture("budget-rest.png")
        compose.onNodeWithText("Altres").performScrollTo().performClick()
        compose.onNodeWithText("Regals").assertDoesNotExist()
        compose.onNodeWithText("Edita").performClick()
        compose.runOnIdle { assertEquals("edit", opened) }

        compose.onNodeWithText("Setmanes").performScrollTo().performClick()
        // This week comes open; another takes its place.
        compose.onNodeWithText("Mercat").performScrollTo().assertIsDisplayed()
        capture("budget-weeks.png")
        compose.onNodeWithText("Dies 7–13").performScrollTo().performClick()
        compose.onNodeWithText("Mercat").assertDoesNotExist()
        compose.onNodeWithText("Sopar").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("9", opened) }

        compose.onNodeWithText("Per pagar").performScrollTo().performClick()
        compose.onNodeWithText("Gimnàs").performScrollTo().assertIsDisplayed()
        capture("budget-due.png")
        compose.onNodeWithText("Recurrents").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("recurring", opened) }
        compose.runOnIdle { dark.value = true }
        capture("budget-due-dark.png")
        compose.onNodeWithText("Categories").performScrollTo().performClick()
        capture("budget-dark.png")
    }

    @Test
    fun theSavingPageShowsTheMonthsBefore() {
        saving.value = true
        show(planned())
        compose.onNodeWithText("Objectius").assertIsDisplayed()
        compose.onNodeWithContentDescription("Octubre: -120,00\u00A0€").assertIsDisplayed()
        capture("budget-saving.png")
    }

    @Test
    fun aClosedMonthTellsWhatItKept() {
        show(planned(closed = true), LocalDate.of(2027, 1, 5))
        compose.onNodeWithText("1.120,00\u00A0€").assertIsDisplayed()
        compose.onNodeWithContentDescription("Estalvi: 780,00\u00A0€").performClick()
        compose.onNodeWithText("Objectiu: 400,00\u00A0€").assertIsDisplayed()
        capture("budget-closed.png")
        compose.onNodeWithText("Per pagar").performClick()
        compose.onNodeWithText("No queda res per pagar.").assertIsDisplayed()
    }

    @Test
    fun largeTextOnANarrowPhoneKeepsNamesAndAmounts() {
        fontScale.value = 1.5f
        show(planned())
        compose.onNodeWithText("Menjar").performScrollTo().assertIsDisplayed()
        capture("budget-large.png")
    }

    private val fontScale = mutableStateOf<Float?>(null)

    private fun planned(closed: Boolean = false): BudgetMonthPlan {
        val ordinary = listOf(Triple(3, 13000L, "Compra"), Triple(9, 14600L, "Sopar"), Triple(15, 6400L, "Mercat")).map { (day, cents, name) ->
            PlanDetails("$day", name, null, month.atDay(day).toString(), "food", null, 0, null, cents, 0, 1)
        }
        val spending = ordinary.map { LocalDate.parse(it.date) to it.net }
        fun limit(id: String, name: String, cents: Long) = BudgetSummary(id, BudgetScope.CATEGORY, id, name, tripId = null,
            tripName = null, period = BudgetPeriod.MONTHLY, limitAmountCents = cents, alertThresholdPercent = null,
            categoryColor = if (id == "food") "#D98350" else "#6F9197")
        return BudgetMonthPlan(
            total = BudgetSummary("t", BudgetScope.OVERALL_MONTH, null, null, tripId = null, tripName = null,
                period = BudgetPeriod.MONTHLY, limitAmountCents = 150000, alertThresholdPercent = null, savingTargetCents = 40000),
            compartments = listOf(limit("food", "Menjar", 26000), limit("fun", "Oci", 6000)),
            plan = MonthPlan(
                total = PlanPart(150000, 112000, if (closed) 0 else 7000),
                compartments = mapOf("food" to PlanPart(26000, 21000), "fun" to PlanPart(6000, 7500)),
                paidCommitmentCents = 78000, periodicActualCents = 0, ordinaryCents = 34000, excludedCents = 0,
                commitmentsCents = 85000, provisionCents = 5000, weekLeftCents = if (closed) null else 6200, bills = if (closed) emptyList() else bills,
                regularIncomeCents = 190000, actualIncomeCents = 190000,
                weeks = planWeeks(month, today, if (closed) null else 60000, spending),
                ordinary = ordinary,
            ),
            inclusions = DefaultPlanInclusions,
            overlappingBudgetIds = emptySet(),
            rest = PlanRest(PlanPart(118000, 83500, if (closed) 0 else 7000), listOf("home" to PlanPart(null, 78000), "gifts" to PlanPart(null, 4300), null to PlanPart(null, 1200))),
        )
    }

    private val bills = listOf(
        bill("Lloguer", month.atDay(1), 70000, paid = true),
        bill("Internet", month.atDay(8), 8000, paid = true),
        bill("Gimnàs", month.atDay(28), 4000),
        bill("Mòbil", month.atDay(30), 3000),
        bill("Assegurança", LocalDate.of(2027, 3, 12), 60000, provision = 5000),
    )

    private fun bill(name: String, date: LocalDate, cents: Long, paid: Boolean = false, provision: Long? = null) = Bill(
        template = TemplateSummary(id = name, type = MovementType.EXPENSE, amountCents = cents, accountId = "a", accountName = "Banc",
            destAccountId = null, destAccountName = null, categoryId = "home", categoryName = "Casa", name = name, payee = null,
            notes = null, splitConfig = null, frequency = RecurrenceFrequency.MONTHLY, intervalCount = null, customUnit = null,
            dayOfMonth = null, weekday = null, nextDueDate = date.toString(), amountIsVariable = false, amountFlexCents = null,
            dateFlexDays = null, leadNotificationDays = null, status = TemplateStatus.ACTIVE, createdAt = "", updatedAt = "", archivedAt = null),
        date = date, ownerCents = cents, refundCents = 0, provisionCents = provision, paid = paid, periodic = provision != null,
    )

    private fun show(plan: BudgetMonthPlan, now: LocalDate = today) {
        state.value = BudgetsUiState(isLoading = false, today = now, selectedMonth = month, plan = plan,
            categories = listOf(category("food", "Menjar", "#D98350", "restaurant"), category("fun", "Oci", "#6F9197", "movie"), category("home", "Casa", "#B5718A", "home"), category("gifts", "Regals", "#7F86E0", "gift")),
            savings = listOf(31000L, 8000L, -12000L, 22000L, 78000L).mapIndexed { i, cents -> month.minusMonths(4L - i) to cents }.toMap())
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale.value ?: density.fontScale)) {
                GestorFinancesTheme(darkTheme = dark.value) {
                    Surface {
                        if (saving.value) BudgetSavingContent(state.value, onBack = {}, onOpenGoals = {})
                        else BudgetsContent(
                            state = state.value,
                            modifier = if (fontScale.value == null) Modifier else Modifier.width(340.dp),
                            onBack = {},
                            onAddPart = { opened = "part" },
                            onEditPlan = { opened = "edit" },
                            onCreatePlan = { opened = "plan" },
                            onAddYearly = {},
                            onMonthSelected = {},
                            onEdit = {},
                            onOpenSaving = { opened = "saving" },
                            onOpenRecurring = { opened = "recurring" },
                            onOpenCategory = { opened = it },
                            onOpenMovement = { opened = it },
                            onRestToggled = { state.value = state.value.copy(restOpen = !state.value.restOpen) },
                            onRetry = {},
                        )
                    }
                }
            }
        }
    }

    private fun category(id: String, name: String, color: String, icon: String) =
        CategoryRecord(id, name, CategoryKind.EXPENSE, CategoryNature.VARIABLE, parentId = null, icon = icon, color = color, displayOrder = 0, createdAt = "", updatedAt = "", archivedAt = null)

    private fun capture(name: String) {
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, name).outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
