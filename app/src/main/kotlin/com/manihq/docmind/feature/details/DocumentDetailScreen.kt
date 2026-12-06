package com.manihq.docmind.feature.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.manihq.docmind.designsystem.component.ConfirmDialog
import com.manihq.docmind.designsystem.component.DocButton
import com.manihq.docmind.designsystem.component.DocButtonStyle
import com.manihq.docmind.designsystem.component.DocCard
import com.manihq.docmind.designsystem.component.DocLoading
import com.manihq.docmind.designsystem.component.DocProgress
import com.manihq.docmind.designsystem.component.EmptyState
import com.manihq.docmind.designsystem.component.FileBadge
import com.manihq.docmind.designsystem.component.StatusChip
import com.manihq.docmind.designsystem.component.StatusTone
import com.manihq.docmind.designsystem.theme.DocColors
import com.manihq.docmind.designsystem.theme.Spacing
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.DocumentType
import com.manihq.docmind.feature.common.fileKind
import com.manihq.docmind.feature.common.label
import com.manihq.docmind.feature.common.subtitle
import com.manihq.docmind.feature.common.tone
import com.manihq.docmind.feature.library.DocumentMenu
import com.manihq.docmind.feature.library.RenameDialog
import org.koin.androidx.compose.koinViewModel
import java.io.File

/** Actions available from a ready document. Study tools are wired in by the navigation host. */
data class DocumentActions(
    val onChat: (String) -> Unit,
    val extra: List<Pair<String, (String) -> Unit>> = emptyList(),
)

@Composable
fun DocumentDetailScreen(onBack: () -> Unit, actions: DocumentActions, viewModel: DocumentDetailViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); viewModel.messageShown() } }
    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }

    val doc = state.document
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(doc?.name ?: "Document", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                actions = {
                    if (doc != null) {
                        IconButton(onClick = viewModel::toggleFavorite) {
                            Icon(
                                if (doc.isFavorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                                contentDescription = if (doc.isFavorite) "Remove from favorites" else "Add to favorites",
                                tint = if (doc.isFavorite) DocColors.Amber else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        DocumentMenu(doc, onRename = { renaming = true }, onDelete = { deleting = true }, onRetry = viewModel::retry, onCancel = viewModel::cancel)
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            state.loading -> DocLoading(Modifier.padding(padding).fillMaxWidth(), "Loading document")
            doc == null -> EmptyState(Icons.Outlined.ErrorOutline, "Document not found", "It may have been deleted.", Modifier.padding(padding))
            else -> {
                val listState = rememberLazyListState()
                // Jump to the cited page once: header (1) + tabs (1) + pages before it.
                LaunchedEffect(state.pages.isNotEmpty()) {
                    if (viewModel.initialPage > 1 && state.pages.isNotEmpty()) listState.scrollToItem(2 + (viewModel.initialPage - 1).coerceAtMost(state.pages.lastIndex))
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    item { Header(doc, actions, viewModel::retry) }
                    item {
                        PrimaryTabRow(selectedTabIndex = tab) {
                            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Preview") })
                            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Extracted text") })
                        }
                    }
                    if (tab == 0) preview(doc, state) else extractedText(state, viewModel.initialPage)
                }
            }
        }
    }

    if (renaming && doc != null) RenameDialog(doc.name, onDismiss = { renaming = false }, onConfirm = { viewModel.rename(it); renaming = false })
    if (deleting && doc != null) {
        ConfirmDialog(
            title = "Delete document?",
            message = "\"${doc.name}\" and everything generated from it will be removed from this device.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { deleting = false; viewModel.delete() },
            onDismiss = { deleting = false },
        )
    }
}

@Composable
private fun Header(doc: Document, actions: DocumentActions, onRetry: () -> Unit) {
    DocCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FileBadge(doc.type.fileKind())
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(doc.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text(doc.subtitle(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
        StatusChip(doc.status.label(), doc.status.tone())
        if (doc.status.isProcessing) {
            Spacer(Modifier.height(10.dp))
            DocProgress(doc.progress)
            Spacer(Modifier.height(6.dp))
            Text("Processing runs in the background. You can leave this screen.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (doc.status == DocumentStatus.FAILED) {
            Spacer(Modifier.height(10.dp))
            Text(doc.errorMessage ?: "Processing failed.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            DocButton("Retry processing", onClick = onRetry, style = DocButtonStyle.Tonal, icon = Icons.Outlined.Refresh)
        }
        if (doc.status == DocumentStatus.READY) {
            Spacer(Modifier.height(14.dp))
            DocButton("Ask questions", onClick = { actions.onChat(doc.id) }, icon = Icons.Outlined.QuestionAnswer, modifier = Modifier.fillMaxWidth())
            if (actions.extra.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    actions.extra.forEach { (label, action) ->
                        DocButton(label, onClick = { action(doc.id) }, style = DocButtonStyle.Tonal, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private fun LazyListScope.preview(doc: Document, state: DetailUiState) {
    when (doc.type) {
        DocumentType.PDF -> {
            val count = maxOf(doc.pageCount, state.pages.size)
            if (count == 0) {
                item { DocLoading(label = "Preparing preview") }
            } else {
                items((1..count).toList(), key = { "preview-$it" }) { page ->
                    Column {
                        Text("Page $page", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        PdfPageImage(doc.filePath, page)
                    }
                }
            }
        }
        DocumentType.IMAGE -> item {
            AsyncImage(model = File(doc.filePath), contentDescription = doc.name, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
        }
        DocumentType.TEXT -> extractedText(state, 0)
    }
}

private fun LazyListScope.extractedText(state: DetailUiState, highlightPage: Int) {
    if (state.pages.isEmpty()) {
        item {
            EmptyState(Icons.Outlined.ErrorOutline, "No extracted text yet", "Text appears here after extraction finishes.")
        }
        return
    }
    items(state.pages, key = { "text-${it.pageNumber}" }) { page ->
        DocCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Page ${page.pageNumber}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (page.pageNumber == highlightPage) StatusChip("Cited", StatusTone.Working)
                if (page.usedOcr) {
                    Spacer(Modifier.width(6.dp))
                    StatusChip("OCR", StatusTone.Neutral)
                }
            }
            Spacer(Modifier.height(8.dp))
            SelectionContainer {
                Text(page.text.ifBlank { "No text found on this page." }, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
