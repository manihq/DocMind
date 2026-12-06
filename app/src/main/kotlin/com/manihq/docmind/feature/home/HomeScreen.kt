package com.manihq.docmind.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.manihq.docmind.designsystem.component.DocCard
import com.manihq.docmind.designsystem.component.DocumentListItem
import com.manihq.docmind.designsystem.component.SectionTitle
import com.manihq.docmind.designsystem.theme.Spacing
import com.manihq.docmind.domain.AppInfo
import com.manihq.docmind.domain.model.Conversation
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.repository.ConversationRepository
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.repository.SettingsRepository
import com.manihq.docmind.feature.common.fileKind
import com.manihq.docmind.feature.common.formatBytes
import com.manihq.docmind.feature.common.label
import com.manihq.docmind.feature.common.relativeTime
import com.manihq.docmind.feature.common.subtitle
import com.manihq.docmind.feature.common.tone
import com.manihq.docmind.feature.common.visibleProgress
import com.manihq.docmind.feature.library.LibraryViewModel
import com.manihq.docmind.feature.library.rememberDocumentPicker
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.koin.androidx.compose.koinViewModel

data class HomeUiState(
    val userName: String = "",
    val total: Int = 0,
    val ready: Int = 0,
    val processing: List<Document> = emptyList(),
    val recent: List<Document> = emptyList(),
    val conversations: List<Conversation> = emptyList(),
    val storageBytes: Long = 0,
)

class HomeViewModel(documents: DocumentRepository, conversations: ConversationRepository, settings: SettingsRepository) : ViewModel() {
    val state: StateFlow<HomeUiState> = combine(
        documents.observeDocuments(),
        documents.observeRecentlyOpened(5),
        conversations.observeConversations(null, 3),
        settings.settings,
    ) { all, recent, convs, s ->
        HomeUiState(
            userName = s.userName,
            total = all.size,
            ready = all.count { it.status == DocumentStatus.READY },
            processing = all.filter { it.status.isProcessing || it.status == DocumentStatus.FAILED },
            recent = recent.ifEmpty { all.take(5) },
            conversations = convs,
            storageBytes = all.sumOf { it.sizeBytes },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())
}

@Composable
fun HomeScreen(
    onOpenDocument: (String) -> Unit,
    onAskAll: () -> Unit,
    onOpenConversation: (Conversation) -> Unit,
    onSearch: () -> Unit,
    onOpenHistory: () -> Unit,
    viewModel: HomeViewModel = koinViewModel(),
    library: LibraryViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by library.messages.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val pick = rememberDocumentPicker(library::import)
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); library.messageShown() } }

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item {
                Column(Modifier.padding(top = Spacing.sm)) {
                    Text(if (state.userName.isBlank()) "Welcome" else "Hi, ${state.userName}", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                    Text(AppInfo.TAGLINE, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Stat("Documents", state.total.toString(), Modifier.weight(1f))
                    Stat("Ready", state.ready.toString(), Modifier.weight(1f))
                    Stat("Stored", formatBytes(state.storageBytes), Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    QuickAction(Icons.Outlined.Add, "Import", Modifier.weight(1f), pick)
                    QuickAction(Icons.Outlined.AutoAwesome, "Ask all", Modifier.weight(1f), onAskAll)
                    QuickAction(Icons.Outlined.Search, "Search", Modifier.weight(1f), onSearch)
                }
            }
            if (state.processing.isNotEmpty()) {
                item { SectionTitle("Processing") }
                items(state.processing, key = { "p-${it.id}" }) { doc -> DocRow(doc, onOpenDocument, { library.toggleFavorite(it) }) }
            }
            if (state.conversations.isNotEmpty()) {
                item { SectionTitle("Continue chatting", action = { androidx.compose.material3.TextButton(onClick = onOpenHistory) { Text("See all") } }) }
                items(state.conversations, key = { "c-${it.id}" }) { conv ->
                    DocCard(onClick = { onOpenConversation(conv) }, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.padding(start = 12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(conv.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    (conv.lastMessagePreview ?: "") .let { if (it.isBlank()) relativeTime(conv.updatedAt) else it },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            if (state.recent.isNotEmpty()) {
                item { SectionTitle("Recent documents") }
                items(state.recent.filterNot { r -> state.processing.any { it.id == r.id } }, key = { "r-${it.id}" }) { doc -> DocRow(doc, onOpenDocument, { library.toggleFavorite(it) }) }
            } else if (state.total == 0) {
                item {
                    DocCard(modifier = Modifier.fillMaxWidth(), onClick = pick) {
                        Text("Start by importing a document", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text("PDF, PNG, JPG or TXT up to 50 MB. Files stay on this device; text is extracted and indexed locally.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun DocRow(doc: Document, onOpen: (String) -> Unit, onFavorite: (Document) -> Unit) {
    DocumentListItem(
        title = doc.name,
        subtitle = doc.subtitle(),
        kind = doc.type.fileKind(),
        statusLabel = doc.status.label(),
        statusTone = doc.status.tone(),
        isFavorite = doc.isFavorite,
        onClick = { onOpen(doc.id) },
        onToggleFavorite = { onFavorite(doc) },
        progress = doc.visibleProgress(),
    )
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    DocCard(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    DocCard(modifier, onClick = onClick) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

