package com.tracesama.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.tracesama.app.ui.theme.TraceColors
import com.tracesama.app.ui.theme.TraceShapes
import com.tracesama.app.ui.theme.TraceSpacing
import com.tracesama.app.ui.theme.tactilePressScale

/**
 * Layered darkroom surface card with specular top-edge hairline and optional
 * spring-driven press feedback (transform-only, zero layout shift).
 */
@Composable
fun TactileSurfaceCard(
    modifier: Modifier = Modifier,
    containerColor: Color = TraceColors.Surface,
    accentBorderColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(TraceSpacing.Md),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val borderBrush = if (accentBorderColor != null) {
        Brush.verticalGradient(
            listOf(
                accentBorderColor.copy(alpha = 0.85f),
                accentBorderColor.copy(alpha = 0.35f),
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                TraceColors.SpecularTop,
                TraceColors.Hairline,
            )
        )
    }

    val surfaceBrush = Brush.verticalGradient(
        listOf(
            containerColor.copy(alpha = 0.98f),
            TraceColors.Surface.copy(alpha = 0.95f),
        )
    )

    val interactiveModifier = if (onClick != null) {
        Modifier
            .tactilePressScale(interactionSource)
            .clip(TraceShapes.Card)
            .background(surfaceBrush)
            .border(BorderStroke(1.dp, borderBrush), TraceShapes.Card)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = TraceColors.Amber.copy(alpha = 0.2f)),
                role = Role.Button,
                onClick = onClick,
            )
    } else {
        Modifier
            .clip(TraceShapes.Card)
            .background(surfaceBrush)
            .border(BorderStroke(1.dp, borderBrush), TraceShapes.Card)
    }

    Box(modifier = modifier.fillMaxWidth().then(interactiveModifier)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
    }
}
