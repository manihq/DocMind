package com.manihq.docmind.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manihq.docmind.domain.ingestion.ProcessingScheduler
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentFilter
import com.manihq.docmind.domain.model.DocumentSort
import com.manihq.docmind.domain.model.DocumentType
import com.manihq.docmind.domain.repository.DocumentImporter
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUiState(
    val loading: Boolean = true,
    val documents: List<Document> = emptyList(),
    val filter: DocumentFilter = DocumentFilter(),
    val importing: Boolean = false,
)

class LibraryViewModel(
    private val repository: DocumentRepository,
    private val importer: DocumentImporter,
    private val scheduler: ProcessingScheduler,
) : ViewModel() {
    private val filter = MutableStateFlow(DocumentFilter())
    private val importing = MutableStateFlow(false)
    private val _messages = MutableStateFlow<String?>(null)
    /** One-off user messages (snackbar). */
    val messages: StateFlow<String?> = _messages.asStateFlow()

    val state: StateFlow<LibraryUiState> = filter.debounce { if (it.query.isEmpty()) 0 else 250 }
        .flatMapLatest { f -> repository.observeDocuments(f) }
        .let { docs -> combine(docs, importing, filter) { list, imp, current -> LibraryUiState(false, list, current, imp) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun setQuery(query: String) = filter.update { it.copy(query = query) }
    fun setType(type: DocumentType?) = filter.update { it.copy(type = type) }
    fun toggleFavoritesOnly() = filter.update { it.copy(favoritesOnly = !it.favoritesOnly) }
    fun setSort(sort: DocumentSort) = filter.update { it.copy(sort = sort) }

    fun import(uris: List<String>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            importing.value = true
            var imported = 0
            val problems = mutableListOf<String>()
            for (uri in uris) {
                when (val result = importer.import(uri)) {
                    is Outcome.Success -> if (result.value.isDuplicate) {
                        problems += "\"${result.value.document.name}\" is already in your library."
                    } else {
                        imported++
                        scheduler.enqueue(result.value.document.id)
                    }
                    is Outcome.Failure -> problems += result.error.message
                }
            }
            importing.value = false
            _messages.value = buildList {
                if (imported > 0) add(if (imported == 1) "Imported 1 document. Processing has started." else "Imported $imported documents. Processing has started.")
                addAll(problems.distinct())
            }.joinToString("\n").ifBlank { null }
        }
    }

    fun toggleFavorite(document: Document) = viewModelScope.launch { repository.setFavorite(document.id, !document.isFavorite) }

    fun rename(document: Document, name: String) = viewModelScope.launch {
        when (val r = repository.rename(document.id, name)) {
            is Outcome.Failure -> _messages.value = r.error.message
            is Outcome.Success -> _messages.value = "Renamed to \"${name.trim()}\"."
        }
    }

    fun delete(document: Document) = viewModelScope.launch {
        scheduler.cancel(document.id)
        when (val r = repository.delete(document.id)) {
            is Outcome.Failure -> _messages.value = r.error.message
            is Outcome.Success -> _messages.value = "Deleted \"${document.name}\"."
        }
    }

    fun retry(document: Document) = scheduler.retry(document.id)
    fun cancel(document: Document) = scheduler.cancel(document.id)
    fun messageShown() { _messages.value = null }
}
