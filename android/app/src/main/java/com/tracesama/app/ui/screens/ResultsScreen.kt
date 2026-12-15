package com.tracesama.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tracesama.app.data.remote.SearchMatchDto
import com.tracesama.app.ui.components.BadgeTone
import com.tracesama.app.ui.components.DurationDeltaBar
import com.tracesama.app.ui.components.EmptyStatePanel
import com.tracesama.app.ui.components.ErrorRecoveryCard
import com.tracesama.app.ui.components.PipelineProgressBanner
import com.tracesama.app.ui.components.StatusBadge
import com.tracesama.app.ui.components.TactileSurfaceCard
import com.tracesama.app.ui.components.formatDeltaLabel
import com.tracesama.app.ui.theme.LocalReducedMotion
import com.tracesama.app.ui.theme.TraceColors
import com.tracesama.app.ui.theme.TraceShapes
import com.tracesama.app.ui.theme.TraceSpacing
import com.tracesama.app.ui.theme.rememberStaggeredRevealProgress
import com.tracesama.app.ui.viewmodel.ResultsFilter
import com.tracesama.app.ui.viewmodel.TraceUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResultsScreen(
    state: TraceUiState,
    resolveImageUrl: (String) -> String,
    onFilterSelected: (ResultsFilter) -> Unit,
    onGoToWorkbench: () -> Unit,
    onRetrySearch: () -> Unit,
    onOpenSettings: () -> Unit,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val job = state.activeJob
    val allMatches = job?.matches.orEmpty()
    val extendedCount = allMatches.count { it.isExtendedCut }
    val exactCount = allMatches.count { it.classification == "exact_match" }

    val visibleMatches = when (state.resultsFilter) {
        ResultsFilter.ALL -> allMatches
        ResultsFilter.EXTENDED_ONLY -> allMatches.filter { it.isExtendedCut }
        ResultsFilter.EXACT_ONLY -> allMatches.filter { it.classification == "exact_match" }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = TraceSpacing.Md,
            end = TraceSpacing.Md,
            top = contentPadding.calculateTopPadding() + TraceSpacing.Md,
            bottom = contentPadding.calculateBottomPadding() + TraceSpacing.Lg,
        ),
        verticalArrangement = Arrangement.spacedBy(TraceSpacing.Md),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(TraceSpacing.Sm)) {
                Text(
                    text = "Results & Extended Cuts",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TraceColors.InkPrimary,
                )

                if (allMatches.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = state.resultsFilter == ResultsFilter.ALL,
                            onClick = { onFilterSelected(ResultsFilter.ALL) },
                            label = { Text("All (${allMatches.size})") },
                            shape = TraceShapes.Control,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TraceColors.AmberContainer,
                                selectedLabelColor = TraceColors.AmberBright,
                                containerColor = TraceColors.SurfaceHigh,
                                labelColor = TraceColors.InkSecondary,
                            ),
                            modifier = Modifier.heightIn(min = TraceSpacing.MinTouchTarget),
                        )
                        FilterChip(
                            selected = state.resultsFilter == ResultsFilter.EXTENDED_ONLY,
                            onClick = { onFilterSelected(ResultsFilter.EXTENDED_ONLY) },
                            label = { Text("Extended Cuts ($extendedCount)") },
                            shape = TraceShapes.Control,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TraceColors.EmeraldContainer,
                                selectedLabelColor = TraceColors.EmeraldBright,
                                containerColor = TraceColors.SurfaceHigh,
                                labelColor = TraceColors.InkSecondary,
                            ),
                            modifier = Modifier.heightIn(min = TraceSpacing.MinTouchTarget),
                        )
                        FilterChip(
                            selected = state.resultsFilter == ResultsFilter.EXACT_ONLY,
                            onClick = { onFilterSelected(ResultsFilter.EXACT_ONLY) },
                            label = { Text("Exact ($exactCount)") },
                            shape = TraceShapes.Control,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TraceColors.CyanContainer,
                                selectedLabelColor = TraceColors.Cyan,
                                containerColor = TraceColors.SurfaceHigh,
                                labelColor = TraceColors.InkSecondary,
                            ),
                            modifier = Modifier.heightIn(min = TraceSpacing.MinTouchTarget),
                        )
                    }
                }
            }
        }

        if (state.isJobRunning && job != null) {
            item(key = "progress") {
                PipelineProgressBanner(
                    visible = true,
                    stageLabel = job.stageLabel,
                    progress = job.progress,
                )
            }
        }

        state.transientError?.let { err ->
            item(key = "error") {
                ErrorRecoveryCard(
                    code = err.code,
                    message = err.message,
                    hint = err.hint,
                    retryable = err.retryable,
                    onRetry = onRetrySearch,
                    onOpenSettings = onOpenSettings,
                )
            }
        }

        if (visibleMatches.isEmpty() && !state.isJobRunning) {
            item(key = "empty") {
                EmptyStatePanel(
                    icon = Icons.Rounded.SearchOff,
                    title = if (allMatches.isEmpty()) "No reverse matches yet" else "No matches in this filter",
                    description = if (allMatches.isEmpty()) {
                        "Select deduplicated keyframes in the Frame Workbench and run reverse search to find original uploads and longer extended cuts."
                    } else {
                        "Switch back to All to inspect every candidate match returned by the provider."
                    },
                    actionLabel = if (allMatches.isEmpty()) "Open Workbench" else "Show All Matches",
                    onAction = {
                        if (allMatches.isEmpty()) onGoToWorkbench()
                        else onFilterSelected(ResultsFilter.ALL)
                    },
                )
            }
        } else {
            itemsIndexed(visibleMatches, key = { _, item -> item.id }) { index, match ->
                MatchResultCard(
                    match = match,
                    index = index,
                    resolveImageUrl = resolveImageUrl,
                    onOpenUrl = { url ->
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        runCatching { context.startActivity(intent) }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchResultCard(
    match: SearchMatchDto,
    index: Int,
    resolveImageUrl: (String) -> String,
    onOpenUrl: (String) -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val reveal by rememberStaggeredRevealProgress(index = index, key = match.id)

    val (tone, icon) = when {
        match.isExtendedCut -> BadgeTone.EMERALD to Icons.Rounded.AutoGraph
        match.classification == "exact_match" -> BadgeTone.CYAN to Icons.Rounded.CheckCircle
        match.classification == "shorter_clip" -> BadgeTone.NEUTRAL to Icons.Rounded.ContentCut
        else -> BadgeTone.NEUTRAL to Icons.Rounded.Public
    }

    TactileSurfaceCard(
        modifier = Modifier.graphicsLayer {
            alpha = reveal
            translationY = if (reduced) 0f else (1f - reveal) * 18f
        },
        containerColor = if (match.isExtendedCut) TraceColors.SurfaceElevated else TraceColors.Surface,
        accentBorderColor = if (match.isExtendedCut) TraceColors.EmeraldBorder else null,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(TraceSpacing.Sm)) {
            // Semantic status badge row
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusBadge(
                    label = formatDeltaLabel(match.durationDeltaSeconds),
                    tone = tone,
                    icon = icon,
                    tabular = true,
                )
                StatusBadge(
                    label = match.platform,
                    tone = BadgeTone.NEUTRAL,
                )
                StatusBadge(
                    label = match.provider,
                    tone = BadgeTone.NEUTRAL,
                )
            }

            // Thumbnail + Title & Domain
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TraceSpacing.Sm),
                verticalAlignment = Alignment.Top,
            ) {
                val thumb = match.thumbnailUrl
                if (!thumb.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .size(width = 104.dp, height = 66.dp)
                            .clip(TraceShapes.Control)
                            .background(TraceColors.Canvas)
                    ) {
                        AsyncImage(
                            model = resolveImageUrl(thumb),
                            contentDescription = "Preview for ${match.title}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = match.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TraceColors.InkPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = match.domain,
                        style = MaterialTheme.typography.labelMedium,
                        color = TraceColors.InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    match.confidenceNote?.takeIf { it.isNotBlank() }?.let { note ->
                        Text(
                            text = note,
                            style = MaterialTheme.typography.labelSmall,
                            color = TraceColors.InkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Custom Canvas duration-delta comparison visualizer
            DurationDeltaBar(
                inputDurationSeconds = match.inputDurationSeconds,
                matchedDurationSeconds = match.matchedDurationSeconds,
            )

            // Action CTA
            Button(
                onClick = { onOpenUrl(match.matchedUrl) },
                shape = TraceShapes.Control,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (match.isExtendedCut) TraceColors.Emerald else TraceColors.SurfaceHigh,
                    contentColor = if (match.isExtendedCut) TraceColors.InkOnAccent else TraceColors.InkPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = TraceSpacing.MinTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (match.isExtendedCut) "Open Extended Source" else "Open Matched URL",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}
