package com.inkrest.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.inkrest.app.data.DocumentRepository
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.domain.DocumentSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

enum class LibraryFilter {
    ALL,
    HANDWRITTEN,
    PRINTED,
    PDF,
}

data class LibraryUiState(
    val documents: List<DocumentRecord> = emptyList(),
    val totalCount: Int = 0,
    val filter: LibraryFilter = LibraryFilter.ALL,
    val query: String = "",
    val searchVisible: Boolean = false,
)

class LibraryViewModel(repository: DocumentRepository) : ViewModel() {
    private val filter = MutableStateFlow(LibraryFilter.ALL)
    private val query = MutableStateFlow("")
    private val searchVisible = MutableStateFlow(false)

    val uiState: StateFlow<LibraryUiState> = combine(
        repository.libraryDocuments,
        repository.ocrDocumentIds,
        filter,
        query,
        searchVisible,
    ) { documents, ocrIds, activeFilter, searchQuery, isSearchVisible ->
        val normalizedQuery = searchQuery.trim()
        val filtered = documents.filter { document ->
            val matchesFilter = when (activeFilter) {
                LibraryFilter.ALL -> true
                LibraryFilter.HANDWRITTEN -> document.source != DocumentSource.PDF &&
                    document.id !in ocrIds
                LibraryFilter.PRINTED -> document.id in ocrIds
                LibraryFilter.PDF -> document.source == DocumentSource.PDF
            }
            val matchesQuery = normalizedQuery.isEmpty() ||
                document.title.contains(normalizedQuery, ignoreCase = true)
            matchesFilter && matchesQuery
        }
        LibraryUiState(
            documents = filtered,
            totalCount = documents.size,
            filter = activeFilter,
            query = searchQuery,
            searchVisible = isSearchVisible,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState(),
    )

    fun setFilter(value: LibraryFilter) {
        filter.value = value
    }

    fun setQuery(value: String) {
        query.value = value
    }

    fun toggleSearch() {
        searchVisible.value = !searchVisible.value
        if (!searchVisible.value) query.value = ""
    }

    companion object {
        fun factory(repository: DocumentRepository): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { LibraryViewModel(repository) }
            }
    }
}
