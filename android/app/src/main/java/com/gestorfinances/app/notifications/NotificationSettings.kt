package com.gestorfinances.app.notifications

import android.content.Context
import com.gestorfinances.app.domain.rules.PaceObservation
import java.time.LocalDate

const val DEFAULT_RECURRING_LEAD_DAYS = 1

data class NotificationSettings(
    /** Days of notice ahead of a recurring item's date; 0 gives no notice ahead. */
    val recurringLeadDays: Int = DEFAULT_RECURRING_LEAD_DAYS,
    /** A reminder on the day a recurring item is expected. */
    val recurringDueTodayEnabled: Boolean = true,
    /** A reminder once a recurring item's date (and its margin) has passed unrecorded. */
    val recurringOverdueEnabled: Boolean = true,
    val budgetAlertsEnabled: Boolean = true,
    val lowBalanceAlertsEnabled: Boolean = true,
    /** An alert when automatic backups have stopped working. */
    val backupAlertsEnabled: Boolean = true,
)

interface NotificationSettingsRepository {
    fun loadSettings(): NotificationSettings
    fun saveSettings(settings: NotificationSettings)
}

class NotificationPreferences(context: Context) : NotificationSettingsRepository {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadSettings(): NotificationSettings =
        NotificationSettings(
            recurringLeadDays = prefs.getInt(KEY_RECURRING_LEAD_DAYS, DEFAULT_RECURRING_LEAD_DAYS),
            recurringDueTodayEnabled = prefs.getBoolean(KEY_RECURRING_DUE_TODAY, true),
            recurringOverdueEnabled = prefs.getBoolean(KEY_RECURRING_OVERDUE, true),
            budgetAlertsEnabled = prefs.getBoolean(KEY_BUDGET_ALERTS, true),
            lowBalanceAlertsEnabled = prefs.getBoolean(KEY_LOW_BALANCE_ALERTS, true),
            backupAlertsEnabled = prefs.getBoolean(KEY_BACKUP_ALERTS, true),
        )

    override fun saveSettings(settings: NotificationSettings) {
        prefs.edit()
            .putInt(KEY_RECURRING_LEAD_DAYS, settings.recurringLeadDays)
            .putBoolean(KEY_RECURRING_DUE_TODAY, settings.recurringDueTodayEnabled)
            .putBoolean(KEY_RECURRING_OVERDUE, settings.recurringOverdueEnabled)
            .putBoolean(KEY_BUDGET_ALERTS, settings.budgetAlertsEnabled)
            .putBoolean(KEY_LOW_BALANCE_ALERTS, settings.lowBalanceAlertsEnabled)
            .putBoolean(KEY_BACKUP_ALERTS, settings.backupAlertsEnabled)
            .apply()
    }

    fun scheduledRecurringKeys(): Set<String> =
        prefs.getStringSet(KEY_SCHEDULED_RECURRING, emptySet()).orEmpty().toSet()

    fun saveScheduledRecurringKeys(keys: Set<String>) {
        prefs.edit().putStringSet(KEY_SCHEDULED_RECURRING, keys).apply()
    }

    fun hasRecurringReminderFired(key: String): Boolean =
        prefs.getBoolean("$KEY_RECURRING_FIRED_PREFIX$key", false)

    fun markRecurringReminderFired(key: String) {
        prefs.edit().putBoolean("$KEY_RECURRING_FIRED_PREFIX$key", true).apply()
    }

    fun hasBudgetAlertFired(key: String): Boolean =
        prefs.getBoolean("$KEY_BUDGET_FIRED_PREFIX$key", false)

    fun markBudgetAlertFired(key: String) {
        prefs.edit().putBoolean("$KEY_BUDGET_FIRED_PREFIX$key", true).apply()
    }

    fun hasBackupAlertFired(key: String): Boolean =
        prefs.getBoolean("$KEY_BACKUP_FIRED_PREFIX$key", false)

    fun markBackupAlertFired(key: String) {
        prefs.edit().putBoolean("$KEY_BACKUP_FIRED_PREFIX$key", true).apply()
    }

    fun loadPace(): PaceObservation? {
        val first = prefs.getString("paceFirst", null) ?: return null
        val last = prefs.getString("paceLast", null) ?: return null
        return PaceObservation(LocalDate.parse(first), LocalDate.parse(last))
    }

    fun savePace(value: PaceObservation?) {
        prefs.edit().putString("paceFirst", value?.first?.toString()).putString("paceLast", value?.last?.toString()).apply()
    }

    internal val delivery get() = prefs

    internal fun obsoleteKeys(): Set<String> = prefs.all.keys.filter {
        it.startsWith(KEY_LOW_BALANCE_ACTIVE_PREFIX) ||
            (it.startsWith(KEY_BUDGET_FIRED_PREFIX) && ":trip:" !in it)
    }.toSet()

    internal fun obsoleteId(key: String) = if (key.startsWith(KEY_LOW_BALANCE_ACTIVE_PREFIX))
        stableId("low:" + key.removePrefix(KEY_LOW_BALANCE_ACTIVE_PREFIX))
    else stableId("budget:" + key.removePrefix(KEY_BUDGET_FIRED_PREFIX))

    private companion object {
        const val PREFS_NAME = "finance_notifications"
        const val KEY_RECURRING_LEAD_DAYS = "recurring_lead_days"
        const val KEY_RECURRING_DUE_TODAY = "recurring_due_today_enabled"
        const val KEY_RECURRING_OVERDUE = "recurring_overdue_enabled"
        const val KEY_BACKUP_ALERTS = "backup_alerts_enabled"
        const val KEY_BACKUP_FIRED_PREFIX = "backup_fired:"
        const val KEY_BUDGET_ALERTS = "budget_alerts_enabled"
        const val KEY_LOW_BALANCE_ALERTS = "low_balance_alerts_enabled"
        const val KEY_SCHEDULED_RECURRING = "scheduled_recurring_keys"
        const val KEY_RECURRING_FIRED_PREFIX = "recurring_fired:"
        const val KEY_BUDGET_FIRED_PREFIX = "budget_fired:"
        const val KEY_LOW_BALANCE_ACTIVE_PREFIX = "low_balance_active:"
    }
}
