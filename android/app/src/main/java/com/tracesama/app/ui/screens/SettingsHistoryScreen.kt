package com.tracesama.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tracesama.app.data.local.TraceHistoryEntity
import com.tracesama.app.data.local.UserSettings
import com.tracesama.app.ui.components.BadgeTone
import com.tracesama.app.ui.components.EmptyStatePanel
import com.tracesama.app.ui.components.StatusBadge
import com.tracesama.app.ui.components.TactileSurfaceCard
import com.tracesama.app.ui.components.formatDurationShort
import com.tracesama.app.ui.theme.TraceColors
import com.tracesama.app.ui.theme.TraceShapes
import com.tracesama.app.ui.theme.TraceSpacing
import com.tracesama.app.ui.theme.TraceType
import com.tracesama.app.ui.viewmodel.TraceUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsHistoryScreen(
    settings: UserSettings,
    state: TraceUiState,
    history: List<TraceHistoryEntity>,
    onSaveBaseUrl: (String) -> Unit,
    onRunEgressCheck: () -> Unit,
    onToggleReduceMotion: (Boolean) -> Unit,
    onLoadHistoryJob: (String) -> Unit,
    onDeleteHistoryItem: (String) -> Unit,
    onClearHistory: () -> Unit,
    contentPadding: PaddingValues,
) {
    var baseUrlDraft by remember { mutableStateOf(settings.baseUrl) }
    LaunchedEffect(settings.baseUrl) {
        baseUrlDraft = settings.baseUrl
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
        item(key = "title") {
            Text(
                text = "Settings & History",
                style = MaterialTheme.typography.headlineMedium,
                color = TraceColors.InkPrimary,
            )
        }

        // Backend URL + health & cookies.txt status
        item(key = "backend_config") {
            TactileSurfaceCard(containerColor = TraceColors.SurfaceElevated) {
                Column(verticalArrangement = Arrangement.spacedBy(TraceSpacing.Sm)) {
                    Text(
                        text = "Backend server",
                        style = MaterialTheme.typography.titleMedium,
                        color = TraceColors.InkPrimary,
                    )
                    Text(
                        text = "Point to your public URL or Tailscale MagicDNS hostname (e.g. http://sama-server:8000).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TraceColors.InkSecondary,
                    )

                    OutlinedTextField(
                        value = baseUrlDraft,
                        onValueChange = { baseUrlDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = TraceShapes.Control,
                        label = { Text("Base URL") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null,
                                tint = TraceColors.AmberBright,
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = TraceColors.Amber,
                            unfocusedBorderColor = TraceColors.HairlineStrong,
                            focusedContainerColor = TraceColors.Canvas,
                            unfocusedContainerColor = TraceColors.Canvas,
                            focusedLabelColor = TraceColors.AmberBright,
                            unfocusedLabelColor = TraceColors.InkMuted,
                        ),
                    )

                    Button(
                        onClick = { onSaveBaseUrl(baseUrlDraft) },
                        shape = TraceShapes.Control,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TraceColors.Amber,
                            contentColor = TraceColors.InkOnAccent,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = TraceSpacing.MinTouchTarget),
                    ) {
                        Text("Save & Verify Connection", style = MaterialTheme.typography.labelLarge)
                    }

                    val health = state.health
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (health != null) {
                            StatusBadge(
                                label = "API v${health.version}",
                                tone = BadgeTone.EMERALD,
                                icon = Icons.Rounded.CheckCircle,
                            )
                            StatusBadge(
                                label = if (health.cookiesTxtPresent) "cookies.txt Active" else "No cookies.txt",
                                tone = if (health.cookiesTxtPresent) BadgeTone.CYAN else BadgeTone.NEUTRAL,
                                icon = Icons.Rounded.Cookie,
                            )
                            StatusBadge(
                                label = if (health.ffmpegAvailable) "ffmpeg OK" else "ffmpeg Missing",
                                tone = if (health.ffmpegAvailable) BadgeTone.NEUTRAL else BadgeTone.CRIMSON,
                            )
                            StatusBadge(
                                label = if (health.ytDlpAvailable) "yt-dlp OK" else "yt-dlp Missing",
                                tone = if (health.ytDlpAvailable) BadgeTone.NEUTRAL else BadgeTone.CRIMSON,
                            )
                        } else {
                            StatusBadge(
                                label = if (state.isCheckingHealth) "Checking backend…" else "Backend Unreachable",
                                tone = if (state.isCheckingHealth) BadgeTone.NEUTRAL else BadgeTone.CRIMSON,
                            )
                        }
                    }
                }
            }
        }

        // Tailscale Egress Check card
        item(key = "egress_card") {
            val egress = state.egress
            val (badgeLabel, tone, icon) = when (egress?.status) {
                "protected" -> Triple("Tailscale Egress Active", BadgeTone.EMERALD, Icons.Rounded.Shield)
                "same_ip_warning" -> Triple("Same IP Warning", BadgeTone.AMBER, Icons.Rounded.WarningAmber)
                "proxy_unreachable" -> Triple("Proxy Unreachable", BadgeTone.CRIMSON, Icons.Rounded.WarningAmber)
                "unconfigured" -> Triple("Direct Egress (Unproxied)", BadgeTone.AMBER, Icons.Rounded.WarningAmber)
                else -> Triple("Not Checked", BadgeTone.NEUTRAL, Icons.Rounded.Shield)
            }

            TactileSurfaceCard(
                containerColor = TraceColors.Surface,
                accentBorderColor = if (egress?.isTailscaleEgressActive == true) TraceColors.EmeraldBorder else null,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(TraceSpacing.Sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Tailscale outbound egress",
                            style = MaterialTheme.typography.titleMedium,
                            color = TraceColors.InkPrimary,
                        )
                        StatusBadge(label = badgeLabel, tone = tone, icon = icon)
                    }

                    Text(
                        text = egress?.message
                            ?: "Verify that yt-dlp and reverse-search traffic exit via your residential Tailscale exit node rather than your server's direct IP.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TraceColors.InkSecondary,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(TraceSpacing.Sm),
                    ) {
                        IpReadoutTile(
                            label = "Server Direct IP",
                            value = egress?.directIp ?: "—",
                            accent = false,
                            modifier = Modifier.weight(1f),
                        )
                        IpReadoutTile(
                            label = "Active Proxy IP",
                            value = egress?.proxiedIp ?: "—",
                            accent = egress?.isTailscaleEgressActive == true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    egress?.activeProxyUrl?.let { proxy ->
                        val latency = egress.latencyMs?.let { " · ${it}ms" }.orEmpty()
                        Text(
                            text = "Proxy: $proxy$latency",
                            style = TraceType.TabularMeta,
                            color = TraceColors.InkMuted,
                        )
                    }

                    OutlinedButton(
                        onClick = onRunEgressCheck,
                        enabled = !state.isCheckingEgress,
                        shape = TraceShapes.Control,
                        border = BorderStroke(1.dp, TraceColors.HairlineStrong),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = TraceSpacing.MinTouchTarget),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = TraceColors.InkPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = if (state.isCheckingEgress) "Testing Egress…" else "Run Egress Check",
                            style = MaterialTheme.typography.labelLarge,
                            color = TraceColors.InkPrimary,
                        )
                    }
                }
            }
        }

        // Motion accessibility control
        item(key = "motion_pref") {
            TactileSurfaceCard(containerColor = TraceColors.Surface) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = TraceSpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Reduced motion",
                            style = MaterialTheme.typography.titleSmall,
                            color = TraceColors.InkPrimary,
                        )
                        Text(
                            text = "Disables spring staggers and press scaling in addition to Android system animator settings.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TraceColors.InkMuted,
                        )
                    }
                    Switch(
                        checked = settings.reduceMotionOverride,
                        onCheckedChange = onToggleReduceMotion,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TraceColors.InkOnAccent,
                            checkedTrackColor = TraceColors.Amber,
                            uncheckedThumbColor = TraceColors.InkSecondary,
                            uncheckedTrackColor = TraceColors.SurfaceHigh,
                        ),
                    )
                }
            }
        }

        // Local Room trace history section
        item(key = "history_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Trace history",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TraceColors.InkPrimary,
                )
                if (history.isNotEmpty()) {
                    TextButton(onClick = onClearHistory) {
                        Text("Clear all", color = TraceColors.InkMuted)
                    }
                }
            }
        }

        if (history.isEmpty()) {
            item(key = "history_empty") {
                EmptyStatePanel(
                    icon = Icons.Rounded.History,
                    title = "No saved traces yet",
                    description = "Every extraction and reverse search is automatically recorded locally in Room for quick recall.",
                )
            }
        } else {
            items(history, key = { it.jobId }) { entry ->
                TactileSurfaceCard(
                    containerColor = TraceColors.Surface,
                    onClick = { onLoadHistoryJob(entry.jobId) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = TraceColors.InkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                StatusBadge(label = entry.sourceLabel, tone = BadgeTone.NEUTRAL)
                                StatusBadge(
                                    label = "${entry.dedupedFrameCount} frames",
                                    tone = BadgeTone.NEUTRAL,
                                    tabular = true,
                                )
                                entry.inputDurationSeconds?.let { dur ->
                                    StatusBadge(
                                        label = formatDurationShort(dur),
                                        tone = BadgeTone.CYAN,
                                        tabular = true,
                                    )
                                }
                                if (entry.extendedCutCount > 0) {
                                    StatusBadge(
                                        label = "${entry.extendedCutCount} extended",
                                        tone = BadgeTone.EMERALD,
                                        icon = Icons.Rounded.AutoGraph,
                                        tabular = true,
                                    )
                                }
                            }
                        }

                        IconButton(onClick = { onDeleteHistoryItem(entry.jobId) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete history entry ${entry.title}",
                                tint = TraceColors.InkMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IpReadoutTile(
    label: String,
    value: String,
    accent: Boolean,
    modifier: Modifier = Modifier,
) {
    TactileSurfaceCard(
        modifier = modifier,
        containerColor = TraceColors.Canvas,
        accentBorderColor = if (accent) TraceColors.EmeraldBorder else null,
        contentPadding = PaddingValues(TraceSpacing.Sm),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TraceColors.InkMuted,
        )
        Text(
            text = value,
            style = TraceType.TabularMetric,
            color = if (accent) TraceColors.EmeraldBright else TraceColors.InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
