package com.babycheckin.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.babycheckin.app.data.db.AppDatabase
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.service.MonitorScheduler
import com.babycheckin.app.ui.debug.LocationDebugScreen
import com.babycheckin.app.ui.permission.PermissionGuideScreen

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
            var selectedTab by remember { mutableIntStateOf(0) }

            LaunchedEffect(Unit) {
                MonitorScheduler.loadPersistedWakeInfo(applicationContext)
                val settings = repository.getOrCreateSettings()
                MonitorScheduler.syncSchedule(applicationContext, settings, repository)
            }

            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        bottomBar = {
                            NavigationBar {
                                NavigationBarItem(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    icon = { Text("📍") },
                                    label = { Text("定位诊断") },
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    icon = { Text("🛡️") },
                                    label = { Text("后台与权限") },
                                )
                            }
                        },
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                        ) {
                            when (selectedTab) {
                                0 -> LocationDebugScreen(repository = repository)
                                1 -> PermissionGuideScreen(repository = repository)
                            }
                        }
                    }
                }
            }
        }
    }
}
