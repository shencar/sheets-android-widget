package com.example.sheetwidget.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.sheetwidget.worker.SyncWorker

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Log.w("BootReceiver", "Device booted — restarting sync workers")
            SyncWorker.enqueuePeriodicSync(context)
            SyncWorker.enqueueMinuteSync(context)
        }
    }
}
