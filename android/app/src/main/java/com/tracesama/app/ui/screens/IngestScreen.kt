package com.tracesama.app.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.clip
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
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tracesama.app.ui.components.BadgeTone
import com.tracesama.app.ui.components.ErrorRecoveryCard
import com.tracesama.app.ui.components.PipelineProgressBanner
import com.tracesama.app.ui.components.StatusBadge
import com.tracesama.app.ui.components.TactileSurfaceCard
import com.tracesama.app.ui.theme.TraceColors
import com.tracesama.app.ui.theme.TraceShapes
import com.tracesama.app.ui.theme.TraceSpacing
import com.tracesama.app.ui.theme.TraceType
import com.tracesama.app.ui.theme.tactilePressScale
import com.tracesama.app.ui.viewmodel.TraceUiState
import kotlin.math.roundToInt

private val SupportedPlatforms = listOf("Instagram", "Threads", "X", "YouTube", "Facebook")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IngestScreen(
    state: TraceUiState,
    onUrlChanged: (String) -> Unit,
    onLocalMediaPicked: (Uri?, String?, Boolean) -> Unit,
    onModeChanged: (String) -> Unit,
    onIntervalChanged: (Float) -> Unit,
    onSceneThresholdChanged: (Float) -> Unit,
    onMaxFramesChanged: (Int) -> Unit,
    onExtractClick: () -> Unit,
    onOpenSettings: () -> Unit,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val primaryInteraction = remember { MutableInteractionSource() }

    fun queryName(uri: Uri, fallback: String): String {
        var name = fallback
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) name = cursor.getString(idx) ?: name
                }
            }
        return name
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onLocalMediaPicked(uri, queryName(uri, "selected_video.mp4"), false)
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onLocalMediaPicked(uri, queryName(uri, "selected_image.jpg"), true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = TraceSpacing.Md, vertical = TraceSpacing.Md),
        verticalArrangement = Arrangement.spacedBy(TraceSpacing.Md),
    ) {
        // Header + live Tailscale egress indicator
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Trace a clip",
                style = MaterialTheme.typography.headlineMedium,
                color = TraceColors.InkPrimary,
            )

            val egress = state.egress
            val (badgeText, tone, icon) = when {
                egress?.isTailscaleEgressActive == true -> Triple(
                    "Tailscale Egress",
                    BadgeTone.EMERALD,
                    Icons.Rounded.Shield,
                )
                egress != null -> Triple(
                    "Check Egress",
                    BadgeTone.CRIMSON,
                    Icons.Rounded.WarningAmber,
                )
                else -> Triple(
                    "Egress Status",
                    BadgeTone.NEUTRAL,
                    Icons.Rounded.Shield,
                )
            }
            StatusBadge(
                label = badgeText,
                tone = tone,
                icon = icon,
                modifier = Modifier
                    .clip(TraceShapes.Badge)
                    .clickable(onClick = onOpenSettings),
            )
        }

        // Active pipeline progress banner
        val activeJob = state.activeJob
        PipelineProgressBanner(
            visible = state.isJobRunning && activeJob != null,
            stageLabel = activeJob?.stageLabel ?: "Processing clip",
            progress = activeJob?.progress ?: 0.1f,
        )

        // Structured error recovery card
        state.transientError?.let { err ->
            ErrorRecoveryCard(
                code = err.code,
                message = err.message,
                hint = err.hint,
                retryable = err.retryable,
                onRetry = onExtractClick,
                onOpenSettings = onOpenSettings,
            )
        }

        // Source ingest card: URL or local video upload
        TactileSurfaceCard(containerColor = TraceColors.SurfaceElevated) {
            Column(verticalArrangement = Arrangement.spacedBy(TraceSpacing.Sm)) {
                Text(
                    text = "Video source",
                    style = MaterialTheme.typography.titleMedium,
                    color = TraceColors.InkPrimary,
                )

                OutlinedTextField(
                    value = state.urlInput,
                    onValueChange = onUrlChanged,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = TraceShapes.Control,
                    label = { Text("Paste clip URL") },
                    placeholder = { Text("https://instagram.com/reel/...") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = TraceColors.AmberBright,
                        )
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (state.urlInput.isNotBlank()) {
                                IconButton(onClick = { onUrlChanged("") }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear URL",
                                        tint = TraceColors.InkMuted,
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = {
                                        val clipText = clipboard.getText()?.text?.trim()
                                        if (!clipText.isNullOrBlank()) {
                                            onUrlChanged(clipText)
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentPaste,
                                        contentDescription = "Paste URL from clipboard",
                                        tint = TraceColors.AmberBright,
                                    )
                                }
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TraceColors.Amber,
                        unfocusedBorderColor = TraceColors.HairlineStrong,
                        focusedContainerColor = TraceColors.Canvas,
                        unfocusedContainerColor = TraceColors.Canvas,
                        focusedLabelColor = TraceColors.AmberBright,
                        unfocusedLabelColor = TraceColors.InkMuted,
                        cursorColor = TraceColors.AmberBright,
                    ),
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SupportedPlatforms.forEach { platform ->
                        StatusBadge(label = platform, tone = BadgeTone.NEUTRAL)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TraceSpacing.Sm),
                ) {
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        color = TraceColors.Hairline,
                    )
                    Text(
                        text = "or upload from device",
                        style = MaterialTheme.typography.labelMedium,
                        color = TraceColors.InkMuted,
                    )
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        color = TraceColors.Hairline,
                    )
                }

                if (state.selectedLocalFilename != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(TraceSpacing.Xs)) {
                        if (state.selectedLocalIsImage && state.selectedLocalUri != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(TraceShapes.Control)
                            ) {
                                AsyncImage(
                                    model = state.selectedLocalUri,
                                    contentDescription = "Selected image for reverse lookup",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StatusBadge(
                                label = state.selectedLocalFilename,
                                tone = if (state.selectedLocalIsImage) BadgeTone.AMBER else BadgeTone.CYAN,
                                icon = if (state.selectedLocalIsImage) Icons.Rounded.Image else Icons.Rounded.UploadFile,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            IconButton(onClick = { onLocalMediaPicked(null, null, false) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove selected media file",
                                    tint = TraceColors.InkSecondary,
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(TraceSpacing.Xs),
                    ) {
                        OutlinedButton(
                            onClick = { videoPicker.launch(arrayOf("video/*")) },
                            shape = TraceShapes.Control,
                            border = BorderStroke(1.dp, TraceColors.HairlineStrong),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = TraceSpacing.MinTouchTarget),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.UploadFile,
                                contentDescription = null,
                                tint = TraceColors.InkPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Pick Video",
                                style = MaterialTheme.typography.labelLarge,
                                color = TraceColors.InkPrimary,
                            )
                        }

                        OutlinedButton(
                            onClick = { imagePicker.launch(arrayOf("image/*")) },
                            shape = TraceShapes.Control,
                            border = BorderStroke(1.dp, TraceColors.AmberBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = TraceSpacing.MinTouchTarget),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = null,
                                tint = TraceColors.AmberBright,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Pick Image",
                                style = MaterialTheme.typography.labelLarge,
                                color = TraceColors.AmberBright,
                            )
                        }
                    }
                }
            }
        }

        // Extraction pipeline controls (hidden for direct single-image lookup)
        if (!state.selectedLocalIsImage) {
            TactileSurfaceCard(containerColor = TraceColors.Surface) {
            Column(verticalArrangement = Arrangement.spacedBy(TraceSpacing.Md)) {
                Text(
                    text = "Keyframe extraction",
                    style = MaterialTheme.typography.titleMedium,
                    color = TraceColors.InkPrimary,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TraceSpacing.Xs),
                ) {
                    val isScene = state.extractionMode == "scene"
                    FilterChip(
                        selected = isScene,
                        onClick = { onModeChanged("scene") },
                        label = { Text("Scene Cuts") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.MovieFilter,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        shape = TraceShapes.Control,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TraceColors.AmberContainer,
                            selectedLabelColor = TraceColors.AmberBright,
                            selectedLeadingIconColor = TraceColors.AmberBright,
                            containerColor = TraceColors.SurfaceHigh,
                            labelColor = TraceColors.InkSecondary,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isScene,
                            borderColor = TraceColors.Hairline,
                            selectedBorderColor = TraceColors.AmberBorder,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = TraceSpacing.MinTouchTarget),
                    )

                    FilterChip(
                        selected = !isScene,
                        onClick = { onModeChanged("interval") },
                        label = { Text("Fixed Interval") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        shape = TraceShapes.Control,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TraceColors.CyanContainer,
                            selectedLabelColor = TraceColors.Cyan,
                            selectedLeadingIconColor = TraceColors.Cyan,
                            containerColor = TraceColors.SurfaceHigh,
                            labelColor = TraceColors.InkSecondary,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = !isScene,
                            borderColor = TraceColors.Hairline,
                            selectedBorderColor = TraceColors.CyanBorder,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = TraceSpacing.MinTouchTarget),
                    )
                }

                AnimatedContent(
                    targetState = state.extractionMode,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "extractionModeParam",
                ) { mode ->
                    if (mode == "scene") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Scene-change sensitivity",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = "%.2f".format(state.sceneThreshold),
                                    style = TraceType.TabularMetric,
                                    color = TraceColors.AmberBright,
                                )
                            }
                            Slider(
                                value = state.sceneThreshold,
                                onValueChange = onSceneThresholdChanged,
                                valueRange = 0.15f..0.75f,
                                colors = SliderDefaults.colors(
                                    thumbColor = TraceColors.AmberBright,
                                    activeTrackColor = TraceColors.Amber,
                                    inactiveTrackColor = TraceColors.SurfaceHigh,
                                ),
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Sampling step",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = "%.1fs".format(state.intervalSeconds),
                                    style = TraceType.TabularMetric,
                                    color = TraceColors.Cyan,
                                )
                            }
                            Slider(
                                value = state.intervalSeconds,
                                onValueChange = onIntervalChanged,
                                valueRange = 0.5f..10.0f,
                                colors = SliderDefaults.colors(
                                    thumbColor = TraceColors.Cyan,
                                    activeTrackColor = TraceColors.Cyan,
                                    inactiveTrackColor = TraceColors.SurfaceHigh,
                                ),
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Max deduplicated frames",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = "${state.maxFrames} frames",
                            style = TraceType.TabularMetric,
                            color = TraceColors.InkPrimary,
                        )
                    }
                    Slider(
                        value = state.maxFrames.toFloat(),
                        onValueChange = { onMaxFramesChanged(it.roundToInt()) },
                        valueRange = 4f..24f,
                        steps = 19,
                        colors = SliderDefaults.colors(
                            thumbColor = TraceColors.AmberBright,
                            activeTrackColor = TraceColors.Amber,
                            inactiveTrackColor = TraceColors.SurfaceHigh,
                        ),
                    )
                    Text(
                        text = "Deterministic pHash + dHash deduplication strips static or repeated frames before reverse lookup.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TraceColors.InkMuted,
                    )
                }
            }
        }
        }

        // Thumb-zone primary CTA
        val canStart = !state.isSubmitting && !state.isJobRunning &&
            (state.urlInput.isNotBlank() || state.selectedLocalUri != null)
        val ctaLabel = when {
            state.isSubmitting || state.isJobRunning ->
                if (state.selectedLocalIsImage) "Searching Image Source…" else "Extracting Keyframes…"
            state.selectedLocalIsImage -> "Find Source from Image"
            else -> "Extract Keyframes"
        }

        Button(
            onClick = onExtractClick,
            enabled = canStart,
            interactionSource = primaryInteraction,
            shape = TraceShapes.Control,
            colors = ButtonDefaults.buttonColors(
                containerColor = TraceColors.Amber,
                contentColor = TraceColors.InkOnAccent,
                disabledContainerColor = TraceColors.SurfaceHigh,
                disabledContentColor = TraceColors.InkMuted,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .tactilePressScale(primaryInteraction),
        ) {
            Icon(
                imageVector = if (state.selectedLocalIsImage) Icons.Rounded.ImageSearch else Icons.Rounded.AutoAwesomeMotion,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.size(10.dp))
            Text(
                text = ctaLabel,
                style = MaterialTheme.typography.labelLarge,
            )
        }

        Spacer(modifier = Modifier.height(TraceSpacing.Sm))
    }
}
