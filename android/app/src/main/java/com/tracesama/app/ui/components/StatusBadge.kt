package com.tracesama.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tracesama.app.ui.theme.TraceColors
import com.tracesama.app.ui.theme.TraceShapes
import com.tracesama.app.ui.theme.TraceType

enum class BadgeTone {
    EMERALD,
    AMBER,
    CYAN,
    CRIMSON,
    NEUTRAL,
}

@Composable
fun StatusBadge(
    label: String,
    tone: BadgeTone,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tabular: Boolean = false,
) {
    val (bg, fg, border) = when (tone) {
        BadgeTone.EMERALD -> Triple(
            TraceColors.EmeraldContainer,
            TraceColors.EmeraldBright,
            TraceColors.EmeraldBorder
        )
        BadgeTone.AMBER -> Triple(
            TraceColors.AmberContainer,
            TraceColors.AmberBright,
            TraceColors.AmberBorder
        )
        BadgeTone.CYAN -> Triple(
            TraceColors.CyanContainer,
            TraceColors.Cyan,
            TraceColors.CyanBorder
        )
        BadgeTone.CRIMSON -> Triple(
            TraceColors.CrimsonContainer,
            TraceColors.CrimsonBright,
            TraceColors.CrimsonBorder
        )
        BadgeTone.NEUTRAL -> Triple(
            TraceColors.SurfaceHigh,
            TraceColors.InkSecondary,
            TraceColors.HairlineStrong
        )
    }

    Surface(
        modifier = modifier,
        shape = TraceShapes.Badge,
        color = bg,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null, // Decorative beside visible label
                    tint = fg,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = if (tabular) TraceType.TabularMeta else MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

fun formatDurationShort(seconds: Double?): String {
    if (seconds == null || seconds <= 0.0) return "—"
    val total = seconds.toInt()
    val hrs = total / 3600
    val mins = (total % 3600) / 60
    val secs = total % 60
    return if (hrs > 0) {
        "%d:%02d:%02d".format(hrs, mins, secs)
    } else {
        "%d:%02d".format(mins, secs)
    }
}

fun formatTimestamp(seconds: Double): String {
    val mins = (seconds / 60.0).toInt()
    val rem = seconds - (mins * 60)
    return "%02d:%04.1f".format(mins, rem)
}

fun formatDeltaLabel(deltaSeconds: Double?): String {
    if (deltaSeconds == null) return "Duration Unknown"
    val rounded = deltaSeconds.toInt()
    return when {
        deltaSeconds > 2.0 -> "Extended Cut +${rounded}s"
        deltaSeconds < -2.0 -> "Shorter Clip ${rounded}s"
        else -> "Exact Duration Match"
    }
}
