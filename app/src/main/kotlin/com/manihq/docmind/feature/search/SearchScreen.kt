package com.manihq.docmind.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.manihq.docmind.designsystem.component.DocCard
import com.manihq.docmind.designsystem.component.DocLoading
import com.manihq.docmind.designsystem.component.DocTextField
import com.manihq.docmind.designsystem.component.EmptyState
import com.manihq.docmind.designsystem.component.ErrorView
import com.manihq.docmind.designsystem.component.FileBadge
import com.manihq.docmind.designsystem.theme.Spacing
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.domain.vector.SearchDocumentsUseCase
import com.manihq.docmind.domain.vector.SearchHit
import com.manihq.docmind.domain.vector.SearchMode
import com.manihq.docmind.feature.common.fileKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import org.koin.androidx.compose.koinViewModel
import java.util.Locale

data class SearchUiState(
    val query: String = "",
    val mode: SearchMode = SearchMode.SEMANTIC,
    val loading: Boolean = false,
    val hits: List<SearchHit> = emptyList(),
    val modelLabel: String? = null,
    val error: DocError? = null,
    val searched: Boolean = false,
    /** E.g. "Searched with the on-device model: not every document is indexed with …". */
    val notice: String? = null,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(private val search: SearchDocumentsUseCase) : ViewModel() {
    private val query = MutableStateFlow("")
    private val mode = MutableStateFlow(SearchMode.SEMANTIC)

    val state: StateFlow<SearchUiState> = combine(query.debounce(300), mode) { q, m -> q.trim() to m }
        .flatMapLatest { (q, m) ->
            flow {
                if (q.length < 2) { emit(SearchUiState(query.value, m)); return@flow }
                emit(SearchUiState(query.value, m, loading = true))
                val result = if (m == SearchMode.SEMANTIC) search.semantic(q) else search.keyword(q)
                emit(
                    when (result) {
                        is Outcome.Success -> SearchUiState(query.value, m, false, result.value.hits, result.value.modelLabel, null, true, result.value.notice)
                        is Outcome.Failure -> SearchUiState(query.value, m, error = result.error, searched = true)
                    },
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    /** The text field reads this directly so typing never waits for the debounce. */
    val queryText: StateFlow<String> = query
    val currentMode: StateFlow<SearchMode> = mode

    fun setQuery(q: String) { query.value = q }
    fun setMode(m: SearchMode) { mode.value = m }
}

@Composable
fun SearchScreen(onOpenResult: (documentId: String, page: Int) -> Unit, viewModel: SearchViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.queryText.collectAsStateWithLifecycle()
    val mode by viewModel.currentMode.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(title = { Text("Search") }) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = Spacing.md, end = Spacing.md, bottom = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            item {
                DocTextField(
                    value = query,
                    onValueChange = viewModel::setQuery,
                    label = "Search all documents",
                    leadingIcon = Icons.Outlined.Search,
                    modifier = Modifier.fillMaxWidth(),
                    trailing = if (query.isNotEmpty()) ({ IconButton(onClick = { viewModel.setQuery("") }) { Icon(Icons.Outlined.Close, contentDescription = "Clear search") } }) else null,
                )
            }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SearchMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = m == mode,
                            onClick = { viewModel.setMode(m) },
                            shape = SegmentedButtonDefaults.itemShape(i, SearchMode.entries.size),
                            label = { Text(if (m == SearchMode.SEMANTIC) "By meaning" else "Exact words") },
                        )
                    }
                }
            }
            item {
                Text(
                    if (mode == SearchMode.SEMANTIC) "Finds passages with similar meaning using ${state.modelLabel ?: "embeddings"}. Scores rank results; they don't prove relevance."
                    else "Finds passages containing the exact words.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.notice?.let { notice ->
                if (mode == SearchMode.SEMANTIC) item { Text(notice, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary) }
            }
            when {
                state.loading -> item { DocLoading(Modifier.fillMaxWidth(), "Searching") }
                state.error != null -> item { ErrorView(state.error!!.message) }
                query.trim().length < 2 -> item { EmptyState(Icons.AutoMirrored.Outlined.ManageSearch, "Search your documents", "Type a question or keywords to find matching passages across every ready document.") }
                state.searched && state.hits.isEmpty() -> item { EmptyState(Icons.Outlined.SearchOff, "No results", "Try different words or switch search mode.") }
                else -> items(state.hits, key = { it.chunk.id }) { hit -> HitCard(hit, query) { onOpenResult(hit.document.id, hit.chunk.pageNumber) } }
            }
        }
    }
}

@Composable
private fun HitCard(hit: SearchHit, query: String, onClick: () -> Unit) {
    DocCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FileBadge(hit.document.type.fileKind())
            Spacer(Modifier.width(12.dp))
            Text(hit.document.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1)
            Text(
                "p. ${hit.chunk.pageNumber}" + if (hit.mode == SearchMode.SEMANTIC) " · " + String.format(Locale.US, "%.2f", hit.score) else "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(highlight(hit.snippet, query), style = MaterialTheme.typography.bodyMedium)
    }
}

private fun highlight(text: String, query: String) = buildAnnotatedString {
    val terms = query.split(Regex("\\s+")).filter { it.length > 2 }.map { it.lowercase() }
    if (terms.isEmpty()) { append(text); return@buildAnnotatedString }
    val pattern = Regex(terms.joinToString("|") { Regex.escape(it) }, RegexOption.IGNORE_CASE)
    var last = 0
    pattern.findAll(text).forEach { m ->
        append(text.substring(last, m.range.first))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.value) }
        last = m.range.last + 1
    }
    append(text.substring(last))
}
