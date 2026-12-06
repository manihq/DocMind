package com.manihq.docmind.feature.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manihq.docmind.designsystem.component.ChatBubble
import com.manihq.docmind.designsystem.component.CitationCard
import com.manihq.docmind.designsystem.component.EmptyState
import com.manihq.docmind.designsystem.component.MarkdownText
import com.manihq.docmind.designsystem.component.StatusChip
import com.manihq.docmind.designsystem.component.StatusTone
import com.manihq.docmind.designsystem.component.TypingIndicator
import com.manihq.docmind.designsystem.theme.Spacing
import com.manihq.docmind.domain.model.AiProviderType
import com.manihq.docmind.domain.model.ChatMessage
import com.manihq.docmind.domain.model.EvidenceLevel
import com.manihq.docmind.domain.model.MessageRole
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.feature.common.ConsentDialog
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(onBack: () -> Unit, onOpenCitation: (documentId: String, page: Int) -> Unit, viewModel: ChatViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val itemCount = state.messages.size + if (state.isBusy) 1 else 0
    LaunchedEffect(itemCount, (state.generation as? Generation.Streaming)?.text?.length?.div(200)) {
        if (itemCount > 0) listState.animateScrollToItem(itemCount - 1)
    }

    val error = state.error
    if (error is DocError.ConsentRequired) {
        ConsentDialog(state.provider, onAllow = viewModel::grantConsentAndRetry, onDismiss = viewModel::dismissError)
    } else if (error != null) {
        LaunchedEffect(error) {
            snackbar.showSnackbar(error.message)
            viewModel.dismissError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(state.scopeLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            ProviderBanner(state.provider, state.remoteConsent)
            if (state.offlineBlocked) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.WifiOff, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("You're offline. ${state.provider.label} needs a connection; switch to the offline demo in Settings or try again later.", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                if (state.messages.isEmpty() && !state.isBusy) {
                    item {
                        EmptyState(
                            icon = Icons.Outlined.QuestionAnswer,
                            title = if (state.document == null && state.readyDocuments == 0) "No ready documents" else "Ask anything",
                            message = if (state.document == null && state.readyDocuments == 0) "Import a document and wait for it to finish processing first."
                            else "Answers are built only from your documents, with citations to the pages they came from.",
                        )
                    }
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.suggestions.forEach { s -> SuggestionChip(onClick = { viewModel.send(s) }, label = { Text(s) }) }
                        }
                    }
                }
                items(state.messages, key = { it.id }) { message ->
                    val isLast = message.id == state.messages.lastOrNull()?.id
                    MessageItem(
                        message = message,
                        showRegenerate = isLast && message.role == MessageRole.ASSISTANT && !state.isBusy,
                        onCopy = {
                            clipboard.setText(AnnotatedString(message.content))
                            scope.launch { snackbar.showSnackbar("Copied") }
                        },
                        onRegenerate = viewModel::regenerate,
                        onCitation = onOpenCitation,
                    )
                }
                if (state.messages.lastOrNull()?.role == MessageRole.USER && !state.isBusy) {
                    item {
                        TextButton(onClick = viewModel::regenerate) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("No answer yet. Retry")
                        }
                    }
                }
                when (val g = state.generation) {
                    Generation.Idle -> Unit
                    Generation.Retrieving -> item { ChatBubble(isUser = false) { Text("Searching your documents…", style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.height(8.dp)); TypingIndicator() } }
                    is Generation.Streaming -> item {
                        ChatBubble(isUser = false, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                            if (g.text.isEmpty()) TypingIndicator() else MarkdownText(g.text)
                            Spacer(Modifier.height(8.dp))
                            Text("${g.provider} · ${g.sources} sources", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Composer(
                value = input,
                onValueChange = { input = it },
                busy = state.isBusy,
                enabled = (state.document != null || state.readyDocuments > 0) && !state.offlineBlocked,
                onSend = { viewModel.send(input); input = "" },
                onStop = viewModel::stop,
            )
        }
    }
}

@Composable
private fun ProviderBanner(provider: AiProviderType, consent: Boolean) {
    val (icon, text) = when {
        provider == AiProviderType.MOCK -> Icons.Outlined.Science to "Offline demo: answers are extracted from your documents by a mock AI, not generated by a real model."
        consent -> Icons.Outlined.CloudUpload to "Relevant excerpts are sent to ${provider.label} to generate answers."
        else -> Icons.Outlined.Info to "${provider.label} needs your permission before any excerpt is sent."
    }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageItem(
    message: ChatMessage,
    showRegenerate: Boolean,
    onCopy: () -> Unit,
    onRegenerate: () -> Unit,
    onCitation: (String, Int) -> Unit,
) {
    val isUser = message.role == MessageRole.USER
    Column {
        ChatBubble(isUser = isUser) {
            if (isUser) Text(message.content, style = MaterialTheme.typography.bodyLarge) else MarkdownText(message.content)
            if (message.errorMessage != null) {
                Spacer(Modifier.height(6.dp))
                Text(if (message.errorMessage == "Stopped") "Stopped by you" else "Incomplete: ${message.errorMessage}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
        if (!isUser) {
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
                message.evidence?.let { EvidenceChip(it) }
                message.providerLabel?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterVertically))
                }
                IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy answer", modifier = Modifier.size(16.dp)) }
                if (showRegenerate) IconButton(onClick = onRegenerate, modifier = Modifier.size(32.dp)) { Icon(Icons.Outlined.Refresh, contentDescription = "Regenerate answer", modifier = Modifier.size(16.dp)) }
            }
            if (message.citations.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("Sources", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    message.citations.forEach { c ->
                        CitationCard(c.marker, c.documentName, "Page ${c.pageNumber}", c.excerpt, onClick = { onCitation(c.documentId, c.pageNumber) })
                    }
                }
            }
        }
    }
}

@Composable
private fun EvidenceChip(level: EvidenceLevel) = when (level) {
    EvidenceLevel.STRONG -> StatusChip("Well supported", StatusTone.Success)
    EvidenceLevel.PARTIAL -> StatusChip("Partly supported", StatusTone.Working)
    EvidenceLevel.INSUFFICIENT -> StatusChip("Not in documents", StatusTone.Neutral)
}

@Composable
private fun Composer(value: String, onValueChange: (String) -> Unit, busy: Boolean, enabled: Boolean, onSend: () -> Unit, onStop: () -> Unit) {
    Surface(tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = 10.dp), verticalAlignment = Alignment.Bottom) {
            OutlinedTextField(
                value = value,
                onValueChange = { if (it.length <= 2000) onValueChange(it) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask about your documents") },
                enabled = enabled,
                maxLines = 5,
                shape = RoundedCornerShape(24.dp),
            )
            Spacer(Modifier.width(8.dp))
            if (busy) {
                FilledIconButton(onClick = onStop, modifier = Modifier.semantics { contentDescription = "Stop generating" }) { Icon(Icons.Outlined.Stop, contentDescription = null) }
            } else {
                FilledIconButton(onClick = onSend, enabled = enabled && value.trim().length >= 3) { Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send") }
            }
        }
    }
}
