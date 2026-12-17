package com.babycheckin.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.babycheckin.app.ui.permission.auditPermissions
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.CleanCard
import com.babycheckin.app.ui.theme.HairlineDivider
import com.babycheckin.app.ui.theme.SectionHeader
import com.babycheckin.app.ui.theme.SettingsListRow

@Composable
fun AdvancedToolsScreen(
    onOpenPermissionGuide: () -> Unit,
    onOpenLocationDebug: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = context as? LifecycleOwner
    var missingPermCount by remember { mutableStateOf(auditPermissions(context).missingCount) }

    DisposableEffect(lifecycleOwner, context) {
        val owner = lifecycleOwner
        if (owner != null) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    missingPermCount = auditPermissions(context).missingCount
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        } else {
            onDispose { }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BabyColors.SurfaceBg)
            .padding(horizontal = AppDimens.ScreenHorizontalPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionHeader("高级与诊断")
        CleanCard(paddingHorizontal = false) {
            SettingsListRow(
                title = "权限与 OriginOS 保活检查",
                valueText = if (missingPermCount == 0) "已就绪" else "待处理 $missingPermCount 项",
                valueColor = if (missingPermCount == 0) BabyColors.Primary else BabyColors.Warning,
                onClick = onOpenPermissionGuide,
            )
            HairlineDivider(modifier = Modifier.padding(horizontal = AppDimens.CardPadding))
            SettingsListRow(
                title = "实时定位诊断（调试工具）",
                onClick = onOpenLocationDebug,
            )
        }
    }
}
