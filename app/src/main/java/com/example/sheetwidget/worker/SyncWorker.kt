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
        val appsScriptUrl = dataStoreManager.getAppsScriptUrl()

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

            // Fetch chart image from Apps Script if configured
            if (appsScriptUrl != null) {
                val config = dataStoreManager.getWidgetConfig(appWidgetId)
                if (config != null && config.chartType != "auto" && config.chartIndex != null) {
                    val chartTab = config.chartTabName ?: config.tabName ?: continue
                    try {
                        val bitmap = repository.fetchChartImage(
                            appsScriptUrl, config.spreadsheetId, chartTab, config.chartIndex
                        )
                        if (bitmap != null) {
                            repository.saveChartImage(appWidgetId, bitmap)
                            Log.w(TAG, "Chart image saved for widget $appWidgetId")
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to fetch chart image for widget $appWidgetId", e)
                    }
                }
            }
        }

        // Update all widget instances
        PortfolioWidget().updateAll(applicationContext)

        // Re-enqueue the next 1-minute sync
        enqueueMinuteSync(applicationContext)

        return if (anyFailed) Result.retry() else Result.success()
    }

    companion object {
        private const val TAG = "SyncWorker"
        private const val WORK_NAME = "sheet_widget_sync"
        private const val MINUTE_WORK_NAME = "sheet_widget_minute_sync"
        private const val MINUTE_SYNC_TAG = "minute_sync"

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

        /** Enqueue a repeating 1-minute sync chain using one-time work requests. */
        fun enqueueMinuteSync(context: Context) {
            val request = androidx.work.OneTimeWorkRequestBuilder<SyncWorker>()
                .setInitialDelay(1, TimeUnit.MINUTES)
                .addTag(MINUTE_SYNC_TAG)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                MINUTE_WORK_NAME,
                androidx.work.ExistingWorkPolicy.REPLACE,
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
