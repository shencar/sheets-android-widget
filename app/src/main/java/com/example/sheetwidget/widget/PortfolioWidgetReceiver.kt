package com.example.sheetwidget.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import com.example.sheetwidget.worker.SyncWorker

class PortfolioWidgetReceiver : GlanceAppWidgetReceiver() {

    override val glanceAppWidget: GlanceAppWidget = PortfolioWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        // Start periodic sync when the first widget is added
        SyncWorker.enqueuePeriodicSync(context)
        SyncWorker.enqueueMinuteSync(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        // Cancel sync when the last widget is removed
        SyncWorker.cancel(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        // Clean up config/cache for deleted widgets
        // Note: can't use Hilt here, use manual instantiation
        val dsManager = com.example.sheetwidget.data.DataStoreManager(context)
        val db = androidx.room.Room.databaseBuilder(
            context,
            com.example.sheetwidget.data.SheetDatabase::class.java,
            "sheet_widget.db"
        ).build()

        kotlinx.coroutines.runBlocking {
            appWidgetIds.forEach { id ->
                dsManager.removeWidgetConfig(id)
                db.sheetDataDao().deleteByWidgetId(id)
            }
        }
        db.close()
    }
}
