package com.fanjv.netproxy.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fanjv.netproxy.core.ui.theme.isInDarkTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class BadgeTone {
    INFO, SUCCESS, WARNING, ERROR, NEUTRAL, CONNECTION, PRIMARY
}

@Composable
private fun badgeColors(tone: BadgeTone): Pair<Color, Color> {
    val isDark = isInDarkTheme()
    return when (tone) {
        BadgeTone.INFO -> if (isDark) {
            Color(0xFF0D47A1).copy(alpha = 0.3f) to Color(0xFF64B5F6)
        } else {
            Color(0xFFE3F2FD) to Color(0xFF1976D2)
        }
        BadgeTone.SUCCESS -> if (isDark) {
            Color(0xFF1B5E20).copy(alpha = 0.3f) to Color(0xFF81C784)
        } else {
            Color(0xFFE8F5E9) to Color(0xFF2E7D32)
        }
        BadgeTone.WARNING -> if (isDark) {
            Color(0xFFE65100).copy(alpha = 0.3f) to Color(0xFFFFB74D)
        } else {
            Color(0xFFFFF3E0) to Color(0xFFE65100)
        }
        BadgeTone.ERROR -> if (isDark) {
            Color(0xFFB71C1C).copy(alpha = 0.3f) to Color(0xFFE57373)
        } else {
            Color(0xFFFFEBEE) to Color(0xFFC62828)
        }
        BadgeTone.NEUTRAL -> MiuixTheme.colorScheme.run {
            onSurface.copy(alpha = 0.08f) to onSurfaceVariantSummary
        }
        BadgeTone.CONNECTION -> if (isDark) {
            Color(0xFF4A148C).copy(alpha = 0.3f) to Color(0xFFBA68C8)
        } else {
            Color(0xFFF3E5F5) to Color(0xFF7B1FA2)
        }
        BadgeTone.PRIMARY -> MiuixTheme.colorScheme.primary.let { color ->
            color.copy(alpha = if (isDark) 0.3f else 0.1f) to color
        }
    }
}

@Composable
internal fun AppBadge(text: String, tone: BadgeTone, modifier: Modifier = Modifier) {
    val (backgroundColor, textColor) = badgeColors(tone)
    Box(
        modifier = modifier
            .background(backgroundColor, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
