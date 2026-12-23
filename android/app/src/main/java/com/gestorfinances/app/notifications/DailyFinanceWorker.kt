package com.gestorfinances.app.notifications

import android.content.Context
import androidx.work.*
import com.gestorfinances.app.GestorFinancesApp
import java.util.concurrent.TimeUnit

class DailyFinanceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        (applicationContext as GestorFinancesApp).container.notificationCoordinator.refreshNotifications()
        Result.success()
    } catch (e: java.util.concurrent.CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.retry()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "daily-finance", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DailyFinanceWorker>(1, TimeUnit.DAYS).build(),
            )
        }
    }
}
