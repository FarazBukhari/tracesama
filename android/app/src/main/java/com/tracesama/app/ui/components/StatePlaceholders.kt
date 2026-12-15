package com.tracesama.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.tracesama.app.ui.theme.TraceColors
import com.tracesama.app.ui.theme.TraceShapes
import com.tracesama.app.ui.theme.TraceSpacing

@Composable
fun EmptyStatePanel(
    icon: ImageVector,
    title: String,
    description: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    TactileSurfaceCard(
        modifier = modifier,
        containerColor = TraceColors.Surface,
        contentPadding = PaddingValues(TraceSpacing.Lg),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(TraceSpacing.Sm),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TraceColors.AmberBright,
                modifier = Modifier.size(28.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = TraceColors.InkPrimary,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = TraceColors.InkSecondary,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(TraceSpacing.Xxs))
                Button(
                    onClick = onAction,
                    shape = TraceShapes.Control,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TraceColors.Amber,
                        contentColor = TraceColors.InkOnAccent,
                    ),
                    modifier = Modifier.heightIn(min = TraceSpacing.MinTouchTarget),
                ) {
                    Text(text = actionLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun ErrorRecoveryCard(
    code: String,
    message: String,
    hint: String?,
    retryable: Boolean,
    onRetry: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val icon = when (code) {
        "RATE_LIMITED", "PROVIDER_RATE_LIMITED" -> Icons.Rounded.HourglassTop
        "AUTH_REQUIRED", "PROVIDER_AUTH_FAILED" -> Icons.Rounded.Lock
        "PROXY_UNREACHABLE", "NETWORK_ERROR" -> Icons.Rounded.WifiOff
        else -> Icons.Rounded.ErrorOutline
    }

    val badgeLabel = when (code) {
        "RATE_LIMITED", "PROVIDER_RATE_LIMITED" -> "Rate Limited"
        "AUTH_REQUIRED" -> "Cookies / Auth Required"
        "PLATFORM_BLOCKED" -> "Egress Blocked"
        "PROXY_UNREACHABLE" -> "Tailscale Proxy Offline"
        else -> code.replace("_", " ")
    }

    TactileSurfaceCard(
        modifier = modifier,
        containerColor = TraceColors.CrimsonContainer.copy(alpha = 0.55f),
        accentBorderColor = TraceColors.CrimsonBorder,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(TraceSpacing.Sm)) {
            StatusBadge(
                label = badgeLabel,
                tone = BadgeTone.CRIMSON,
                icon = icon,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.titleSmall,
                color = TraceColors.InkPrimary,
            )
            if (!hint.isNullOrBlank()) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TraceColors.InkSecondary,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(TraceSpacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (retryable && onRetry != null) {
                    Button(
                        onClick = onRetry,
                        shape = TraceShapes.Control,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TraceColors.Amber,
                            contentColor = TraceColors.InkOnAccent,
                        ),
                        modifier = Modifier.heightIn(min = TraceSpacing.MinTouchTarget),
                    ) {
                        Text("Retry", style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (onOpenSettings != null) {
                    OutlinedButton(
                        onClick = onOpenSettings,
                        shape = TraceShapes.Control,
                        modifier = Modifier.heightIn(min = TraceSpacing.MinTouchTarget),
                    ) {
                        Text(
                            "Check Egress & Settings",
                            style = MaterialTheme.typography.labelLarge,
                            color = TraceColors.InkPrimary,
                        )
                    }
                }
            }
        }
    }
}
