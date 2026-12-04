package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.local.ColorIdenDatabase
import com.example.data.preferences.SettingsRepository
import com.example.data.preferences.ThemeMode
import com.example.data.repository.PaletteHistoryRepository
import com.example.ui.capture.CaptureScreen
import com.example.ui.capture.CaptureViewModel
import com.example.ui.components.ExpressiveFloatingNavBar
import com.example.ui.detail.PaletteDetailScreen
import com.example.ui.history.HistoryScreen
import com.example.ui.history.HistoryViewModel
import com.example.ui.navigation.CaptureRoute
import com.example.ui.navigation.HistoryRoute
import com.example.ui.navigation.PaletteDetailRoute
import com.example.ui.navigation.SettingsRoute
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.SettingsViewModel
import com.example.ui.theme.ColorIdenTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ColorIdenApp()
        }
    }
}

private fun NavDestination?.tabOrder(): Int = when {
    this?.hasRoute<CaptureRoute>() == true -> 0
    this?.hasRoute<HistoryRoute>() == true -> 1
    this?.hasRoute<SettingsRoute>() == true -> 2
    else -> 3
}

@Composable
fun ColorIdenApp() {
    val context = LocalContext.current
    val appContext = context.applicationContext

    val repository = remember(appContext) {
        val db = ColorIdenDatabase.getInstance(appContext)
        PaletteHistoryRepository(
            context = appContext,
            dao = db.capturedPaletteDao()
        )
    }
    val settingsRepository = remember(appContext) {
        SettingsRepository(appContext)
    }

    val captureViewModel: CaptureViewModel = viewModel(
        factory = CaptureViewModel.Factory(repository, settingsRepository)
    )
    val historyViewModel: HistoryViewModel = viewModel(
        factory = HistoryViewModel.Factory(repository, settingsRepository)
    )
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.Factory(settingsRepository, repository)
    )

    val historyState by historyViewModel.uiState.collectAsStateWithLifecycle()
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()

    val darkTheme = when (settingsState.settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    ColorIdenTheme(
        darkTheme = darkTheme,
        dynamicColor = settingsState.settings.dynamicColor
    ) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = backStackEntry?.destination

        val isCaptureSelected = currentDestination?.hasRoute<CaptureRoute>() == true
        val isHistorySelected = currentDestination?.hasRoute<HistoryRoute>() == true
        val isSettingsSelected = currentDestination?.hasRoute<SettingsRoute>() == true
        val showBottomDock = isCaptureSelected || isHistorySelected || isSettingsSelected

        val selectedTabIndex = when {
            isCaptureSelected -> 0
            isHistorySelected -> 1
            isSettingsSelected -> 2
            else -> 0
        }

        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = CaptureRoute,
                modifier = Modifier.fillMaxSize()
            ) {
                composable<CaptureRoute>(
                    enterTransition = {
                        val from = initialState.destination.tabOrder()
                        val to = targetState.destination.tabOrder()
                        val dir = if (to >= from) {
                            AnimatedContentTransitionScope.SlideDirection.Start
                        } else {
                            AnimatedContentTransitionScope.SlideDirection.End
                        }
                        slideIntoContainer(dir, animationSpec = tween(280)) + fadeIn(tween(220))
                    },
                    exitTransition = {
                        val from = initialState.destination.tabOrder()
                        val to = targetState.destination.tabOrder()
                        val dir = if (to >= from) {
                            AnimatedContentTransitionScope.SlideDirection.Start
                        } else {
                            AnimatedContentTransitionScope.SlideDirection.End
                        }
                        slideOutOfContainer(dir, animationSpec = tween(250)) + fadeOut(tween(180))
                    }
                ) {
                    CaptureScreen(
                        viewModel = captureViewModel,
                        onOpenDetail = { itemId ->
                            navController.navigate(PaletteDetailRoute(itemId))
                        }
                    )
                }

                composable<HistoryRoute>(
                    enterTransition = {
                        val from = initialState.destination.tabOrder()
                        val to = targetState.destination.tabOrder()
                        val dir = if (to >= from) {
                            AnimatedContentTransitionScope.SlideDirection.Start
                        } else {
                            AnimatedContentTransitionScope.SlideDirection.End
                        }
                        slideIntoContainer(dir, animationSpec = tween(280)) + fadeIn(tween(220))
                    },
                    exitTransition = {
                        val from = initialState.destination.tabOrder()
                        val to = targetState.destination.tabOrder()
                        val dir = if (to >= from) {
                            AnimatedContentTransitionScope.SlideDirection.Start
                        } else {
                            AnimatedContentTransitionScope.SlideDirection.End
                        }
                        slideOutOfContainer(dir, animationSpec = tween(250)) + fadeOut(tween(180))
                    }
                ) {
                    HistoryScreen(
                        viewModel = historyViewModel,
                        onOpenDetail = { itemId ->
                            navController.navigate(PaletteDetailRoute(itemId))
                        },
                        onNavigateToCapture = {
                            navController.navigate(CaptureRoute) {
                                popUpTo(CaptureRoute) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    )
                }

                composable<SettingsRoute>(
                    enterTransition = {
                        val from = initialState.destination.tabOrder()
                        val to = targetState.destination.tabOrder()
                        val dir = if (to >= from) {
                            AnimatedContentTransitionScope.SlideDirection.Start
                        } else {
                            AnimatedContentTransitionScope.SlideDirection.End
                        }
                        slideIntoContainer(dir, animationSpec = tween(280)) + fadeIn(tween(220))
                    },
                    exitTransition = {
                        val from = initialState.destination.tabOrder()
                        val to = targetState.destination.tabOrder()
                        val dir = if (to >= from) {
                            AnimatedContentTransitionScope.SlideDirection.Start
                        } else {
                            AnimatedContentTransitionScope.SlideDirection.End
                        }
                        slideOutOfContainer(dir, animationSpec = tween(250)) + fadeOut(tween(180))
                    }
                ) {
                    SettingsScreen(viewModel = settingsViewModel)
                }

                composable<PaletteDetailRoute>(
                    enterTransition = {
                        slideIntoContainer(
                            AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = tween(300)
                        ) + fadeIn(tween(220))
                    },
                    popExitTransition = {
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = tween(280)
                        ) + fadeOut(tween(200))
                    }
                ) { entry ->
                    val route: PaletteDetailRoute = entry.toRoute()
                    val item by remember(route.itemId) {
                        historyViewModel.observeItem(route.itemId)
                    }.collectAsStateWithLifecycle(initialValue = null)

                    PaletteDetailScreen(
                        item = item,
                        defaultColorFormat = settingsState.settings.defaultColorFormat,
                        hapticsEnabled = settingsState.settings.hapticsEnabled,
                        onBack = { navController.popBackStack() },
                        onRenameRegion = { regionIndex, newLabel ->
                            item?.let { scene ->
                                historyViewModel.renameRegion(
                                    sceneId = route.itemId,
                                    regionIndex = regionIndex,
                                    currentRegions = scene.regions,
                                    newLabel = newLabel
                                )
                            }
                        },
                        onReanalyzeRegion = { regionId, left, top, right, bottom, fallbackLabel ->
                            val currentPath = item?.imagePath ?: return@PaletteDetailScreen null
                            historyViewModel.reanalyzeRegionFromFile(
                                imagePath = currentPath,
                                regionId = regionId,
                                left = left,
                                top = top,
                                right = right,
                                bottom = bottom,
                                fallbackLabel = fallbackLabel
                            )
                        },
                        onSaveRegions = { updatedRegions ->
                            historyViewModel.saveUpdatedRegions(route.itemId, updatedRegions)
                        },
                        onDelete = {
                            historyViewModel.deleteItem(route.itemId)
                            navController.popBackStack()
                        }
                    )
                }
            }

            AnimatedVisibility(
                visible = showBottomDock,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                ExpressiveFloatingNavBar(
                    selectedTabIndex = selectedTabIndex,
                    historyCount = historyState.totalCount,
                    onSelectCapture = {
                        if (!isCaptureSelected) {
                            navController.navigate(CaptureRoute) {
                                popUpTo(CaptureRoute) { inclusive = false }
                                launchSingleTop = true
                            }
                        }
                    },
                    onSelectHistory = {
                        if (!isHistorySelected) {
                            navController.navigate(HistoryRoute) {
                                popUpTo(CaptureRoute) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    },
                    onSelectSettings = {
                        if (!isSettingsSelected) {
                            navController.navigate(SettingsRoute) {
                                popUpTo(CaptureRoute) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    }
                )
            }
        }
    }
}
