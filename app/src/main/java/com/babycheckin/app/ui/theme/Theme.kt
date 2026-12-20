package com.babycheckin.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object BabyColors {
    val SurfaceBg = Color(0xFFF6F7F5)
    val CardBg = Color(0xFFFFFFFF)
    val Primary = Color(0xFF2E7D5B)
    val PrimarySoft = Color(0xFFE8F3EE)
    val Warning = Color(0xFFD97706)
    val WarningSoft = Color(0xFFFEF3C7)
    val Danger = Color(0xFFDC2626)
    val DangerSoft = Color(0xFFFEE2E2)
    val TextPrimary = Color(0xFF1A1D1B)
    val TextSecondary = Color(0xFF6B7280)
    val DividerColor = Color(0xFFECEEEB)
    val NeutralPillBg = Color(0xFFECEEEB)
    val SnackbarBg = Color(0xFF1F2937)
    val SnackbarAction = Color(0xFF86EFAC)
}

object AppDimens {
    val ScreenHorizontalPadding = 20.dp
    val SectionSpacing = 16.dp
    val CardPadding = 18.dp
    val CardCorner = 20.dp
    val ButtonCorner = 14.dp
    val PillCorner = 999.dp
}

private val LightColorScheme = lightColorScheme(
    primary = BabyColors.Primary,
    onPrimary = Color.White,
    primaryContainer = BabyColors.PrimarySoft,
    onPrimaryContainer = BabyColors.Primary,
    secondary = BabyColors.Primary,
    onSecondary = Color.White,
    secondaryContainer = BabyColors.PrimarySoft,
    onSecondaryContainer = BabyColors.Primary,
    background = BabyColors.SurfaceBg,
    onBackground = BabyColors.TextPrimary,
    surface = BabyColors.CardBg,
    onSurface = BabyColors.TextPrimary,
    surfaceVariant = BabyColors.SurfaceBg,
    onSurfaceVariant = BabyColors.TextSecondary,
    error = BabyColors.Danger,
    onError = Color.White,
    errorContainer = BabyColors.DangerSoft,
    onErrorContainer = BabyColors.Danger,
    outline = BabyColors.DividerColor,
    outlineVariant = BabyColors.DividerColor,
    inverseSurface = BabyColors.SnackbarBg,
    inverseOnSurface = Color.White,
    inversePrimary = BabyColors.PrimarySoft,
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(AppDimens.ButtonCorner),
    large = RoundedCornerShape(AppDimens.CardCorner),
    extraLarge = RoundedCornerShape(24.dp),
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        color = BabyColors.TextPrimary,
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
        color = BabyColors.TextPrimary,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = BabyColors.TextPrimary,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 18.sp,
        color = BabyColors.TextSecondary,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
    ),
)

@Composable
fun BabyCheckinTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColorScheme,
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}

@Composable
fun BabyCheckinSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier,
    ) { data ->
        val actionLabel = data.visuals.actionLabel
        val actionComposable: (@Composable () -> Unit)? = if (actionLabel != null) {
            {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = BabyColors.SnackbarAction,
                    ),
                    onClick = { data.performAction() },
                ) {
                    Text(
                        text = actionLabel,
                        color = BabyColors.SnackbarAction,
                    )
                }
            }
        } else {
            null
        }
        val dismissActionComposable: (@Composable () -> Unit)? = if (data.visuals.withDismissAction) {
            {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = Color.White,
                    ),
                    onClick = { data.dismiss() },
                ) {
                    Text(
                        text = "关闭",
                        color = Color.White,
                    )
                }
            }
        } else {
            null
        }
        Snackbar(
            modifier = Modifier.padding(12.dp),
            containerColor = BabyColors.SnackbarBg,
            contentColor = Color.White,
            actionContentColor = BabyColors.SnackbarAction,
            dismissActionContentColor = Color.White,
            shape = RoundedCornerShape(AppDimens.ButtonCorner),
            action = actionComposable,
            dismissAction = dismissActionComposable,
            content = {
                Text(
                    text = data.visuals.message,
                    color = Color.White,
                )
            },
        )
    }
}

@Composable
fun CleanCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    paddingHorizontal: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(AppDimens.CardCorner)
    val baseModifier = modifier
        .fillMaxWidth()
        .clip(shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }

    Surface(
        modifier = baseModifier,
        shape = shape,
        color = BabyColors.CardBg,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = if (paddingHorizontal) {
                Modifier.padding(AppDimens.CardPadding)
            } else {
                Modifier
            },
            content = content,
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.bodySmall.copy(
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = BabyColors.TextSecondary,
        ),
        modifier = modifier.padding(horizontal = 4.dp),
    )
}

@Composable
fun StatusPill(
    text: String,
    textColor: Color,
    bgColor: Color,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(AppDimens.PillCorner)
    Row(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = textColor,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 0.5.dp,
        color = BabyColors.DividerColor,
    )
}

@Composable
fun SettingsListRow(
    title: String,
    subtitle: String? = null,
    valueText: String? = null,
    valueColor: Color = BabyColors.TextSecondary,
    showChevron: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = AppDimens.CardPadding, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = BabyColors.TextPrimary,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = BabyColors.TextSecondary,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!valueText.isNullOrBlank()) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = valueColor,
                )
            }
            if (trailing != null) {
                trailing()
            } else if (showChevron) {
                Text(
                    text = "›",
                    style = MaterialTheme.typography.titleMedium,
                    color = BabyColors.TextSecondary,
                )
            }
        }
    }
}
