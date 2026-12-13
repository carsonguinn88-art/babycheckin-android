package com.babycheckin.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.babycheckin.app.data.db.AppDatabase
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.service.MonitorScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_TIMEZONE_CHANGED
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getInstance(appContext)
                val repository = CheckinRepository(db.appSettingsDao(), db.checkinDao())
                val settings = repository.getOrCreateSettings()
                MonitorScheduler.syncSchedule(appContext, settings, repository)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
