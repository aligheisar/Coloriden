package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object CaptureRoute

@Serializable
data object HistoryRoute

@Serializable
data object SettingsRoute

@Serializable
data class PaletteDetailRoute(val itemId: Long)
