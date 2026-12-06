package com.example.ui.history

import android.content.Context
import android.graphics.BitmapFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.analysis.OfflineObjectDetector
import com.example.analysis.PerceptualSimilarityEngine
import com.example.analysis.Yolo26LiteRtEngine
import com.example.data.model.CapturedPaletteItem
import com.example.data.model.ColorFamilyFilter
import com.example.data.model.DetectedRegionItem
import com.example.data.model.HistoryViewMode
import com.example.data.preferences.SettingsRepository
import com.example.data.preferences.UserSettings
import com.example.data.repository.PaletteHistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class ObjectOccurrence(
    val scene: CapturedPaletteItem,
    val region: DetectedRegionItem,
    val regionIndex: Int
)

data class ObjectGroupSection(
    val objectLabel: String,
    val occurrences: List<ObjectOccurrence>
)

data class HistoryUiState(
    val totalCount: Int = 0,
    val items: List<CapturedPaletteItem> = emptyList(),
    val objectGroups: List<ObjectGroupSection> = emptyList(),
    val similarClusters: List<List<CapturedPaletteItem>> = emptyList(),
    val uniqueSimilarItems: List<CapturedPaletteItem> = emptyList(),
    val searchQuery: String = "",
    val selectedFamily: ColorFamilyFilter = ColorFamilyFilter.ALL,
    val viewMode: HistoryViewMode = HistoryViewMode.TIMELINE
)

