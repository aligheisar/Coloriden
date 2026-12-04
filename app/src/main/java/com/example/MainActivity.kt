package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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
import com.example.ui.navigation.MainTabsRoute
import com.example.ui.navigation.PaletteDetailRoute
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
    val hapticsEnabled = settingsState.settings.hapticsEnabled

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
        val isMainTabsVisible = currentDestination == null || currentDestination.hasRoute<MainTabsRoute>()

        var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }

        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = MainTabsRoute,
                modifier = Modifier.fillMaxSize()
            ) {
                composable<MainTabsRoute> {
                    BackHandler(enabled = selectedTabIndex != 0) {
                        selectedTabIndex = 0
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        // Keep CaptureScreen mounted so switching tabs is instant without CameraX rebind stutter
                        CaptureScreen(
                            viewModel = captureViewModel,
                            isTabActive = isMainTabsVisible && selectedTabIndex == 0,
                            onOpenDetail = { itemId ->
                                navController.navigate(PaletteDetailRoute(itemId))
                            },
                            modifier = Modifier.fillMaxSize()
                        )

                        AnimatedContent(
                            targetState = selectedTabIndex,
                            transitionSpec = {
                                fadeIn(animationSpec = tween(150)) togetherWith
                                    fadeOut(animationSpec = tween(120))
                            },
                            label = "mainTabOverlay"
                        ) { tab ->
                            when (tab) {
                                1 -> HistoryScreen(
                                    viewModel = historyViewModel,
                                    hapticsEnabled = hapticsEnabled,
                                    onOpenDetail = { itemId ->
                                        navController.navigate(PaletteDetailRoute(itemId))
                                    },
                                    onNavigateToCapture = { selectedTabIndex = 0 },
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(Unit) {}
                                )

                                2 -> SettingsScreen(
                                    viewModel = settingsViewModel,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(Unit) {}
                                )

                                else -> Box(modifier = Modifier)
                            }
                        }
                    }
                }

                composable<PaletteDetailRoute>(
                    enterTransition = {
                        slideIntoContainer(
                            AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = tween(260)
                        ) + fadeIn(tween(180))
                    },
                    popExitTransition = {
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = tween(240)
                        ) + fadeOut(tween(160))
                    }
                ) { entry ->
                    val route: PaletteDetailRoute = entry.toRoute()
                    val item by remember(route.itemId) {
                        historyViewModel.observeItem(route.itemId)
                    }.collectAsStateWithLifecycle(initialValue = null)

                    PaletteDetailScreen(
                        item = item,
                        defaultColorFormat = settingsState.settings.defaultColorFormat,
                        hapticsEnabled = hapticsEnabled,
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
                visible = isMainTabsVisible,
                enter = fadeIn(tween(150)) + slideInVertically(initialOffsetY = { it / 2 }),
                exit = fadeOut(tween(120)) + slideOutVertically(targetOffsetY = { it / 2 }),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                ExpressiveFloatingNavBar(
                    selectedTabIndex = selectedTabIndex,
                    historyCount = historyState.totalCount,
                    hapticsEnabled = hapticsEnabled,
                    onSelectCapture = { selectedTabIndex = 0 },
                    onSelectHistory = { selectedTabIndex = 1 },
                    onSelectSettings = { selectedTabIndex = 2 }
                )
            }
        }
    }
}
