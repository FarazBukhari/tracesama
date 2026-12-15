package com.tracesama.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tracesama.app.data.remote.KeyframeDto
import com.tracesama.app.ui.theme.LocalReducedMotion
import com.tracesama.app.ui.theme.MotionTokens
import com.tracesama.app.ui.theme.TraceColors
import com.tracesama.app.ui.theme.TraceShapes
import com.tracesama.app.ui.theme.TraceSpacing
import com.tracesama.app.ui.theme.TraceType
import com.tracesama.app.ui.theme.rememberStaggeredRevealProgress
import com.tracesama.app.ui.theme.tactilePressScale

/**
 * Interactive darkroom filmstrip keyframe scrubber.
 * Displays deduplicated keyframes with sprocket tick rail, timestamp readout,
 * pHash delta badge, and independent focus + search-selection controls.
 */
@Composable
fun FilmstripScrubber(
    frames: List<KeyframeDto>,
    activeFrameId: String?,
    selectedIds: Set<String>,
    resolveImageUrl: (String) -> String,
    onInspectFrame: (KeyframeDto) -> Unit,
    onToggleSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(TraceSpacing.Xs),
    ) {
        // Minimal filmstrip sprocket header rail
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TraceSpacing.Md),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "KEYFRAME FILMSTRIP",
                style = TraceType.TabularMeta,
                color = TraceColors.InkMuted,
            )
            Text(
                text = "${selectedIds.size}/${frames.size} queued",
                style = TraceType.TabularMeta,
                color = TraceColors.AmberBright,
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = TraceSpacing.Md),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(frames, key = { _, item -> item.id }) { index, frame ->
                val isFocused = frame.id == activeFrameId
                val isSelected = frame.id in selectedIds
                FilmstripFrameTile(
                    frame = frame,
                    index = index,
                    isFocused = isFocused,
                    isSelected = isSelected,
                    imageUrl = resolveImageUrl(frame.imageUrl),
                    onInspect = { onInspectFrame(frame) },
                    onToggleSelect = { onToggleSelect(frame.id) },
                )
            }
        }
    }
}

@Composable
private fun FilmstripFrameTile(
    frame: KeyframeDto,
    index: Int,
    isFocused: Boolean,
    isSelected: Boolean,
    imageUrl: String,
    onInspect: () -> Unit,
    onToggleSelect: () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val reveal by rememberStaggeredRevealProgress(index = index, key = frame.id)
    val interactionSource = remember { MutableInteractionSource() }

    val borderColor by animateColorAsState(
        targetValue = when {
            isFocused -> TraceColors.AmberBright
            isSelected -> TraceColors.EmeraldBorder
            else -> TraceColors.Hairline
        },
        animationSpec = MotionTokens.snappySpring(reduced),
        label = "filmstripBorder",
    )

    Column(
        modifier = Modifier
            .width(126.dp)
            .graphicsLayer {
                alpha = reveal
                translationY = if (reduced) 0f else (1f - reveal) * 14f
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .tactilePressScale(interactionSource, pressedScale = 0.96f)
                .clip(TraceShapes.Control)
                .background(TraceColors.SurfaceElevated)
                .border(
                    BorderStroke(if (isFocused) 2.dp else 1.dp, borderColor),
                    TraceShapes.Control,
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = TraceColors.Amber.copy(alpha = 0.25f)),
                    role = Role.Button,
                    onClick = onInspect,
                )
                .semantics {
                    selected = isFocused
                    contentDescription =
                        "Keyframe ${index + 1} at ${formatTimestamp(frame.timestampSeconds)}, " +
                            if (isSelected) "selected for search" else "not selected"
                }
        ) {
            AsyncImage(
                model = imageUrl,
                contentDescription = "Keyframe at ${formatTimestamp(frame.timestampSeconds)}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            // Bottom contrast scrim for legible tabular timecode
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xD90B0D10))
                        )
                    )
            )

            // Timecode readout
            Text(
                text = formatTimestamp(frame.timestampSeconds),
                style = TraceType.TabularMeta,
                color = TraceColors.InkPrimary,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 7.dp, vertical = 4.dp),
            )

            // pHash Hamming delta indicator
            frame.minHammingDistance?.let { dist ->
                Text(
                    text = "d$dist",
                    style = TraceType.TabularMeta,
                    color = TraceColors.Cyan,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                )
            }

            // Independent 48dp hit target toggle in top-right corner
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(48.dp)
                    .clickable(
                        role = Role.Checkbox,
                        onClick = onToggleSelect,
                    )
                    .semantics {
                        selected = isSelected
                        contentDescription =
                            if (isSelected) "Remove frame ${index + 1} from search"
                            else "Include frame ${index + 1} in search"
                    },
                contentAlignment = Alignment.TopEnd,
            ) {
                Surface(
                    modifier = Modifier
                        .padding(6.dp)
                        .size(24.dp),
                    shape = CircleShape,
                    color = if (isSelected) TraceColors.Emerald else Color(0xB80B0D10),
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) TraceColors.EmeraldBright else TraceColors.HairlineStrong,
                    ),
                ) {
                    if (isSelected) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = TraceColors.InkOnAccent,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }

        // Playhead indicator dot under active frame
        Box(
            modifier = Modifier
                .width(if (isFocused) 24.dp else 6.dp)
                .height(3.dp)
                .clip(TraceShapes.Pill)
                .background(if (isFocused) TraceColors.AmberBright else TraceColors.Hairline)
        )
    }
}
