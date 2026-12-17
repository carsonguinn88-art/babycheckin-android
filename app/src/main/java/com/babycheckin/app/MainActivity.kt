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
import com.babycheckin.app.ui.onboarding.OnboardingPreferences
import com.babycheckin.app.ui.onboarding.OnboardingScreen
import com.babycheckin.app.ui.permission.PermissionGuideScreen
import com.babycheckin.app.ui.settings.AdvancedToolsScreen
import com.babycheckin.app.ui.settings.SettingsScreen
import com.babycheckin.app.ui.stats.StatsScreen
import com.babycheckin.app.ui.theme.BabyCheckinSnackbarHost
import com.babycheckin.app.ui.theme.BabyCheckinTheme
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.HairlineDivider
import com.babycheckin.app.ui.today.TodayScreen
import kotlinx.coroutines.launch

private sealed interface AppRoute {
    data object MainTabs : AppRoute
    data class Sub(val title: String, val kind: SubKind) : AppRoute
}

private enum class SubKind {
    ADVANCED_TOOLS,
    PERMISSION_GUIDE,
    LOCATION_DEBUG,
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

            var showOnboarding by remember {
                mutableStateOf(OnboardingPreferences.shouldShowOnboarding(applicationContext))
            }
            var selectedTab by remember { mutableIntStateOf(0) }
            var backStack by remember { mutableStateOf(listOf<AppRoute>(AppRoute.MainTabs)) }

            val currentRoute = backStack.last()

            fun pushRoute(route: AppRoute) {
                if (backStack.lastOrNull() != route) {
                    backStack = backStack + route
                }
            }

            fun popRoute() {
                if (backStack.size > 1) {
                    backStack = backStack.dropLast(1)
                }
            }

            fun showMessage(msg: String) {
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(msg)
                }
            }

            BackHandler(enabled = !showOnboarding && backStack.size > 1) {
                popRoute()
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
                    if (showOnboarding) {
                        OnboardingScreen(
                            onFinish = {
                                showOnboarding = false
                                scope.launch {
                                    val settings = repository.getOrCreateSettings()
                                    MonitorScheduler.syncSchedule(applicationContext, settings, repository)
                                }
                            },
                        )
                    } else {
                        Scaffold(
                            containerColor = BabyColors.SurfaceBg,
                            snackbarHost = {
                                BabyCheckinSnackbarHost(hostState = snackbarHostState)
                            },
                            topBar = {
                                if (currentRoute is AppRoute.Sub) {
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
                                            TextButton(onClick = ::popRoute) {
                                                Text("← 返回", color = BabyColors.Primary)
                                            }
                                            Text(
                                                text = currentRoute.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                        HairlineDivider()
                                    }
                                }
                            },
                            bottomBar = {
                                if (currentRoute is AppRoute.MainTabs) {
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
                                when (currentRoute) {
                                    is AppRoute.MainTabs -> {
                                        when (selectedTab) {
                                            0 -> TodayScreen(
                                                repository = repository,
                                                onNavigateToPermissionGuide = {
                                                    pushRoute(
                                                        AppRoute.Sub(
                                                            title = "权限与保活检查",
                                                            kind = SubKind.PERMISSION_GUIDE,
                                                        ),
                                                    )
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
                                                onOpenAdvancedTools = {
                                                    pushRoute(
                                                        AppRoute.Sub(
                                                            title = "高级与诊断",
                                                            kind = SubKind.ADVANCED_TOOLS,
                                                        ),
                                                    )
                                                },
                                                onShowMessage = ::showMessage,
                                            )
                                        }
                                    }
                                    is AppRoute.Sub -> {
                                        when (currentRoute.kind) {
                                            SubKind.ADVANCED_TOOLS -> AdvancedToolsScreen(
                                                onOpenPermissionGuide = {
                                                    pushRoute(
                                                        AppRoute.Sub(
                                                            title = "权限与保活检查",
                                                            kind = SubKind.PERMISSION_GUIDE,
                                                        ),
                                                    )
                                                },
                                                onOpenLocationDebug = {
                                                    pushRoute(
                                                        AppRoute.Sub(
                                                            title = "实时定位诊断",
                                                            kind = SubKind.LOCATION_DEBUG,
                                                        ),
                                                    )
                                                },
                                            )
                                            SubKind.PERMISSION_GUIDE -> PermissionGuideScreen()
                                            SubKind.LOCATION_DEBUG -> LocationDebugScreen(repository = repository)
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
}