class HistoryViewModel(
    private val repository: PaletteHistoryRepository,
    private val settingsRepository: SettingsRepository,
    appContext: Context
) : ViewModel() {

    private val segmentationEngine = Yolo26LiteRtEngine(appContext)
    private val maskGenerationInProgress = ConcurrentHashMap.newKeySet<Long>()

    private val searchQuery = MutableStateFlow("")
    private val selectedFamily = MutableStateFlow(ColorFamilyFilter.ALL)
    private val viewMode = MutableStateFlow(HistoryViewMode.TIMELINE)

    val settingsState: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = UserSettings()
        )

    val uiState: StateFlow<HistoryUiState> = combine(
        repository.observeHistory(),
        searchQuery,
        selectedFamily,
        viewMode
    ) { allItems, query, family, mode ->
        val normalizedQuery = query.trim().lowercase()
        val filtered = allItems.filter { item ->
            val matchesFamily = family == ColorFamilyFilter.ALL ||
                item.colorFamily.equals(family.name, ignoreCase = true) ||
                item.regions.any { it.colorFamily.equals(family.name, ignoreCase = true) }

            val matchesQuery = normalizedQuery.isEmpty() ||
                item.objectLabel.lowercase().contains(normalizedQuery) ||
                item.regions.any { region ->
                    region.label.lowercase().contains(normalizedQuery) ||
                        region.secondaryLabels.any { it.lowercase().contains(normalizedQuery) } ||
                        region.swatches.any {
                            it.name.lowercase().contains(normalizedQuery) ||
                                it.hex.lowercase().contains(normalizedQuery)
                        }
                }

            matchesFamily && matchesQuery
        }

        val groupedByObject = buildObjectGroups(filtered, family, normalizedQuery)
        val similarity = PerceptualSimilarityEngine.groupSimilarShots(filtered)

        HistoryUiState(
            totalCount = allItems.size,
            items = filtered,
            objectGroups = groupedByObject,
            similarClusters = similarity.clusters,
            uniqueSimilarItems = similarity.uniqueItems,
            searchQuery = query,
            selectedFamily = family,
            viewMode = mode
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = HistoryUiState()
        )

    private fun buildObjectGroups(
        scenes: List<CapturedPaletteItem>,
        family: ColorFamilyFilter,
        query: String
    ): List<ObjectGroupSection> {
        val map = linkedMapOf<String, MutableList<ObjectOccurrence>>()
        for (scene in scenes) {
            scene.regions.forEachIndexed { idx, region ->
                val matchesFamily = family == ColorFamilyFilter.ALL ||
                    region.colorFamily.equals(family.name, ignoreCase = true)
                val matchesQuery = query.isEmpty() ||
                    region.label.lowercase().contains(query) ||
                    region.swatches.any {
                        it.name.lowercase().contains(query) ||
                            it.hex.lowercase().contains(query)
                    }
                if (matchesFamily && matchesQuery) {
                    val key = region.label.trim().replaceFirstChar { it.uppercase() }
                    map.getOrPut(key) { mutableListOf() }
                        .add(ObjectOccurrence(scene = scene, region = region, regionIndex = idx))
                }
            }
        }
        return map.entries
            .sortedByDescending { it.value.size }
            .map { (label, occs) ->
                ObjectGroupSection(objectLabel = label, occurrences = occs)
            }
    }

    fun observeItem(id: Long): Flow<CapturedPaletteItem?> = repository.observeItem(id)

    fun ensureSegmentationMasks(
        sceneId: Long,
        imagePath: String,
        regions: List<DetectedRegionItem>
    ) {
        if (regions.isEmpty() || regions.all {
                it.segmentationMaskPath?.let(::File)?.let { maskFile ->
                    val inversePath = it.inverseSegmentationMaskPath?.let(::File)
                    val edgePath = it.segmentationEdgeMaskPath?.let(::File)
                    maskFile.isFile && maskFile.name.contains("_mask_v5_") &&
                        inversePath?.isFile == true && inversePath.name.contains("_inverse_mask_v5_") &&
                        edgePath?.isFile == true && edgePath.name.contains("_edge_mask_v5_")
                } == true
            }
        ) return
        if (!maskGenerationInProgress.add(sceneId)) return

        viewModelScope.launch(Dispatchers.IO) {
            val bitmap = BitmapFactory.decodeFile(imagePath)
            try {
                if (bitmap == null) return@launch
                val settings = settingsState.value
                val maskedRegions = OfflineObjectDetector.attachSegmentationMasks(
                    engine = segmentationEngine,
                    sceneBitmap = bitmap,
                    regions = regions,
                    confidenceThreshold = settings.sensitivity.confidenceThreshold
                )
                if (maskedRegions.any { it.segmentationMask != null }) {
                    repository.updateRegions(sceneId, maskedRegions)
                }
            } finally {
                bitmap?.recycle()
                maskGenerationInProgress.remove(sceneId)
            }
        }
    }

    fun onSearchQueryChange(newQuery: String) {
        searchQuery.value = newQuery
    }

    fun onFamilyFilterChange(filter: ColorFamilyFilter) {
        selectedFamily.value = filter
    }

    fun onViewModeChange(mode: HistoryViewMode) {
        viewMode.value = mode
    }

    fun renameRegion(sceneId: Long, regionIndex: Int, currentRegions: List<DetectedRegionItem>, newLabel: String) {
        val trimmed = newLabel.trim()
        if (trimmed.isEmpty()) return
        val updated = currentRegions.mapIndexed { idx, reg ->
            if (idx == regionIndex) reg.copy(label = trimmed) else reg
        }
        viewModelScope.launch {
            repository.updateRegions(sceneId, updated)
        }
    }

    suspend fun reanalyzeRegionFromFile(
        imagePath: String,
        regionId: String,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        fallbackLabel: String
    ): DetectedRegionItem? = withContext(Dispatchers.IO) {
        val bitmap = BitmapFactory.decodeFile(imagePath) ?: return@withContext null
        try {
            val settings = settingsState.value
            OfflineObjectDetector.analyzeRegionBox(
                sceneBitmap = bitmap,
                regionId = regionId,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                swatchCount = settings.swatchCount,
                confidenceThreshold = settings.sensitivity.confidenceThreshold,
                fallbackLabel = fallbackLabel
            )
        } finally {
            runCatching { bitmap.recycle() }
        }
    }

    fun saveUpdatedRegions(sceneId: Long, regions: List<DetectedRegionItem>) {
        viewModelScope.launch {
            repository.updateRegions(sceneId, regions)
        }
    }

    fun deleteItem(id: Long) {
        viewModelScope.launch {
            repository.deleteItem(id)
        }
    }

    override fun onCleared() {
        segmentationEngine.close()
        super.onCleared()
    }

    class Factory(
        private val repository: PaletteHistoryRepository,
        private val settingsRepository: SettingsRepository,
        private val appContext: Context
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HistoryViewModel(repository, settingsRepository, appContext) as T
        }
    }
}
