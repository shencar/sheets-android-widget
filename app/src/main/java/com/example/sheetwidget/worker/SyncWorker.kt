package com.example.sheetwidget.worker

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.sheetwidget.data.DataStoreManager
import com.example.sheetwidget.data.SheetsRepository
import com.example.sheetwidget.widget.PortfolioWidget
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: SheetsRepository,
    private val dataStoreManager: DataStoreManager
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        Log.w(TAG, "SyncWorker starting")

        val manager = GlanceAppWidgetManager(applicationContext)
        val glanceIds = manager.getGlanceIds(PortfolioWidget::class.java)

        if (glanceIds.isEmpty()) {
            Log.w(TAG, "No widgets active, skipping sync")
            return Result.success()
        }

        var anyFailed = false

        for (glanceId in glanceIds) {
            val appWidgetId = manager.getAppWidgetId(glanceId)
            val result = repository.syncWidget(appWidgetId)
            result.onFailure { e ->
                Log.e(TAG, "Failed to sync widget $appWidgetId", e)
                anyFailed = true
            }
            result.onSuccess {
                Log.w(TAG, "Synced widget $appWidgetId: ${it.rows.size} rows, headers=${it.headers}")
            }
        }

        // Update all widget instances
        PortfolioWidget().updateAll(applicationContext)

        return if (anyFailed) Result.retry() else Result.success()
    }

    companion object {
        private const val TAG = "SyncWorker"
        private const val WORK_NAME = "sheet_widget_sync"

        fun enqueuePeriodicSync(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(
                15, TimeUnit.MINUTES
            ).build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun enqueueSingleSync(context: Context) {
            val request = androidx.work.OneTimeWorkRequestBuilder<SyncWorker>().build()
            WorkManager.getInstance(context).enqueue(request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
