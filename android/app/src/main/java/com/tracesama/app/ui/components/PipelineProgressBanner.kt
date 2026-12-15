package com.tracesama.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.tracesama.app.ui.theme.LocalReducedMotion
import com.tracesama.app.ui.theme.MotionTokens
import com.tracesama.app.ui.theme.TraceColors
import com.tracesama.app.ui.theme.TraceShapes
import com.tracesama.app.ui.theme.TraceSpacing
import com.tracesama.app.ui.theme.TraceType

@Composable
fun PipelineProgressBanner(
    visible: Boolean,
    stageLabel: String,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReducedMotion.current
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0.05f, 1f),
        animationSpec = MotionTokens.progressTween(reduced),
        label = "pipelineProgress",
    )

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        TactileSurfaceCard(
            containerColor = TraceColors.SurfaceElevated,
            accentBorderColor = TraceColors.AmberBorder,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TraceSpacing.Sm),
            ) {
                if (reduced) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesomeMotion,
                        contentDescription = null,
                        tint = TraceColors.AmberBright,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.2.dp,
                        color = TraceColors.AmberBright,
                        trackColor = TraceColors.SurfaceHigh,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stageLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = TraceColors.InkPrimary,
                    )
                }

                Text(
                    text = "${(animatedProgress * 100).toInt()}%",
                    style = TraceType.TabularMeta,
                    color = TraceColors.AmberBright,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(TraceShapes.Pill)
                    .background(TraceColors.SurfaceHigh)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress)
                        .fillMaxHeight()
                        .clip(TraceShapes.Pill)
                        .background(TraceColors.Amber)
                )
            }
        }
    }
}
