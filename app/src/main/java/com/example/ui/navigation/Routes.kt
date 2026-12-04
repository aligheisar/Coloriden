package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object MainTabsRoute

@Serializable
data class PaletteDetailRoute(val itemId: Long)
