package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.local.ColorIdenDatabase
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
import com.example.ui.theme.ColorIdenTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ColorIdenTheme {
                ColorIdenApp()
            }
        }
    }
}

@Composable
fun ColorIdenApp() {
    val context = LocalContext.current
    val repository = remember(context) {
        val db = ColorIdenDatabase.getInstance(context.applicationContext)
        PaletteHistoryRepository(
            context = context.applicationContext,
            dao = db.capturedPaletteDao()
        )
    }

    val captureViewModel: CaptureViewModel = viewModel(
        factory = CaptureViewModel.Factory(repository)
    )
    val historyViewModel: HistoryViewModel = viewModel(
        factory = HistoryViewModel.Factory(repository)
    )
    val historyState by historyViewModel.uiState.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val isCaptureSelected = currentDestination?.hasRoute<CaptureRoute>() == true
    val isHistorySelected = currentDestination?.hasRoute<HistoryRoute>() == true
    val showBottomDock = isCaptureSelected || isHistorySelected

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = CaptureRoute,
            modifier = Modifier.fillMaxSize()
        ) {
            composable<CaptureRoute> {
                CaptureScreen(
                    viewModel = captureViewModel,
                    onOpenDetail = { itemId ->
                        navController.navigate(PaletteDetailRoute(itemId))
                    }
                )
            }

            composable<HistoryRoute> {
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

            composable<PaletteDetailRoute> { entry ->
                val route: PaletteDetailRoute = entry.toRoute()
                val item by remember(route.itemId) {
                    historyViewModel.observeItem(route.itemId)
                }.collectAsStateWithLifecycle(initialValue = null)

                PaletteDetailScreen(
                    item = item,
                    onBack = { navController.popBackStack() },
                    onRename = { newLabel ->
                        historyViewModel.renameItem(route.itemId, newLabel)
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
                isCaptureSelected = isCaptureSelected,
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
                }
            )
        }
    }
}
