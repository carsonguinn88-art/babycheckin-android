package com.babycheckin.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.babycheckin.app.data.db.AppDatabase
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.data.sync.SyncApiClient
import com.babycheckin.app.data.sync.SyncEngine
import com.babycheckin.app.data.sync.SyncScheduler
import com.babycheckin.app.service.MonitorScheduler
import com.babycheckin.app.ui.debug.LocationDebugScreen
import com.babycheckin.app.ui.ledger.LedgerScreen
import com.babycheckin.app.ui.ledger.LedgerStatsPanel
import com.babycheckin.app.ui.ledger.SyncSettingsScreen
import com.babycheckin.app.ui.onboarding.OnboardingPreferences
import com.babycheckin.app.ui.onboarding.OnboardingScreen
import com.babycheckin.app.ui.permission.PermissionGuideScreen
import com.babycheckin.app.ui.settings.AdvancedToolsScreen
import com.babycheckin.app.ui.settings.SettingsScreen
import com.babycheckin.app.ui.stats.StatsScreen
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyCheckinSnackbarHost
import com.babycheckin.app.ui.theme.BabyCheckinTheme
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.HairlineDivider
import com.babycheckin.app.ui.today.TodayScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface AppRoute {
    data object MainTabs : AppRoute
    data class Sub(val title: String, val kind: SubKind) : AppRoute
}

private enum class SubKind {
    ADVANCED_TOOLS,
    PERMISSION_GUIDE,
    LOCATION_DEBUG,
    CLOUD_SYNC,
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
            val syncEngine = remember { SyncEngine(db) }
            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            val settingsState by db.appSettingsDao().observe().collectAsState(initial = null)

            var showOnboarding by remember {
                mutableStateOf(OnboardingPreferences.shouldShowOnboarding(applicationContext))
            }
            var selectedTab by remember { mutableIntStateOf(0) }
            var statsSubTab by remember { mutableIntStateOf(0) }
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

            val serverUrl = settingsState?.serverUrl?.trim().orEmpty()
            val authToken = settingsState?.authToken?.trim().orEmpty()
            val activeSpaceId = settingsState?.activeSpaceId?.ifBlank { "family" } ?: "family"

            LaunchedEffect(serverUrl, authToken) {
                if (serverUrl.isNotEmpty() && authToken.isNotEmpty()) {
                    SyncScheduler.schedulePeriodic(applicationContext)
                    withContext(Dispatchers.IO) {
                        val api = SyncApiClient()
                        while (isActive) {
                            try {
                                api.listenSse(
                                    baseUrl = serverUrl,
                                    token = authToken,
                                    onSyncEvent = { spaceId, _ ->
                                        val targetSpace = spaceId.ifBlank { activeSpaceId }
                                        scope.launch(Dispatchers.IO) {
                                            syncEngine.syncNow(targetSpace)
                                        }
                                    },
                                    isActive = { isActive },
                                )
                            } catch (_: Exception) {
                                // Reconnect after backoff
                            }
                            if (isActive) {
                                delay(5_000L)
                            }
                        }
                    }
                }
            }

            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner, serverUrl, authToken, activeSpaceId) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_START &&
                        serverUrl.isNotEmpty() &&
                        authToken.isNotEmpty()
                    ) {
                        scope.launch(Dispatchers.IO) {
                            syncEngine.syncNow(activeSpaceId)
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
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
                                                label = { Text("考勤") },
                                                colors = navColors,
                                            )
                                            NavigationBarItem(
                                                selected = selectedTab == 1,
                                                onClick = { selectedTab = 1 },
                                                icon = { Text("💰") },
                                                label = { Text("记账") },
                                                colors = navColors,
                                            )
                                            NavigationBarItem(
                                                selected = selectedTab == 2,
                                                onClick = { selectedTab = 2 },
                                                icon = { Text("📊") },
                                                label = { Text("统计") },
                                                colors = navColors,
                                            )
                                            NavigationBarItem(
                                                selected = selectedTab == 3,
                                                onClick = { selectedTab = 3 },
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
                                                    selectedTab = 3
                                                },
                                                onShowMessage = ::showMessage,
                                            )
                                            1 -> LedgerScreen(
                                                db = db,
                                                syncEngine = syncEngine,
                                                onShowMessage = ::showMessage,
                                                onOpenCloudSync = {
                                                    pushRoute(
                                                        AppRoute.Sub(
                                                            title = "云同步与家庭账号",
                                                            kind = SubKind.CLOUD_SYNC,
                                                        ),
                                                    )
                                                },
                                            )
                                            2 -> Column(modifier = Modifier.fillMaxSize()) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(
                                                            horizontal = AppDimens.ScreenHorizontalPadding,
                                                            vertical = 8.dp,
                                                        ),
                                                    horizontalArrangement = Arrangement.Center,
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(AppDimens.PillCorner))
                                                            .background(BabyColors.NeutralPillBg)
                                                            .padding(3.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        listOf("记账统计", "考勤统计").forEachIndexed { idx, label ->
                                                            val selected = statsSubTab == idx
                                                            Box(
                                                                modifier = Modifier
                                                                    .clip(RoundedCornerShape(AppDimens.PillCorner))
                                                                    .background(
                                                                        if (selected) BabyColors.CardBg else Color.Transparent,
                                                                    )
                                                                    .clickable { statsSubTab = idx }
                                                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                                            ) {
                                                                Text(
                                                                    text = label,
                                                                    style = MaterialTheme.typography.labelMedium,
                                                                    color = if (selected) BabyColors.Primary else BabyColors.TextSecondary,
                                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                if (statsSubTab == 0) {
                                                    LedgerStatsPanel(db = db)
                                                } else {
                                                    StatsScreen(
                                                        repository = repository,
                                                        onShowMessage = ::showMessage,
                                                    )
                                                }
                                            }
                                            3 -> SettingsScreen(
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
                                                onOpenCloudSync = {
                                                    pushRoute(
                                                        AppRoute.Sub(
                                                            title = "云同步与家庭账号",
                                                            kind = SubKind.CLOUD_SYNC,
                                                        ),
                                                    )
                                                },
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
                                            SubKind.CLOUD_SYNC -> SyncSettingsScreen(
                                                db = db,
                                                syncEngine = syncEngine,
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
}
