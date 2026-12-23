package com.gestorfinances.app.ui.categories

import com.gestorfinances.app.ui.common.DeleteUndoHandler
import com.gestorfinances.app.data.repository.withoutRefundRows
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gestorfinances.app.data.repository.AnalysisRepository
import com.gestorfinances.app.data.repository.BudgetEvaluation
import com.gestorfinances.app.data.repository.BudgetRepository
import com.gestorfinances.app.data.repository.CategoryKind
import com.gestorfinances.app.data.repository.CategoryRecord
import com.gestorfinances.app.data.repository.CategoryRepository
import com.gestorfinances.app.data.repository.MovementRepository
import com.gestorfinances.app.data.repository.MovementSummary
import com.gestorfinances.app.data.repository.TemplateRepository
import com.gestorfinances.app.ui.common.EntityColorPalette
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CategoriesViewModel(
    private val categoryRepository: CategoryRepository,
    private val analysisRepository: AnalysisRepository,
    private val movementRepository: MovementRepository,
    private val budgetRepository: BudgetRepository,
    private val templateRepository: TemplateRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val archiving = CategoryArchiving(categoryRepository, movementRepository, templateRepository, budgetRepository)
    private val _state = MutableStateFlow(CategoriesUiState())
    val state: StateFlow<CategoriesUiState> = _state.asStateFlow()

    /** A save under way: a second tap on the button must not record it twice. */
    private var saving = false

    fun onScreenShown() {
        refreshCategories()
    }

    fun onAddClicked() {
        _state.value = _state.value.copy(form = newCategoryForm(_state.value.categories, EntityColorPalette.first().hex))
    }

    fun onEditClicked(category: CategoryRecord) {
        _state.value = _state.value.copy(form = category.toFormState())
    }

    fun onArchiveClicked(category: CategoryRecord) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { archiving.candidate(category) } }
            _state.value = result.fold(
                onSuccess = { _state.value.copy(archiveCandidate = it) },
                onFailure = { _state.value.copy(errorMessage = it.message ?: it.javaClass.simpleName) },
            )
        }
    }

    fun onArchiveDismissed() {
        _state.value = _state.value.copy(archiveCandidate = null)
    }

    fun onArchiveConfirmed(onSuccess: DeleteUndoHandler = {}) {
        val category = _state.value.archiveCandidate?.category ?: return
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { archiving.archive(category) } }
            result.fold(
                onSuccess = { archived ->
                    _state.value = _state.value.copy(archiveCandidate = null)
                    refreshCategories()
                    onSuccess { undoDelete(archived) }
                },
                onFailure = {
                    _state.value = _state.value.copy(
                        archiveCandidate = null,
                        errorMessage = it.message ?: it.javaClass.simpleName,
                    )
                },
            )
        }
    }

    private suspend fun undoDelete(archived: ArchivedCategory): Boolean {
        val result = withContext(ioDispatcher) { runCatching { archiving.undo(archived) } }
        result.fold(
            onSuccess = { refreshCategories() },
            onFailure = { _state.value = _state.value.copy(errorMessage = it.message ?: it.javaClass.simpleName) },
        )
        return result.isSuccess
    }

    fun onFormChanged(form: CategoryFormState) {
        _state.value = _state.value.copy(form = form)
    }

    fun onFormDismissed() {
        _state.value = _state.value.copy(form = null)
    }

    fun onSaveClicked() {
        val form = _state.value.form ?: return
        val draft = when (val save = form.check(_state.value.categories)) {
            is CategorySave.Invalid -> {
                _state.value = _state.value.copy(form = form.copy(problem = save.problem, errorField = save.field))
                return
            }
            is CategorySave.Ready -> save.draft
        }
        val now = Instant.now().toString()
        if (saving) return
        saving = true
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { runCatching { categoryRepository.save(form, draft, now) } }
            result.fold(
                onSuccess = {
                    _state.value = _state.value.copy(form = null)
                    refreshCategories()
                    // The category page the form was opened over now shows different details.
                    _state.value.flowDetail?.let { onCategoryDetailOpened(it.category.id) }
                },
                onFailure = {
                    _state.value = _state.value.copy(
                        form = form.copy(errorMessage = it.message ?: it.javaClass.simpleName),
                    )
                },
            )
        }.invokeOnCompletion { saving = false }
    }

    /** Opens the category page: the category with its movements (its subcategories' too) and budget. */
    fun onCategoryDetailOpened(categoryId: String) {
        refreshCategories()
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching {
                    val category = requireNotNull(categoryRepository.getActive(categoryId)) { "Category not found." }
                    CategoryFlowDetailState(
                        category = category,
                        entries = movementRepository.listActiveForCategory(categoryId).withoutRefundRows(),
                        budgetEvaluation = budgetRepository.categoryEvaluations(
                            today = LocalDate.now(),
                            categoryParentById = categoryRepository.listActive().associate { it.id to it.parentId },
                        )[categoryId],
                    )
                }
            }
            _state.value = result.fold(
                onSuccess = { _state.value.copy(flowDetail = it) },
                onFailure = { error ->
                    val message = error.message ?: error.javaClass.simpleName
                    val open = _state.value.flowDetail
                    if (open != null) {
                        _state.value.copy(flowDetail = open.copy(errorMessage = message))
                    } else {
                        _state.value.copy(errorMessage = message)
                    }
                },
            )
        }
    }

    private fun refreshCategories() {
        viewModelScope.launch {
            // Only a first load shows as loading: a reload keeps the list on screen.
            _state.value = _state.value.copy(isLoading = _state.value.categories.isEmpty(), errorMessage = null)
            val result = withContext(ioDispatcher) {
                runCatching {
                    val categories = categoryRepository.listActive()
                    Triple(categories, loadMonthSpend(), loadYearSpend()) to loadTotals()
                }
            }
            _state.value = result.fold(
                onSuccess = { (spend, totals) ->
                    val (categories, month, year) = spend
                    // An income category's figure is its income; any other's is what it spent. One
                    // that takes both also has an income figure, shown under Ingressos.
                    val incomeOnly = categories.filter { it.kind == CategoryKind.INCOME }.map { it.id }.toSet()
                    val figure = { flows: Map<String, CategoryFlow> ->
                        flows.mapValues { (id, flow) -> if (id in incomeOnly) flow.incomeCents else flow.expenseCents }
                    }
                    _state.value.copy(
                        categories = categories,
                        monthSpend = figure(month),
                        yearSpend = figure(year),
                        monthIncome = month.mapValues { it.value.incomeCents },
                        yearIncome = year.mapValues { it.value.incomeCents },
                        totals = totals,
                        isLoading = false,
                    )
                },
                onFailure = {
                    _state.value.copy(
                        isLoading = false,
                        errorMessage = it.message ?: it.javaClass.simpleName,
                    )
                },
            )
        }
    }

    /** Canonical actual spend (or income) per category for this month, both ends inclusive. */
    private fun loadMonthSpend(): Map<String, CategoryFlow> {
        val month = YearMonth.now()
        return spendByCategory(month.atDay(1), month.plusMonths(1).atDay(1))
    }

    private fun loadYearSpend(): Map<String, CategoryFlow> {
        val year = LocalDate.now().year
        return spendByCategory(LocalDate.of(year, 1, 1), LocalDate.of(year + 1, 1, 1))
    }

    /** The analysis queries take an exclusive end: [until] is the first day after the period. */
    private fun spendByCategory(from: LocalDate, until: LocalDate): Map<String, CategoryFlow> =
        runCatching {
            analysisRepository.actualByCategory(fromDate = from.toString(), toDate = until.toString())
                .mapNotNull { row -> row.categoryId?.let { it to CategoryFlow(row.expenseCents, row.incomeCents) } }
                .toMap()
        }.getOrDefault(emptyMap())

    /** Canonical actual income and expense for this month and this year, uncategorised included. */
    private fun loadTotals(): CategoryPeriodTotals {
        val month = YearMonth.now()
        val year = LocalDate.now().year
        val monthTotals = analysisRepository.periodTotals(month.atDay(1).toString(), month.plusMonths(1).atDay(1).toString())
        val yearTotals = analysisRepository.periodTotals(LocalDate.of(year, 1, 1).toString(), LocalDate.of(year + 1, 1, 1).toString())
        return CategoryPeriodTotals(
            monthExpenseCents = monthTotals.actualExpenseCents,
            monthIncomeCents = monthTotals.actualIncomeCents,
            yearExpenseCents = yearTotals.actualExpenseCents,
            yearIncomeCents = yearTotals.actualIncomeCents,
        )
    }
}

data class CategoryPeriodTotals(
    val monthExpenseCents: Long,
    val monthIncomeCents: Long,
    val yearExpenseCents: Long,
    val yearIncomeCents: Long,
)

data class CategoriesUiState(
    val categories: List<CategoryRecord> = emptyList(),
    val monthSpend: Map<String, Long> = emptyMap(),
    val yearSpend: Map<String, Long> = emptyMap(),
    /** Income per category, for the Ingressos section (a category that takes both appears there too). */
    val monthIncome: Map<String, Long> = emptyMap(),
    val yearIncome: Map<String, Long> = emptyMap(),
    val totals: CategoryPeriodTotals? = null,
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val form: CategoryFormState? = null,
    val archiveCandidate: CategoryArchiveCandidate? = null,
    val flowDetail: CategoryFlowDetailState? = null,
)

data class CategoryFlowDetailState(
    val category: CategoryRecord,
    val entries: List<MovementSummary> = emptyList(),
    val budgetEvaluation: BudgetEvaluation? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

/** A category's canonical actual expense and income over a period. */
private data class CategoryFlow(val expenseCents: Long, val incomeCents: Long)
