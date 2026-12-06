package com.manihq.docmind.feature.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.manihq.docmind.domain.ingestion.ProcessingScheduler
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentPage
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.navigation.DocumentRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val document: Document? = null,
    val pages: List<DocumentPage> = emptyList(),
    val deleted: Boolean = false,
)

class DocumentDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val repository: DocumentRepository,
    private val scheduler: ProcessingScheduler,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<DocumentRoute>()
    val documentId = route.id
    /** Page to show first, e.g. when opened from a citation. */
    val initialPage = route.page

    private val deleted = MutableStateFlow(false)
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val state: StateFlow<DetailUiState> = combine(repository.observeDocument(documentId), repository.observePages(documentId), deleted) { doc, pages, gone ->
        DetailUiState(false, doc, pages, gone)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState())

    init {
        viewModelScope.launch { repository.markOpened(documentId) }
    }

    fun toggleFavorite() = viewModelScope.launch { state.value.document?.let { repository.setFavorite(it.id, !it.isFavorite) } }
    fun retry() = scheduler.retry(documentId)
    fun cancel() = scheduler.cancel(documentId)

    fun rename(name: String) = viewModelScope.launch {
        (repository.rename(documentId, name) as? Outcome.Failure)?.let { _message.value = it.error.message }
    }

    fun delete() = viewModelScope.launch {
        scheduler.cancel(documentId)
        when (val r = repository.delete(documentId)) {
            is Outcome.Success -> deleted.value = true
            is Outcome.Failure -> _message.value = r.error.message
        }
    }

    fun messageShown() { _message.value = null }
}
