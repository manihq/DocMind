package com.manihq.docmind

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.manihq.docmind.data.system.PrivacyManager
import com.manihq.docmind.domain.ingestion.ProcessingScheduler
import com.manihq.docmind.domain.model.AiProviderType
import com.manihq.docmind.domain.model.DocumentStatus
import com.manihq.docmind.domain.model.ThemeMode
import com.manihq.docmind.domain.repository.DocumentImporter
import com.manihq.docmind.domain.repository.DocumentRepository
import com.manihq.docmind.domain.repository.SettingsRepository
import com.manihq.docmind.domain.util.Outcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File

/**
 * End-to-end tour with the offline demo provider: imports sample documents, waits for real background processing,
 * then asks a question, generates study material, searches and opens settings. Saves README screenshots.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTour {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val koin get() = GlobalContext.get()
    private val outDir by lazy { File(context.getExternalFilesDir(null), "screenshots").apply { mkdirs() } }

    @Before
    fun seed() = runBlocking {
        val settings = koin.get<SettingsRepository>()
        koin.get<PrivacyManager>().deleteAllData()
        settings.completeOnboarding("Mani")
        settings.setAiProvider(AiProviderType.MOCK)
        settings.setThemeMode(ThemeMode.LIGHT)

        val importer = koin.get<DocumentImporter>()
        val scheduler = koin.get<ProcessingScheduler>()
        for (asset in listOf("team-handbook.txt", "photosynthesis-notes.txt")) {
            val file = File(context.cacheDir, asset)
            InstrumentationRegistry.getInstrumentation().context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
            val result = importer.import(Uri.fromFile(file).toString())
            check(result is Outcome.Success) { "Import failed: $result" }
            scheduler.enqueue(result.value.document.id)
        }
        val documents = koin.get<DocumentRepository>()
        withTimeout(120_000) {
            while (documents.observeDocuments().first().any { it.status != DocumentStatus.READY }) {
                check(documents.observeDocuments().first().none { it.status == DocumentStatus.FAILED }) { "Processing failed" }
                delay(500)
            }
        }
    }

    @Test
    fun tour() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitFor(hasText("Hi, Mani"), 20_000)
            shot("01-home")

            compose.click(hasText("Library") and hasClickAction())
            compose.waitFor(hasText("team-handbook", substring = true))
            shot("02-library")

            compose.click(hasText("team-handbook", substring = true) and hasClickAction())
            compose.waitFor(hasText("Ask questions"))
            shot("03-document")

            compose.click(hasText("Ask questions"))
            compose.waitFor(hasSetTextAction())
            compose.onNode(hasSetTextAction()).performTextInput("How many days of annual leave do employees get?")
            compose.click(hasContentDescription("Send"))
            compose.waitFor(hasText("Sources"), 30_000)
            Thread.sleep(800)
            shot("04-chat")
            back()

            compose.click(hasText("Summary") and hasClickAction())
            compose.click(hasText("Generate") and hasClickAction())
            compose.waitFor(hasText("Key points"), 30_000)
            shot("05-summary")
            back()

            compose.click(hasText("Flashcards") and hasClickAction())
            compose.click(hasText("Generate flashcards"))
            compose.waitFor(hasText("Card 1 of", substring = true), 30_000)
            shot("06-flashcards")
            back()

            compose.click(hasText("Quiz") and hasClickAction())
            compose.click(hasText("Generate quiz"))
            compose.waitFor(hasText("Question 1 of", substring = true), 30_000)
            compose.click(hasText("A. ", substring = true) and hasClickAction())
            compose.waitFor(hasText("Next question"))
            shot("07-quiz")
            back()
            back()

            compose.click(hasText("Search") and hasClickAction())
            compose.waitFor(hasSetTextAction())
            compose.onNode(hasSetTextAction()).performTextInput("unused leave days")
            compose.waitFor(hasText("p. ", substring = true), 15_000)
            shot("08-search")

            compose.click(hasText("Settings") and hasClickAction())
            compose.waitFor(hasText("AI provider"))
            shot("09-settings")
        }
    }

    private fun back() {
        InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        compose.waitForIdle()
        Thread.sleep(400)
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(600)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

private fun ComposeTestRule.waitFor(matcher: SemanticsMatcher, timeoutMillis: Long = 10_000) {
    waitUntil(timeoutMillis) { onAllNodes(matcher, useUnmergedTree = false).fetchSemanticsNodes().isNotEmpty() }
}

private fun ComposeTestRule.click(matcher: SemanticsMatcher) {
    waitFor(matcher)
    onAllNodes(matcher)[0].performClick()
}
