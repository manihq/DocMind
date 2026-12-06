package com.manihq.docmind.feature.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manihq.docmind.data.repository.RoomConversationRepository
import com.manihq.docmind.data.system.ConnectivityObserver
import com.manihq.docmind.domain.model.AiProviderType
import com.manihq.docmind.domain.model.ChatMessage
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentFilter
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.EvidenceLevel
import com.manihq.docmind.domain.rag.ChatEvent
import com.manihq.docmind.domain.rag.RagChatUseCase
import com.manihq.docmind.domain.repository.ConversationRepository
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.repository.SettingsRepository
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.navigation.ChatRoute
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the assistant is doing right now for the current question. */
sealed interface Generation {
    data object Idle : Generation
    data object Retrieving : Generation
    data class Streaming(val text: String, val evidence: EvidenceLevel?, val sources: Int, val provider: String) : Generation
}

data class ChatUiState(
    val title: String = "Chat",
    /** Null = all documents. */
    val document: Document? = null,
    val scopeLabel: String = "All documents",
    val readyDocuments: Int = 0,
    val messages: List<ChatMessage> = emptyList(),
    val generation: Generation = Generation.Idle,
    val provider: AiProviderType = AiProviderType.MOCK,
    val remoteConsent: Boolean = false,
    val error: DocError? = null,
    val suggestions: List<String> = emptyList(),
    val online: Boolean = true,
) {
    val isBusy get() = generation != Generation.Idle
    val needsConsent get() = provider.requiresNetwork && !remoteConsent
    /** Remote providers can't answer offline; the offline demo still can. */
    val offlineBlocked get() = provider.requiresNetwork && !online
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    savedStateHandle: SavedStateHandle,
    private val chat: RagChatUseCase,
    private val conversations: ConversationRepository,
    private val documents: DocumentRepository,
    private val settings: SettingsRepository,
    connectivity: ConnectivityObserver,
) : ViewModel() {
    // Navigation stores ChatRoute's properties in SavedStateHandle under their names.
    private val documentId: String? = savedStateHandle[ChatRoute::documentId.name]
    private val conversationId = MutableStateFlow<String?>(savedStateHandle[ChatRoute::conversationId.name])
    private val generation = MutableStateFlow<Generation>(Generation.Idle)
    private val error = MutableStateFlow<DocError?>(null)
    private var job: Job? = null

    private val document: Flow<Document?> = documentId?.let { documents.observeDocument(it) } ?: flowOf(null)
    private val ready: Flow<List<Document>> = documents.observeDocuments(DocumentFilter()).map { list -> list.filter { it.status == DocumentStatus.READY } }
    private val messages: Flow<List<ChatMessage>> = conversationId.flatMapLatest { id -> id?.let { conversations.observeMessages(it) } ?: flowOf(emptyList()) }

    val state: StateFlow<ChatUiState> = combine(
        combine(document, ready, messages) { d, r, m -> Triple(d, r, m) },
        generation, combine(settings.settings, connectivity.isOnline) { s, o -> s to o }, error,
    ) { (doc, readyDocs, msgs), gen, (s, online), err ->
        ChatUiState(
            title = doc?.name ?: "Ask your documents",
            document = doc,
            scopeLabel = doc?.name ?: if (readyDocs.size == 1) "1 document" else "All ${readyDocs.size} documents",
            readyDocuments = readyDocs.size,
            messages = msgs,
            generation = gen,
            provider = s.aiProvider,
            remoteConsent = s.remoteAiConsent,
            error = err,
            suggestions = if (msgs.isEmpty()) suggestions(doc) else emptyList(),
            online = online,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatUiState())

    private val scope: Set<String> get() = documentId?.let { setOf(it) } ?: emptySet()

    fun send(question: String) {
        if (question.isBlank() || job?.isActive == true) return
        start { id -> chat.ask(id, question, scope) }
    }

    /** Retry after a failure or regenerate the last answer. */
    fun regenerate() {
        if (job?.isActive == true) return
        start { id -> chat.regenerate(id, scope) }
    }

    fun stop() {
        job?.cancel()
    }

    fun grantConsentAndRetry() {
        viewModelScope.launch {
            settings.setRemoteAiConsent(true)
            error.value = null
            if (state.value.messages.lastOrNull()?.role == com.manihq.docmind.domain.model.MessageRole.USER) regenerate()
        }
    }

    fun dismissError() { error.value = null }

    private fun start(block: (String) -> Flow<ChatEvent>) {
        error.value = null
        job = viewModelScope.launch {
            val id = conversationId.value ?: conversations.createConversation(documentId, RoomConversationRepository.NEW_TITLE).id.also { conversationId.value = it }
            try {
                block(id).collect { event ->
                    when (event) {
                        ChatEvent.Retrieving -> generation.value = Generation.Retrieving
                        is ChatEvent.Generating -> generation.value = Generation.Streaming("", event.evidence, event.sources, event.providerLabel)
                        is ChatEvent.Partial -> generation.update { (it as? Generation.Streaming)?.copy(text = event.text) ?: Generation.Streaming(event.text, null, 0, "") }
                        is ChatEvent.Completed -> generation.value = Generation.Idle
                        is ChatEvent.Failed -> { generation.value = Generation.Idle; error.value = event.error }
                    }
                }
            } finally {
                generation.value = Generation.Idle
            }
        }
    }

    private fun suggestions(doc: Document?): List<String> = if (doc != null) listOf(
        "What is this document about?",
        "Summarize the key points",
        "What are the important definitions?",
        "Are there any deadlines or action items?",
    ) else listOf(
        "What topics do my documents cover?",
        "Compare the main ideas across my documents",
        "Which document mentions deadlines?",
    )

}
