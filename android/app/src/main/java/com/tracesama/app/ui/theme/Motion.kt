package com.tracesama.app.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/**
 * Native Jetpack Compose motion system adapting spring-physics and micro-interaction
 * ergonomics while strictly respecting Android reduced-motion settings.
 */
val LocalReducedMotion = compositionLocalOf { false }

fun isSystemReducedMotion(context: Context): Boolean {
    return try {
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1.0f
        )
        scale == 0f
    } catch (_: Throwable) {
        false
    }
}

object MotionTokens {
    fun <T> snappySpring(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap() else spring(
            dampingRatio = 0.82f,
            stiffness = Spring.StiffnessMediumLow
        )

    fun <T> gentleSpring(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap() else spring(
            dampingRatio = 0.90f,
            stiffness = Spring.StiffnessLow
        )

    fun <T> pressSpring(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap() else spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMedium
        )

    fun <T> progressTween(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis = 360)
}

@Composable
fun ProvideMotionContext(
    forceReducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val reduced = remember(context, forceReducedMotion) {
        forceReducedMotion || isSystemReducedMotion(context)
    }
    CompositionLocalProvider(LocalReducedMotion provides reduced, content = content)
}

/**
 * Tactile press scale via graphicsLayer (never mutates layout bounds).
 */
@Composable
fun Modifier.tactilePressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.97f,
): Modifier {
    val reduced = LocalReducedMotion.current
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reduced) pressedScale else 1f,
        animationSpec = MotionTokens.pressSpring(reduced),
        label = "tactilePressScale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Staggered keyframe/card reveal capped cleanly so large grids never feel sluggish.
 * Immediately settled at 1f when reduced motion is enabled.
 */
@Composable
fun rememberStaggeredRevealProgress(index: Int, key: Any? = Unit): State<Float> {
    val reduced = LocalReducedMotion.current
    var visible by remember(key, reduced) { mutableStateOf(reduced) }

    LaunchedEffect(key, reduced) {
        if (reduced) {
            visible = true
        } else {
            delay((index.coerceAtMost(8) * 38L))
            visible = true
        }
    }

    return animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = MotionTokens.snappySpring(reduced),
        label = "staggeredReveal_$index",
    )
}
