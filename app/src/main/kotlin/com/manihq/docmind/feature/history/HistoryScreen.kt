package com.manihq.docmind.feature.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.manihq.docmind.designsystem.component.ConfirmDialog
import com.manihq.docmind.designsystem.component.DocCard
import com.manihq.docmind.designsystem.component.EmptyState
import com.manihq.docmind.designsystem.theme.Spacing
import com.manihq.docmind.domain.model.Conversation
import com.manihq.docmind.domain.model.DocumentFilter
import com.manihq.docmind.domain.repository.ConversationRepository
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.feature.common.relativeTime
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

data class HistoryItem(val conversation: Conversation, val scope: String)

class HistoryViewModel(private val conversations: ConversationRepository, documents: DocumentRepository) : ViewModel() {
    val items: StateFlow<List<HistoryItem>?> = combine(conversations.observeConversations(null, 200), documents.observeDocuments(DocumentFilter())) { convs, docs ->
        val names = docs.associate { it.id to it.name }
        convs.map { HistoryItem(it, it.documentId?.let { id -> names[id] ?: "Deleted document" } ?: "All documents") }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun delete(conversation: Conversation) = viewModelScope.launch { conversations.deleteConversation(conversation.id) }
}

@Composable
fun HistoryScreen(onBack: () -> Unit, onOpen: (Conversation) -> Unit, viewModel: HistoryViewModel = koinViewModel()) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<Conversation?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Conversations") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        val list = items
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (list != null && list.isEmpty()) {
                item { EmptyState(Icons.Outlined.Forum, "No conversations yet", "Open a document and ask a question to start one.") }
            }
            items(list.orEmpty(), key = { it.conversation.id }) { item ->
                DocCard(Modifier.fillMaxWidth().animateItem(), onClick = { onOpen(item.conversation) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.conversation.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.scope} · ${relativeTime(item.conversation.updatedAt)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            item.conversation.lastMessagePreview?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        IconButton(onClick = { deleting = item.conversation }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete conversation ${item.conversation.title}") }
                    }
                }
            }
        }
    }
    deleting?.let { c ->
        ConfirmDialog("Delete conversation?", "\"${c.title}\" will be removed.", "Delete", onConfirm = { viewModel.delete(c); deleting = null }, onDismiss = { deleting = null }, destructive = true)
    }
}
