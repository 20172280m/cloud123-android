package com.cloud123.app.ui.resource

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.ui.theme.Radius
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val DetailEasePush = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
internal const val DETAIL_ENTER_MS = 420
internal const val DETAIL_EXIT_MS = 360

internal val detailEnterTransition =
    slideInHorizontally(
        animationSpec = tween(durationMillis = DETAIL_ENTER_MS, easing = DetailEasePush),
        initialOffsetX = { fullWidth -> fullWidth },
    )

internal val detailExitTransition =
    slideOutHorizontally(
        animationSpec = tween(durationMillis = DETAIL_EXIT_MS, easing = DetailEasePush),
        targetOffsetX = { fullWidth -> fullWidth },
    )
internal const val RESOURCE_TOAST_MS = 1100L

@Composable
internal fun CompactToastPill(
    message: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(Color(0xE01F2329))
            .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(Radius.pill))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            color = Color.White,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun Modifier.detailOverlaySurface(background: Color): Modifier = this
    .fillMaxSize()
    .drawBehind {
        val shadowWidth = 18.dp.toPx()
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.18f)),
                startX = -shadowWidth,
                endX = 0f,
            ),
            topLeft = Offset(-shadowWidth, 0f),
            size = Size(shadowWidth, size.height),
        )
    }
    .background(background)
@Composable
internal fun ToolbarPill(
    text: String,
    enabled: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        color = when {
            selected -> MiuixTheme.colorScheme.primary
            enabled -> MiuixTheme.colorScheme.onSurface
            else -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f)
        },
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(
                if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
    )
}

@Composable
internal fun MetaPill(text: String, fg: Color, bg: Color) {
    Text(
        text = text,
        color = fg,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
    )
}
