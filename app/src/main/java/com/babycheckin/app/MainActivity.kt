package com.babycheckin.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.babycheckin.app.data.db.AppDatabase
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.ui.debug.LocationDebugScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = AppDatabase.getInstance(applicationContext)
        setContent {
            val repository = remember {
                CheckinRepository(
                    settingsDao = db.appSettingsDao(),
                    checkinDao = db.checkinDao(),
                )
            }
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LocationDebugScreen(repository = repository)
                }
            }
        }
    }
}
