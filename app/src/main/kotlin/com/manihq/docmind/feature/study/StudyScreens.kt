package com.manihq.docmind.feature.study

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manihq.docmind.designsystem.component.DocButton
import com.manihq.docmind.designsystem.component.DocButtonStyle
import com.manihq.docmind.designsystem.component.DocCard
import com.manihq.docmind.designsystem.component.DocLoading
import com.manihq.docmind.designsystem.component.DocProgress
import com.manihq.docmind.designsystem.component.EmptyState
import com.manihq.docmind.designsystem.component.ErrorView
import com.manihq.docmind.designsystem.component.SectionTitle
import com.manihq.docmind.designsystem.component.StatusChip
import com.manihq.docmind.designsystem.component.StatusTone
import com.manihq.docmind.designsystem.theme.DocColors
import com.manihq.docmind.designsystem.theme.Spacing
import com.manihq.docmind.domain.model.Difficulty
import com.manihq.docmind.domain.model.FlashcardStatus
import com.manihq.docmind.domain.model.SummarySections
import com.manihq.docmind.domain.model.SummaryType
import com.manihq.docmind.domain.util.DocError
import com.manihq.docmind.feature.common.ConsentDialog
import com.manihq.docmind.feature.common.relativeTime
import org.koin.androidx.compose.koinViewModel

@Composable
private fun StudyScaffold(title: String, viewModel: StudyBaseViewModel, onBack: () -> Unit, content: LazyListScope.() -> Unit) {
    val name by viewModel.documentName.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val provider by viewModel.provider.collectAsStateWithLifecycle()
    if (error is DocError.ConsentRequired) ConsentDialog(provider, onAllow = viewModel::grantConsentAndRetry, onDismiss = viewModel::dismissError)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title)
                        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            content()
            val e = error
            if (e != null && e !is DocError.ConsentRequired) item { ErrorView(e.message, onRetry = viewModel::dismissError) }
        }
    }
}

@Composable
private fun GeneratingCard(label: String, onCancel: () -> Unit) {
    DocCard(Modifier.fillMaxWidth()) {
        DocLoading(Modifier.fillMaxWidth(), label)
        DocButton("Cancel", onClick = onCancel, style = DocButtonStyle.Text, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun Notice(viewModel: StudyBaseViewModel) {
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    notice?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DifficultyAndCount(counts: List<Int>, count: Int, onCount: (Int) -> Unit, difficulty: Difficulty, onDifficulty: (Difficulty) -> Unit) {
    Text("Difficulty", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Difficulty.entries.forEach { d -> FilterChip(selected = d == difficulty, onClick = { onDifficulty(d) }, label = { Text(d.label) }) }
    }
    Text("Number of items", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        counts.forEach { c -> FilterChip(selected = c == count, onClick = { onCount(c) }, label = { Text("$c") }) }
    }
}

// region Summary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SummaryScreen(onBack: () -> Unit, viewModel: SummaryViewModel = koinViewModel()) {
    val type by viewModel.selectedType.collectAsStateWithLifecycle()
    val summary by viewModel.summary.collectAsStateWithLifecycle()
    val generating by viewModel.generating.collectAsStateWithLifecycle()
    StudyScaffold("Summary", viewModel, onBack) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SummaryType.entries.forEach { t -> FilterChip(selected = t == type, onClick = { viewModel.select(t) }, label = { Text(t.label) }) }
            }
        }
        when {
            generating -> item { GeneratingCard("Summarizing the document…", viewModel::cancel) }
            summary == null -> item {
                EmptyState(
                    Icons.Outlined.Summarize, "No ${type.label.lowercase()} yet", "Generate it from the document's extracted text.",
                    action = { DocButton("Generate", onClick = viewModel::generate, icon = Icons.Outlined.AutoAwesome) },
                )
            }
            else -> {
                val (meta, sections) = summary!!
                item { Notice(viewModel) }
                summarySections(sections)
                item {
                    Text("${meta.providerLabel} · ${relativeTime(meta.createdAt)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    DocButton("Regenerate", onClick = viewModel::generate, style = DocButtonStyle.Outlined, icon = Icons.Outlined.AutoAwesome)
                }
            }
        }
    }
}

private fun LazyListScope.summarySections(s: SummarySections) {
    item { DocCard(Modifier.fillMaxWidth()) { SelectionContainer { Text(s.shortSummary, style = MaterialTheme.typography.bodyLarge) } } }
    if (s.keyPoints.isNotEmpty()) item { BulletCard("Key points", s.keyPoints) }
    if (s.definitions.isNotEmpty()) item {
        DocCard(Modifier.fillMaxWidth()) {
            SectionHeading("Definitions")
            s.definitions.forEach { d ->
                Text(d.term, style = MaterialTheme.typography.titleSmall)
                Text(d.meaning, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
            }
        }
    }
    if (s.actionItems.isNotEmpty()) item { BulletCard("Action items", s.actionItems) }
    if (s.chapters.isNotEmpty()) item {
        DocCard(Modifier.fillMaxWidth()) {
            SectionHeading("Sections")
            s.chapters.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (c.pages.isNotBlank()) StatusChip("p. ${c.pages}", StatusTone.Neutral)
                }
                Text(c.summary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
            }
        }
    }
}

@Composable
private fun ColumnScope.SectionHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun BulletCard(title: String, items: List<String>) {
    DocCard(Modifier.fillMaxWidth()) {
        SectionHeading(title)
        items.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp)) }
    }
}

