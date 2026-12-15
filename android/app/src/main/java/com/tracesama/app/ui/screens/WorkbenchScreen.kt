package com.tracesama.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tracesama.app.ui.components.BadgeTone
import com.tracesama.app.ui.components.EmptyStatePanel
import com.tracesama.app.ui.components.FilmstripScrubber
import com.tracesama.app.ui.components.PipelineProgressBanner
import com.tracesama.app.ui.components.StatusBadge
import com.tracesama.app.ui.components.TactileSurfaceCard
import com.tracesama.app.ui.components.formatDurationShort
import com.tracesama.app.ui.components.formatTimestamp
import com.tracesama.app.ui.theme.TraceColors
import com.tracesama.app.ui.theme.TraceShapes
import com.tracesama.app.ui.theme.TraceSpacing
import com.tracesama.app.ui.theme.TraceType
import com.tracesama.app.ui.theme.tactilePressScale
import com.tracesama.app.ui.viewmodel.TraceUiState

private val ProviderChoices = listOf(
    "auto" to "Auto",
    "bing_visual" to "Bing Visual",
    "serpapi_lens" to "SerpApi Lens",
    "mock" to "Mock",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkbenchScreen(
    state: TraceUiState,
    resolveImageUrl: (String) -> String,
    onInspectFrame: (String) -> Unit,
    onToggleFrame: (String) -> Unit,
    onSelectAll: () -> Unit,
    onSelectTopFour: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectProvider: (String) -> Unit,
    onTriggerSearch: () -> Unit,
    onGoToIngest: () -> Unit,
    contentPadding: PaddingValues,
) {
    val job = state.activeJob
    val frames = job?.frames.orEmpty()
    val inspected = frames.firstOrNull { it.id == state.inspectedFrameId } ?: frames.firstOrNull()
    val searchBtnInteraction = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(vertical = TraceSpacing.Md),
        verticalArrangement = Arrangement.spacedBy(TraceSpacing.Md),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = TraceSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(TraceSpacing.Xs),
        ) {
            Text(
                text = "Frame Workbench",
                style = MaterialTheme.typography.headlineMedium,
                color = TraceColors.InkPrimary,
            )
            if (job != null && frames.isNotEmpty()) {
                val dropped = (job.rawFrameCount - job.dedupedFrameCount).coerceAtLeast(0)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusBadge(
                        label = "${frames.size} unique frames",
                        tone = BadgeTone.EMERALD,
                        icon = Icons.Rounded.Fingerprint,
                        tabular = true,
                    )
                    if (dropped > 0) {
                        StatusBadge(
                            label = "$dropped static dropped",
                            tone = BadgeTone.NEUTRAL,
                            tabular = true,
                        )
                    }
                    job.inputDurationSeconds?.let { dur ->
                        StatusBadge(
                            label = "Clip ${formatDurationShort(dur)}",
                            tone = BadgeTone.CYAN,
                            icon = Icons.Rounded.Schedule,
                            tabular = true,
                        )
                    }
                }
            }
        }

        PipelineProgressBanner(
            visible = state.isJobRunning && job != null,
            stageLabel = job?.stageLabel ?: "Extracting keyframes",
            progress = job?.progress ?: 0.1f,
            modifier = Modifier.padding(horizontal = TraceSpacing.Md),
        )

        if (frames.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Rounded.VideoLibrary,
                title = "No keyframes ready yet",
                description = "Paste a video link or pick a local clip on the Ingest tab. TraceSama will extract scenes and strip duplicate frames with pHash + dHash.",
                actionLabel = "Go to Ingest",
                onAction = onGoToIngest,
                modifier = Modifier.padding(horizontal = TraceSpacing.Md),
            )
            return
        }

        // Focused frame inspector viewport
        if (inspected != null) {
            val isInspectedSelected = inspected.id in state.selectedFrameIds
            TactileSurfaceCard(
                modifier = Modifier.padding(horizontal = TraceSpacing.Md),
                containerColor = TraceColors.SurfaceElevated,
                contentPadding = PaddingValues(TraceSpacing.Sm),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(TraceShapes.Control)
                        .background(TraceColors.Canvas)
                ) {
                    AsyncImage(
                        model = resolveImageUrl(inspected.imageUrl),
                        contentDescription = "Focused keyframe at ${formatTimestamp(inspected.timestampSeconds)}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color(0xE00B0D10))
                                )
                            )
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusBadge(
                            label = formatTimestamp(inspected.timestampSeconds),
                            tone = BadgeTone.AMBER,
                            tabular = true,
                        )
                        Text(
                            text = "pHash ${inspected.phash.take(8)} · ${inspected.width}×${inspected.height}",
                            style = TraceType.TabularMeta,
                            color = TraceColors.InkSecondary,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(TraceSpacing.Sm))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Frame #${inspected.frameIndex + 1}",
                            style = MaterialTheme.typography.titleSmall,
                            color = TraceColors.InkPrimary,
                        )
                        val distText = inspected.minHammingDistance?.let {
                            "Min pHash distance Δ$it from prior frames"
                        } ?: "Anchor keyframe"
                        Text(
                            text = distText,
                            style = MaterialTheme.typography.labelMedium,
                            color = TraceColors.InkMuted,
                        )
                    }

                    OutlinedButton(
                        onClick = { onToggleFrame(inspected.id) },
                        shape = TraceShapes.Control,
                        border = BorderStroke(
                            1.dp,
                            if (isInspectedSelected) TraceColors.EmeraldBorder else TraceColors.HairlineStrong,
                        ),
                        modifier = Modifier.heightIn(min = TraceSpacing.MinTouchTarget),
                    ) {
                        Icon(
                            imageVector = if (isInspectedSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (isInspectedSelected) TraceColors.EmeraldBright else TraceColors.InkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = if (isInspectedSelected) "Queued" else "Include",
                            color = if (isInspectedSelected) TraceColors.EmeraldBright else TraceColors.InkPrimary,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }

        // Interactive filmstrip selector
        FilmstripScrubber(
            frames = frames,
            activeFrameId = inspected?.id,
            selectedIds = state.selectedFrameIds,
            resolveImageUrl = resolveImageUrl,
            onInspectFrame = { onInspectFrame(it.id) },
            onToggleSelect = onToggleFrame,
        )

        // Selection batch actions + provider picker
        TactileSurfaceCard(
            modifier = Modifier.padding(horizontal = TraceSpacing.Md),
            containerColor = TraceColors.Surface,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(TraceSpacing.Sm)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TraceSpacing.Xs),
                ) {
                    OutlinedButton(
                        onClick = onSelectTopFour,
                        shape = TraceShapes.Control,
                        border = BorderStroke(1.dp, TraceColors.HairlineStrong),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = TraceSpacing.MinTouchTarget),
                    ) {
                        Text("Top 4", color = TraceColors.InkPrimary)
                    }
                    OutlinedButton(
                        onClick = onSelectAll,
                        shape = TraceShapes.Control,
                        border = BorderStroke(1.dp, TraceColors.HairlineStrong),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = TraceSpacing.MinTouchTarget),
                    ) {
                        Text("All (${frames.size})", color = TraceColors.InkPrimary)
                    }
                    OutlinedButton(
                        onClick = onClearSelection,
                        shape = TraceShapes.Control,
                        border = BorderStroke(1.dp, TraceColors.HairlineStrong),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = TraceSpacing.MinTouchTarget),
                    ) {
                        Text("Clear", color = TraceColors.InkSecondary)
                    }
                }

                Text(
                    text = "Reverse-search provider",
                    style = MaterialTheme.typography.labelMedium,
                    color = TraceColors.InkMuted,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProviderChoices.forEach { (key, label) ->
                        val active = state.searchProvider == key
                        FilterChip(
                            selected = active,
                            onClick = { onSelectProvider(key) },
                            label = { Text(label) },
                            shape = TraceShapes.Control,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TraceColors.AmberContainer,
                                selectedLabelColor = TraceColors.AmberBright,
                                containerColor = TraceColors.SurfaceHigh,
                                labelColor = TraceColors.InkSecondary,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = active,
                                borderColor = TraceColors.Hairline,
                                selectedBorderColor = TraceColors.AmberBorder,
                            ),
                            modifier = Modifier.heightIn(min = TraceSpacing.MinTouchTarget),
                        )
                    }
                }
            }
        }

        // Thumb-zone reverse search CTA
        val selectedCount = state.selectedFrameIds.size
        Button(
            onClick = onTriggerSearch,
            enabled = selectedCount > 0 && !state.isSubmitting && !state.isJobRunning,
            interactionSource = searchBtnInteraction,
            shape = TraceShapes.Control,
            colors = ButtonDefaults.buttonColors(
                containerColor = TraceColors.Amber,
                contentColor = TraceColors.InkOnAccent,
                disabledContainerColor = TraceColors.SurfaceHigh,
                disabledContentColor = TraceColors.InkMuted,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TraceSpacing.Md)
                .height(54.dp)
                .tactilePressScale(searchBtnInteraction),
        ) {
            Icon(
                imageVector = Icons.Rounded.ImageSearch,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.size(10.dp))
            Text(
                text = if (selectedCount > 0) "Search $selectedCount Selected Frames" else "Select Frames to Search",
                style = MaterialTheme.typography.labelLarge,
            )
        }

        Spacer(modifier = Modifier.height(TraceSpacing.Sm))
    }
}
