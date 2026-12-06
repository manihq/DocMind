package com.manihq.docmind.feature.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manihq.docmind.R
import com.manihq.docmind.designsystem.component.DocButton
import com.manihq.docmind.designsystem.component.DocTextField
import com.manihq.docmind.designsystem.theme.DocColors
import com.manihq.docmind.domain.AppInfo
import com.manihq.docmind.domain.repository.SettingsRepository
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/** Animated launch screen shown after the system splash (which waits for preferences). */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val scale = remember { Animatable(0.7f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { alpha.animateTo(1f, tween(500)) }
        scale.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        onFinished()
    }
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(DocColors.Indigo, DocColors.IndigoDeep))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.alpha(alpha.value).scale(scale.value)) {
            Icon(painterResource(R.drawable.ic_docmind_mark), contentDescription = null, tint = Color.Unspecified, modifier = Modifier.size(132.dp))
            Text(AppInfo.NAME, style = MaterialTheme.typography.displaySmall, color = Color.White, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(6.dp))
            Text(AppInfo.TAGLINE, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), textAlign = TextAlign.Center)
        }
    }
}

class OnboardingViewModel(private val settings: SettingsRepository) : ViewModel() {
    fun complete(name: String, onDone: () -> Unit) {
        viewModelScope.launch {
            settings.completeOnboarding(name.ifBlank { "there" })
            onDone()
        }
    }
}

private data class Page(val icon: ImageVector, val title: String, val body: String)

private val pages = listOf(
    Page(Icons.Outlined.UploadFile, "Upload your documents", "Import PDFs, scans, photos and text files. Text is extracted on your device, including OCR for scanned pages."),
    Page(Icons.Outlined.AutoAwesome, "Understand documents with AI", "Get summaries, key points, flashcards and quizzes generated from the content of your documents."),
    Page(Icons.Outlined.QuestionAnswer, "Ask questions and discover insights", "Chat with your documents. Every answer is grounded in retrieved passages and links back to the source page."),
)

@Composable
fun OnboardingScreen(onFinished: () -> Unit, viewModel: OnboardingViewModel = koinViewModel()) {
    val pagerState = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    val last = pagerState.currentPage == pages.lastIndex

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
            if (!last) TextButton(onClick = { scope.launch { pagerState.animateScrollToPage(pages.lastIndex) } }) { Text("Skip") }
        }
        HorizontalPager(pagerState, Modifier.weight(1f)) { index ->
            val page = pages[index]
            Column(Modifier.fillMaxSize().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(
                    Modifier.size(168.dp).background(Brush.linearGradient(listOf(DocColors.Indigo, DocColors.IndigoLight)), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(page.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(76.dp)) }
                Spacer(Modifier.height(40.dp))
                Text(page.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(12.dp))
                Text(page.body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                if (index == pages.lastIndex) {
                    Spacer(Modifier.height(28.dp))
                    DocTextField(name, { name = it.take(40) }, label = "Your first name (optional)")
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(pages.size) { i ->
                    val selected = i == pagerState.currentPage
                    Box(Modifier.height(8.dp).width(if (selected) 24.dp else 8.dp).background(
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape,
                    ))
                }
            }
            DocButton(
                text = if (last) "Get Started" else "Next",
                onClick = { if (last) viewModel.complete(name, onFinished) else scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) } },
            )
        }
    }
}
