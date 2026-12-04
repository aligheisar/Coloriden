package com.example.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.CapturedPaletteItem
import com.example.data.model.ColorFamilyFilter
import com.example.data.repository.PaletteHistoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistoryUiState(
    val totalCount: Int = 0,
    val items: List<CapturedPaletteItem> = emptyList(),
    val searchQuery: String = "",
    val selectedFamily: ColorFamilyFilter = ColorFamilyFilter.ALL
)

class HistoryViewModel(
    private val repository: PaletteHistoryRepository
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val selectedFamily = MutableStateFlow(ColorFamilyFilter.ALL)

    val uiState: StateFlow<HistoryUiState> = combine(
        repository.observeHistory(),
        searchQuery,
        selectedFamily
    ) { allItems, query, family ->
        val normalizedQuery = query.trim().lowercase()
        val filtered = allItems.filter { item ->
            val matchesFamily = family == ColorFamilyFilter.ALL ||
                item.colorFamily.equals(family.name, ignoreCase = true)

            val matchesQuery = normalizedQuery.isEmpty() ||
                item.objectLabel.lowercase().contains(normalizedQuery) ||
                item.secondaryLabels.any { it.lowercase().contains(normalizedQuery) } ||
                item.swatches.any {
                    it.name.lowercase().contains(normalizedQuery) ||
                        it.hex.lowercase().contains(normalizedQuery)
                }

            matchesFamily && matchesQuery
        }

        HistoryUiState(
            totalCount = allItems.size,
            items = filtered,
            searchQuery = query,
            selectedFamily = family
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HistoryUiState()
    )

    fun observeItem(id: Long): Flow<CapturedPaletteItem?> = repository.observeItem(id)

    fun onSearchQueryChange(newQuery: String) {
        searchQuery.value = newQuery
    }

    fun onFamilyFilterChange(filter: ColorFamilyFilter) {
        selectedFamily.value = filter
    }

    fun renameItem(id: Long, newLabel: String) {
        viewModelScope.launch {
            repository.updateLabel(id, newLabel)
        }
    }

    fun deleteItem(id: Long) {
        viewModelScope.launch {
            repository.deleteItem(id)
        }
    }

    class Factory(private val repository: PaletteHistoryRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HistoryViewModel(repository) as T
        }
    }
}
