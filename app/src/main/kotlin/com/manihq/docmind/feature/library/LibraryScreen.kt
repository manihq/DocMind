package com.manihq.docmind.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manihq.docmind.designsystem.component.ConfirmDialog
import com.manihq.docmind.designsystem.component.DocButton
import com.manihq.docmind.designsystem.component.DocLoading
import com.manihq.docmind.designsystem.component.DocTextField
import com.manihq.docmind.designsystem.component.DocumentListItem
import com.manihq.docmind.designsystem.component.EmptyState
import com.manihq.docmind.designsystem.theme.Spacing
import com.manihq.docmind.domain.model.Document
import com.manihq.docmind.domain.model.DocumentSort
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.DocumentType
import com.manihq.docmind.domain.model.SupportedFormats
import com.manihq.docmind.feature.common.fileKind
import com.manihq.docmind.feature.common.label
import com.manihq.docmind.feature.common.subtitle
import com.manihq.docmind.feature.common.tone
import com.manihq.docmind.feature.common.visibleProgress
import org.koin.androidx.compose.koinViewModel

/** Opens the system document picker (Storage Access Framework); no storage permission is needed. */
@Composable
fun rememberDocumentPicker(onPicked: (List<String>) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        onPicked(uris.map { it.toString() })
    }
    return { launcher.launch(SupportedFormats.mimeTypes) }
}

@Composable
fun LibraryScreen(onOpenDocument: (String) -> Unit, viewModel: LibraryViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.messages.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val pick = rememberDocumentPicker(viewModel::import)
    var renaming by remember { mutableStateOf<Document?>(null) }
    var deleting by remember { mutableStateOf<Document?>(null) }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); viewModel.messageShown() }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Library") }, actions = { SortMenu(state.filter.sort, viewModel::setSort) }) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = pick,
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text("Import") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = Spacing.md, end = Spacing.md, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            item {
                DocTextField(
                    value = state.filter.query,
                    onValueChange = viewModel::setQuery,
                    label = "Search by name",
                    leadingIcon = Icons.Outlined.Search,
                    modifier = Modifier.fillMaxWidth(),
                    trailing = if (state.filter.query.isNotEmpty()) ({
                        IconButton(onClick = { viewModel.setQuery("") }) { Icon(Icons.Outlined.Close, contentDescription = "Clear search") }
                    }) else null,
                )
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    item { FilterChip(selected = state.filter.type == null && !state.filter.favoritesOnly, onClick = { viewModel.setType(null); if (state.filter.favoritesOnly) viewModel.toggleFavoritesOnly() }, label = { Text("All") }) }
                    item { FilterChip(selected = state.filter.favoritesOnly, onClick = viewModel::toggleFavoritesOnly, label = { Text("Favorites") }) }
                    items(DocumentType.entries) { type ->
                        FilterChip(selected = state.filter.type == type, onClick = { viewModel.setType(if (state.filter.type == type) null else type) }, label = { Text(type.label()) })
                    }
                }
            }
            if (state.importing) item { LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = "Importing documents" }) }
            when {
                state.loading -> item { Box(Modifier.fillMaxWidth()) { DocLoading(label = "Loading library") } }
                state.documents.isEmpty() && state.filter.isDefault() -> item {
                    EmptyState(
                        icon = Icons.Outlined.FolderOpen,
                        title = "No documents yet",
                        message = "Import PDFs, images or text files. DocMind extracts the text, indexes it and lets you ask questions with page citations.",
                        action = { DocButton("Import documents", onClick = pick, icon = Icons.Outlined.Add) },
                    )
                }
                state.documents.isEmpty() -> item {
                    EmptyState(icon = Icons.Outlined.SearchOff, title = "No matches", message = "Try a different name or clear the filters.")
                }
                else -> items(state.documents, key = { it.id }) { doc ->
                    DocumentListItem(
                        title = doc.name,
                        subtitle = doc.subtitle(),
                        kind = doc.type.fileKind(),
                        statusLabel = if (doc.status.isProcessing && doc.progress > 0f) "${doc.status.label()} · ${(doc.progress * 100).toInt()}%" else doc.status.label(),
                        statusTone = doc.status.tone(),
                        isFavorite = doc.isFavorite,
                        onClick = { onOpenDocument(doc.id) },
                        onToggleFavorite = { viewModel.toggleFavorite(doc) },
                        progress = doc.visibleProgress(),
                        modifier = Modifier.animateItem(),
                        trailing = {
                            DocumentMenu(
                                document = doc,
                                onRename = { renaming = doc },
                                onDelete = { deleting = doc },
                                onRetry = { viewModel.retry(doc) },
                                onCancel = { viewModel.cancel(doc) },
                            )
                        },
                    )
                }
            }
        }
    }

    renaming?.let { doc -> RenameDialog(doc.name, onDismiss = { renaming = null }, onConfirm = { viewModel.rename(doc, it); renaming = null }) }
    deleting?.let { doc ->
        ConfirmDialog(
            title = "Delete document?",
            message = "\"${doc.name}\" and its extracted text, index, chats, summaries and study material will be removed from this device.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { viewModel.delete(doc); deleting = null },
            onDismiss = { deleting = null },
        )
    }
}

private fun com.manihq.docmind.domain.model.DocumentFilter.isDefault() = query.isEmpty() && type == null && !favoritesOnly

fun DocumentType.label() = when (this) {
    DocumentType.PDF -> "PDF"
    DocumentType.IMAGE -> "Images"
    DocumentType.TEXT -> "Text"
}

@Composable
private fun SortMenu(current: DocumentSort, onSelect: (DocumentSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Sort: ${current.label}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DocumentSort.entries.forEach { sort ->
                DropdownMenuItem(
                    text = { Text(sort.label, color = if (sort == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                    onClick = { onSelect(sort); open = false },
                )
            }
        }
    }
}

@Composable
fun DocumentMenu(document: Document, onRename: () -> Unit, onDelete: () -> Unit, onRetry: () -> Unit, onCancel: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More actions for ${document.name}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (document.status == DocumentStatus.FAILED || document.status == DocumentStatus.READY) {
                DropdownMenuItem(text = { Text(if (document.status == DocumentStatus.FAILED) "Retry processing" else "Reprocess") }, leadingIcon = { Icon(Icons.Outlined.Refresh, null) }, onClick = { open = false; onRetry() })
            }
            if (document.status.isProcessing) {
                DropdownMenuItem(text = { Text("Cancel processing") }, leadingIcon = { Icon(Icons.Outlined.StopCircle, null) }, onClick = { open = false; onCancel() })
            }
            DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) }, onClick = { open = false; onRename() })
            DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { open = false; onDelete() })
        }
    }
}

@Composable
fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename document") },
        text = { DocTextField(value = name, onValueChange = { name = it }, label = "Name", modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

