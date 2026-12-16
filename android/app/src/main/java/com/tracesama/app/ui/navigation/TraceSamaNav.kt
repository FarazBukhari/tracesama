package com.tracesama.app.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Input
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.tracesama.app.ui.screens.IngestScreen
import com.tracesama.app.ui.screens.ResultsScreen
import com.tracesama.app.ui.screens.SettingsHistoryScreen
import com.tracesama.app.ui.screens.WorkbenchScreen
import com.tracesama.app.ui.theme.LocalReducedMotion
import com.tracesama.app.ui.theme.TraceColors
import com.tracesama.app.ui.viewmodel.TraceSamaViewModel

sealed class TraceDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    data object Ingest : TraceDestination("ingest", "Ingest", Icons.AutoMirrored.Rounded.Input)
    data object Workbench : TraceDestination("workbench", "Frames", Icons.Rounded.BurstMode)
    data object Results : TraceDestination("results", "Matches", Icons.Rounded.AutoGraph)
    data object Settings : TraceDestination("settings", "Settings", Icons.Rounded.Tune)
}

private val TopDestinations = listOf(
    TraceDestination.Ingest,
    TraceDestination.Workbench,
    TraceDestination.Results,
    TraceDestination.Settings,
)

@Composable
fun TraceSamaRoot(viewModel: TraceSamaViewModel) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(state.navigateToWorkbenchEvent) {
        if (state.navigateToWorkbenchEvent > 0L) {
            navigateTo(TraceDestination.Workbench.route)
        }
    }

    LaunchedEffect(state.navigateToResultsEvent) {
        if (state.navigateToResultsEvent > 0L) {
            navigateTo(TraceDestination.Results.route)
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val frameCount = state.activeJob?.frames?.size ?: 0
    val extendedCount = state.activeJob?.matches?.count { it.isExtendedCut } ?: 0

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = TraceColors.Canvas,
        bottomBar = {
            NavigationBar(
                containerColor = TraceColors.Surface,
                tonalElevation = 0.dp,
            ) {
                TopDestinations.forEach { dest ->
                    val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                    val badgeCount = when (dest) {
                        TraceDestination.Workbench -> frameCount
                        TraceDestination.Results -> extendedCount
                        else -> 0
                    }

                    NavigationBarItem(
                        selected = selected,
                        onClick = { navigateTo(dest.route) },
                        icon = {
                            if (badgeCount > 0) {
                                BadgedBox(
                                    badge = {
                                        Badge(
                                            containerColor = if (dest == TraceDestination.Results) {
                                                TraceColors.Emerald
                                            } else {
                                                TraceColors.Amber
                                            },
                                            contentColor = TraceColors.InkOnAccent,
                                        ) {
                                            Text(badgeCount.toString())
                                        }
                                    }
                                ) {
                                    Icon(imageVector = dest.icon, contentDescription = dest.label)
                                }
                            } else {
                                Icon(imageVector = dest.icon, contentDescription = dest.label)
                            }
                        },
                        label = { Text(dest.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = TraceColors.AmberBright,
                            selectedTextColor = TraceColors.AmberBright,
                            indicatorColor = TraceColors.AmberContainer,
                            unselectedIconColor = TraceColors.InkMuted,
                            unselectedTextColor = TraceColors.InkMuted,
                        ),
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TraceDestination.Ingest.route,
            enterTransition = {
                if (reducedMotion) EnterTransition.None
                else fadeIn() + slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Up) { it / 16 }
            },
            exitTransition = {
                if (reducedMotion) ExitTransition.None else fadeOut()
            },
        ) {
            composable(TraceDestination.Ingest.route) {
                IngestScreen(
                    state = state,
                    onUrlChanged = viewModel::updateUrlInput,
                    onLocalMediaPicked = viewModel::selectLocalMedia,
                    onModeChanged = viewModel::setExtractionMode,
                    onIntervalChanged = viewModel::setIntervalSeconds,
                    onSceneThresholdChanged = viewModel::setSceneThreshold,
                    onMaxFramesChanged = viewModel::setMaxFrames,
                    onExtractClick = { viewModel.startExtraction(context.contentResolver) },
                    onOpenSettings = { navigateTo(TraceDestination.Settings.route) },
                    contentPadding = innerPadding,
                )
            }

            composable(TraceDestination.Workbench.route) {
                WorkbenchScreen(
                    state = state,
                    resolveImageUrl = viewModel::resolveMediaUrl,
                    onInspectFrame = viewModel::inspectFrame,
                    onToggleFrame = viewModel::toggleFrameSelection,
                    onSelectAll = viewModel::selectAllFrames,
                    onSelectTopFour = { viewModel.selectTopFrames(4) },
                    onClearSelection = viewModel::clearSelectedFrames,
                    onSelectProvider = viewModel::setSearchProvider,
                    onTriggerSearch = viewModel::triggerReverseSearch,
                    onGoToIngest = { navigateTo(TraceDestination.Ingest.route) },
                    contentPadding = innerPadding,
                )
            }

            composable(TraceDestination.Results.route) {
                ResultsScreen(
                    state = state,
                    resolveImageUrl = viewModel::resolveMediaUrl,
                    onFilterSelected = viewModel::setResultsFilter,
                    onDownloadMatch = { match -> viewModel.downloadMatch(context, match) },
                    onGoToWorkbench = { navigateTo(TraceDestination.Workbench.route) },
                    onRetrySearch = viewModel::triggerReverseSearch,
                    onOpenSettings = { navigateTo(TraceDestination.Settings.route) },
                    contentPadding = innerPadding,
                )
            }

            composable(TraceDestination.Settings.route) {
                SettingsHistoryScreen(
                    settings = settings,
                    state = state,
                    history = history,
                    onSaveBaseUrl = viewModel::saveBaseUrl,
                    onRunEgressCheck = viewModel::runEgressCheck,
                    onToggleReduceMotion = viewModel::setReduceMotion,
                    onLoadHistoryJob = viewModel::loadHistoryJob,
                    onDeleteHistoryItem = viewModel::deleteHistoryItem,
                    onClearHistory = viewModel::clearHistory,
                    contentPadding = innerPadding,
                )
            }
        }
    }
}