// endregion

// region Flashcards

@Composable
fun FlashcardsScreen(onBack: () -> Unit, viewModel: FlashcardsViewModel = koinViewModel()) {
    val cards by viewModel.cards.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val generating by viewModel.generating.collectAsStateWithLifecycle()
    var count by rememberSaveable { mutableIntStateOf(10) }
    var difficulty by rememberSaveable { mutableStateOf(Difficulty.MEDIUM) }
    var configuring by rememberSaveable { mutableStateOf(false) }

    StudyScaffold("Flashcards", viewModel, onBack) {
        val list = cards
        when {
            generating -> item { GeneratingCard("Creating flashcards…", viewModel::cancel) }
            list == null -> item { DocLoading(Modifier.fillMaxWidth()) }
            list.isEmpty() || configuring -> item {
                DocCard(Modifier.fillMaxWidth()) {
                    if (list.isEmpty()) {
                        Icon(Icons.Outlined.Style, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(8.dp))
                        Text("Create flashcards from this document", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(12.dp))
                    }
                    DifficultyAndCount(listOf(5, 10, 20), count, { count = it }, difficulty, { difficulty = it })
                    Spacer(Modifier.height(12.dp))
                    DocButton(if (list.isEmpty()) "Generate flashcards" else "Replace flashcards", onClick = { configuring = false; viewModel.generate(count, difficulty) }, icon = Icons.Outlined.AutoAwesome, modifier = Modifier.fillMaxWidth())
                }
            }
            else -> {
                val index = session.index.coerceIn(0, list.lastIndex)
                val card = list[index]
                item { Notice(viewModel) }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Card ${index + 1} of ${list.size}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        Text("${list.count { it.status == FlashcardStatus.KNOWN }} known · ${list.count { it.status == FlashcardStatus.REVIEW }} to review", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(6.dp))
                    DocProgress((index + 1f) / list.size)
                }
                item {
                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp).clickable(role = Role.Button, onClickLabel = if (session.revealed) "Show question" else "Show answer") { viewModel.flip() },
                    ) {
                        AnimatedContent(targetState = session.revealed, label = "flip") { revealed ->
                            Column(Modifier.fillMaxWidth().heightIn(min = 240.dp).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(if (revealed) "Answer" else "Question", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.height(12.dp))
                                Text(if (revealed) card.answer else card.question, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    listOfNotNull(card.difficulty.label, card.sourcePage?.let { "Page $it" }, if (!revealed) "Tap to reveal" else null).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DocButton("Review again", onClick = { viewModel.mark(card, FlashcardStatus.REVIEW) }, style = DocButtonStyle.Outlined, modifier = Modifier.weight(1f))
                        DocButton("I knew it", onClick = { viewModel.mark(card, FlashcardStatus.KNOWN) }, icon = Icons.Outlined.CheckCircle, modifier = Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DocButton("Previous", onClick = viewModel::previous, style = DocButtonStyle.Text, enabled = index > 0, modifier = Modifier.weight(1f))
                        DocButton("Restart", onClick = viewModel::restart, style = DocButtonStyle.Text, modifier = Modifier.weight(1f))
                        DocButton("New set", onClick = { configuring = true }, style = DocButtonStyle.Text, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

// endregion

// region Quiz

@Composable
fun QuizScreen(onBack: () -> Unit, viewModel: QuizViewModel = koinViewModel()) {
    val session by viewModel.session.collectAsStateWithLifecycle()
    val past by viewModel.pastQuizzes.collectAsStateWithLifecycle()
    val generating by viewModel.generating.collectAsStateWithLifecycle()
    var count by rememberSaveable { mutableIntStateOf(5) }
    var difficulty by rememberSaveable { mutableStateOf(Difficulty.MEDIUM) }

    StudyScaffold("Quiz", viewModel, onBack) {
        val quiz = session.quiz
        when {
            generating -> item { GeneratingCard("Writing questions…", viewModel::cancel) }
            quiz == null -> {
                item {
                    DocCard(Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Quiz, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(8.dp))
                        Text("Test yourself on this document", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(12.dp))
                        DifficultyAndCount(listOf(5, 10, 15), count, { count = it }, difficulty, { difficulty = it })
                        Spacer(Modifier.height(12.dp))
                        DocButton("Generate quiz", onClick = { viewModel.generate(count, difficulty) }, icon = Icons.Outlined.AutoAwesome, modifier = Modifier.fillMaxWidth())
                    }
                }
                if (past.isNotEmpty()) {
                    item { SectionTitle("Previous quizzes") }
                    items(past, key = { it.id }) { q ->
                        DocCard(Modifier.fillMaxWidth(), onClick = { viewModel.open(q.id) }) {
                            Text(q.title, style = MaterialTheme.typography.titleSmall)
                            Text("${q.difficulty.label} · ${relativeTime(q.createdAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            session.finished -> item {
                val result = session.result!!
                DocCard(Modifier.fillMaxWidth()) {
                    Text("Your score", style = MaterialTheme.typography.titleMedium)
                    Text("${result.correct} / ${result.total} (${result.percent}%)", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    quiz.questions.forEachIndexed { i, q ->
                        val right = session.answers[q.id] == q.correctIndex
                        Text("${i + 1}. ${q.question}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            (if (right) "Correct: " else "Answer: ") + q.options[q.correctIndex] + (q.sourcePage?.let { " (page $it)" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (right) DocColors.Success else MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DocButton("Retake", onClick = viewModel::retake, style = DocButtonStyle.Outlined, modifier = Modifier.weight(1f))
                        DocButton("New quiz", onClick = viewModel::close, modifier = Modifier.weight(1f))
                    }
                }
            }
            else -> {
                val q = quiz.questions[session.index]
                val chosen = session.answers[q.id]
                item { Notice(viewModel) }
                item {
                    Text("Question ${session.index + 1} of ${quiz.questions.size}", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    DocProgress((session.index + 1f) / quiz.questions.size)
                }
                item { Text(q.question, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() }) }
                items(q.options.indices.toList(), key = { "${q.id}-$it" }) { i ->
                    val color = when {
                        chosen == null -> MaterialTheme.colorScheme.outlineVariant
                        i == q.correctIndex -> DocColors.Success
                        i == chosen -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.outlineVariant
                    }
                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth().clickable(enabled = chosen == null, role = Role.RadioButton) { viewModel.answer(i) },
                        border = BorderStroke(if (chosen != null && (i == q.correctIndex || i == chosen)) 2.dp else 1.dp, color),
                    ) {
                        Box(Modifier.padding(16.dp)) { Text("${'A' + i}. ${q.options[i]}", style = MaterialTheme.typography.bodyLarge) }
                    }
                }
                if (chosen != null) {
                    item {
                        DocCard(Modifier.fillMaxWidth()) {
                            Text(if (chosen == q.correctIndex) "Correct" else "Not quite", style = MaterialTheme.typography.titleSmall, color = if (chosen == q.correctIndex) DocColors.Success else MaterialTheme.colorScheme.error)
                            if (q.explanation.isNotBlank()) Text(q.explanation, style = MaterialTheme.typography.bodyMedium)
                            q.sourcePage?.let { Text("Source: page $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    item { DocButton(if (session.index + 1 == quiz.questions.size) "See results" else "Next question", onClick = viewModel::next, modifier = Modifier.fillMaxWidth()) }
                }
            }
        }
    }
}

// endregion
