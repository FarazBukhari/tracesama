package com.tracesama.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tracesama.app.ui.theme.LocalReducedMotion
import com.tracesama.app.ui.theme.MotionTokens
import com.tracesama.app.ui.theme.TraceColors
import com.tracesama.app.ui.theme.TraceType
import kotlin.math.max

/**
 * Custom proportional duration-delta bar comparing input clip duration against
 * a reverse-matched source video. Visually isolates the extended cut segment
 * beyond the input cutpoint in Mint Emerald.
 */
@Composable
fun DurationDeltaBar(
    inputDurationSeconds: Double?,
    matchedDurationSeconds: Double?,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReducedMotion.current
    val input = (inputDurationSeconds ?: 0.0).coerceAtLeast(0.0)
    val matched = (matchedDurationSeconds ?: 0.0).coerceAtLeast(0.0)
    val maxDuration = max(max(input, matched), 1.0)

    val inputFraction by animateFloatAsState(
        targetValue = (input / maxDuration).toFloat().coerceIn(0f, 1f),
        animationSpec = MotionTokens.progressTween(reduced),
        label = "inputDurationBar",
    )
    val matchedFraction by animateFloatAsState(
        targetValue = (matched / maxDuration).toFloat().coerceIn(0f, 1f),
        animationSpec = MotionTokens.progressTween(reduced),
        label = "matchedDurationBar",
    )

    val isExtended = input > 0.0 && matched > input + 2.0
    val isExact = input > 0.0 && matched > 0.0 && kotlin.math.abs(matched - input) <= 2.0

    val semanticSummary = buildString {
        append("Input duration ${formatDurationShort(inputDurationSeconds)}. ")
        append("Matched video duration ${formatDurationShort(matchedDurationSeconds)}. ")
        if (inputDurationSeconds != null && matchedDurationSeconds != null) {
            append(formatDeltaLabel(matchedDurationSeconds - inputDurationSeconds))
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = semanticSummary
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Input clip",
                style = MaterialTheme.typography.labelSmall,
                color = TraceColors.InkMuted,
            )
            Text(
                text = formatDurationShort(inputDurationSeconds),
                style = TraceType.TabularMeta,
                color = TraceColors.InkSecondary,
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val radius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            drawRoundRect(
                color = TraceColors.SurfaceHigh,
                size = size,
                cornerRadius = radius,
            )
            if (inputFraction > 0f) {
                drawRoundRect(
                    color = TraceColors.InkSecondary.copy(alpha = 0.72f),
                    size = Size(size.width * inputFraction, size.height),
                    cornerRadius = radius,
                )
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Matched source",
                style = MaterialTheme.typography.labelSmall,
                color = if (isExtended) TraceColors.EmeraldBright else TraceColors.InkMuted,
            )
            Text(
                text = formatDurationShort(matchedDurationSeconds),
                style = TraceType.TabularMeta,
                color = when {
                    isExtended -> TraceColors.EmeraldBright
                    isExact -> TraceColors.Cyan
                    else -> TraceColors.InkSecondary
                },
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
        ) {
            val radius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
            drawRoundRect(
                color = TraceColors.SurfaceHigh,
                size = size,
                cornerRadius = radius,
            )

            if (matchedFraction > 0f) {
                val baseColor: Color = when {
                    isExtended -> TraceColors.Amber.copy(alpha = 0.75f)
                    isExact -> TraceColors.Cyan
                    else -> TraceColors.InkMuted
                }

                if (isExtended) {
                    // Draw full bar in Emerald first, then overlay the input-equivalent segment in Amber
                    drawRoundRect(
                        color = TraceColors.Emerald,
                        size = Size(size.width * matchedFraction, size.height),
                        cornerRadius = radius,
                    )
                    val cutX = size.width * inputFraction
                    drawRoundRect(
                        color = baseColor,
                        size = Size(cutX, size.height),
                        cornerRadius = radius,
                    )
                    // Crisp cutpoint marker separating original clip duration from extended footage
                    drawLine(
                        color = TraceColors.Canvas,
                        start = Offset(cutX, 0f),
                        end = Offset(cutX, size.height),
                        strokeWidth = 2.dp.toPx(),
                    )
                } else {
                    drawRoundRect(
                        color = baseColor,
                        size = Size(size.width * matchedFraction, size.height),
                        cornerRadius = radius,
                    )
                }
            }
        }
    }
}
