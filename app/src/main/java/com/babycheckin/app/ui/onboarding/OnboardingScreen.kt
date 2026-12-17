package com.babycheckin.app.ui.onboarding

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.babycheckin.app.ui.permission.OriginOsKeepAliveCard
import com.babycheckin.app.ui.permission.PermissionChecklistCard
import com.babycheckin.app.ui.permission.auditPermissions
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.HairlineDivider
import com.babycheckin.app.ui.theme.StatusPill

object OnboardingPreferences {
    private const val PREFS_NAME = "babycheckin_ui_prefs"
    private const val KEY_ONBOARDING_DISMISSED = "onboarding_dismissed"

    fun isDismissed(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ONBOARDING_DISMISSED, false)
    }

    fun markDismissed(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ONBOARDING_DISMISSED, true)
            .apply()
    }

    fun shouldShowOnboarding(context: Context): Boolean {
        if (isDismissed(context)) return false
        val audit = auditPermissions(context)
        if (audit.allGranted) {
            markDismissed(context)
            return false
        }
        return true
    }
}

@Composable
fun OnboardingScreen(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = context as? LifecycleOwner
    var audit by remember { mutableStateOf(auditPermissions(context)) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner, context) {
        val owner = lifecycleOwner
        if (owner != null) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    audit = auditPermissions(context)
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        } else {
            onDispose { }
        }
    }

    fun completeAndEnter() {
        OnboardingPreferences.markDismissed(context)
        onFinish()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BabyColors.SurfaceBg),
    ) {
        // 顶部标题与右上角跳过按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = AppDimens.ScreenHorizontalPadding,
                    end = 12.dp,
                    top = 18.dp,
                    bottom = 8.dp,
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "开启自动打卡准备",
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                )
                Text(
                    text = "授予以下权限，息屏也能稳定识别到校与离校",
                    style = MaterialTheme.typography.bodySmall,
                    color = BabyColors.TextSecondary,
                )
            }
            TextButton(onClick = ::completeAndEnter) {
                Text("跳过", color = BabyColors.TextSecondary)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppDimens.ScreenHorizontalPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(AppDimens.SectionSpacing),
        ) {
            if (audit.allGranted) {
                StatusPill(
                    text = "全部关键权限已就绪",
                    textColor = BabyColors.Primary,
                    bgColor = BabyColors.PrimarySoft,
                    dotColor = BabyColors.Primary,
                )
            }

            PermissionChecklistCard(
                audit = audit,
                onAuditChanged = { audit = it },
                feedbackMessage = feedbackMessage,
                onFeedback = { feedbackMessage = it },
            )

            OriginOsKeepAliveCard(compact = true)

            Spacer(modifier = Modifier.height(8.dp))
        }

        // 底部主操作栏
        Surface(
            color = BabyColors.CardBg,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HairlineDivider()
                Button(
                    onClick = ::completeAndEnter,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppDimens.ScreenHorizontalPadding, vertical = 14.dp),
                ) {
                    Text("完成并进入首页")
                }
            }
        }
    }
}
