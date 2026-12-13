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

class ScheduleAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getInstance(appContext)
                val repository = CheckinRepository(db.appSettingsDao(), db.checkinDao())
                val settings = repository.getOrCreateSettings()

                if (action == MonitorScheduler.ACTION_STOP_MONITOR) {
                    MonitorScheduler.stopMonitorService(appContext)
                }
                MonitorScheduler.syncSchedule(appContext, settings, repository)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
