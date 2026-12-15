package com.tracesama.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** Strict 4dp/8dp spacing rhythm and consistent surface radius tokens. */
object TraceSpacing {
    val Xxs = 4.dp
    val Xs = 8.dp
    val Sm = 12.dp
    val Md = 16.dp
    val Lg = 24.dp
    val Xl = 32.dp
    val MinTouchTarget = 48.dp
}

object TraceShapes {
    val Pill = RoundedCornerShape(999.dp)
    val Badge = RoundedCornerShape(8.dp)
    val Control = RoundedCornerShape(14.dp)
    val Card = RoundedCornerShape(18.dp)
    val Sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

    val MaterialShapes = Shapes(
        small = Badge,
        medium = Control,
        large = Card,
        extraLarge = RoundedCornerShape(24.dp),
    )
}
