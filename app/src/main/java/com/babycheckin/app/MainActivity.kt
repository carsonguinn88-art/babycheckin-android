package com.babycheckin.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.babycheckin.app.data.db.AppDatabase
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.service.MonitorScheduler
import com.babycheckin.app.ui.debug.LocationDebugScreen
import com.babycheckin.app.ui.permission.PermissionGuideScreen
import com.babycheckin.app.ui.settings.SettingsScreen
import com.babycheckin.app.ui.stats.StatsScreen
import com.babycheckin.app.ui.theme.BabyCheckinTheme
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.HairlineDivider
import com.babycheckin.app.ui.today.TodayScreen
import kotlinx.coroutines.launch

private enum class SubPage(val title: String) {
    NONE(""),
    LOCATION_DEBUG("实时定位诊断"),
    PERMISSION_GUIDE("后台监测与权限自检"),
}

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
            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()

            var selectedTab by remember { mutableIntStateOf(0) }
            var subPage by remember { mutableStateOf(SubPage.NONE) }

            fun showMessage(msg: String) {
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(msg)
                }
            }

            BackHandler(enabled = subPage != SubPage.NONE) {
                subPage = SubPage.NONE
            }

            LaunchedEffect(Unit) {
                MonitorScheduler.loadPersistedWakeInfo(applicationContext)
                val settings = repository.getOrCreateSettings()
                MonitorScheduler.syncSchedule(applicationContext, settings, repository)
            }

            BabyCheckinTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = BabyColors.SurfaceBg,
                ) {
                    Scaffold(
                        containerColor = BabyColors.SurfaceBg,
                        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                        topBar = {
                            if (subPage != SubPage.NONE) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(BabyColors.CardBg),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TextButton(onClick = { subPage = SubPage.NONE }) {
                                            Text("← 返回", color = BabyColors.Primary)
                                        }
                                        Text(
                                            text = subPage.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    HairlineDivider()
                                }
                            }
                        },
                        bottomBar = {
                            if (subPage == SubPage.NONE) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    HairlineDivider()
                                    NavigationBar(
                                        containerColor = BabyColors.CardBg,
                                        tonalElevation = 0.dp,
                                    ) {
                                        val navColors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = BabyColors.Primary,
                                            selectedTextColor = BabyColors.Primary,
                                            indicatorColor = BabyColors.PrimarySoft,
                                            unselectedIconColor = BabyColors.TextSecondary,
                                            unselectedTextColor = BabyColors.TextSecondary,
                                        )
                                        NavigationBarItem(
                                            selected = selectedTab == 0,
                                            onClick = { selectedTab = 0 },
                                            icon = { Text("🏠") },
                                            label = { Text("今日") },
                                            colors = navColors,
                                        )
                                        NavigationBarItem(
                                            selected = selectedTab == 1,
                                            onClick = { selectedTab = 1 },
                                            icon = { Text("📊") },
                                            label = { Text("统计") },
                                            colors = navColors,
                                        )
                                        NavigationBarItem(
                                            selected = selectedTab == 2,
                                            onClick = { selectedTab = 2 },
                                            icon = { Text("⚙️") },
                                            label = { Text("设置") },
                                            colors = navColors,
                                        )
                                    }
                                }
                            }
                        },
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                        ) {
                            when (subPage) {
                                SubPage.LOCATION_DEBUG -> {
                                    LocationDebugScreen(repository = repository)
                                }
                                SubPage.PERMISSION_GUIDE -> {
                                    PermissionGuideScreen(repository = repository)
                                }
                                SubPage.NONE -> {
                                    when (selectedTab) {
                                        0 -> TodayScreen(
                                            repository = repository,
                                            onNavigateToPermissionGuide = {
                                                subPage = SubPage.PERMISSION_GUIDE
                                            },
                                            onNavigateToSettings = {
                                                selectedTab = 2
                                            },
                                            onShowMessage = ::showMessage,
                                        )
                                        1 -> StatsScreen(
                                            repository = repository,
                                            onShowMessage = ::showMessage,
                                        )
                                        2 -> SettingsScreen(
                                            repository = repository,
                                            onOpenLocationDebug = {
                                                subPage = SubPage.LOCATION_DEBUG
                                            },
                                            onOpenPermissionGuide = {
                                                subPage = SubPage.PERMISSION_GUIDE
                                            },
                                            onShowMessage = ::showMessage,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
