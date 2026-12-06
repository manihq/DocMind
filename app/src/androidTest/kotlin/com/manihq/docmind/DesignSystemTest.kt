package com.manihq.docmind

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manihq.docmind.designsystem.component.CitationCard
import com.manihq.docmind.designsystem.component.DocumentListItem
import com.manihq.docmind.designsystem.component.EmptyState
import com.manihq.docmind.designsystem.component.FileKind
import com.manihq.docmind.designsystem.component.MarkdownText
import com.manihq.docmind.designsystem.component.StatusTone
import com.manihq.docmind.designsystem.theme.DocMindTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DesignSystemTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun citationCardIsClickable() {
        var clicked = false
        compose.setContent { DocMindTheme { CitationCard(1, "Handbook", "Page 3", "Employees receive 25 days of leave.", onClick = { clicked = true }) } }
        compose.onNodeWithText("Handbook", substring = true).assertIsDisplayed().performClick()
        assertTrue(clicked)
    }

    @Test
    fun markdownRendersHeadingsAndBullets() {
        compose.setContent { DocMindTheme { MarkdownText("## Leave\n- **25 days** per year [1]\n- Carry over 5 days") } }
        compose.onNodeWithText("Leave").assertIsDisplayed()
        compose.onNodeWithText("25 days per year [1]", substring = true).assertIsDisplayed()
    }

    @Test
    fun documentItemFavoriteHasAccessibleLabel() {
        var toggles = 0
        compose.setContent {
            DocMindTheme {
                DocumentListItem("Handbook", "TXT · 2 KB", FileKind.Text, "Ready", StatusTone.Success, isFavorite = false, onClick = {}, onToggleFavorite = { toggles++ })
            }
        }
        compose.onNodeWithContentDescription("Add Handbook to favorites").performClick()
        assertEquals(1, toggles)
    }

    @Test
    fun emptyStateShowsAction() {
        compose.setContent { DocMindTheme { EmptyState(Icons.Outlined.FolderOpen, "No documents yet", "Import one", action = { Text("Import documents") }) } }
        compose.onNodeWithText("No documents yet").assertIsDisplayed()
        compose.onNodeWithText("Import documents").assertIsDisplayed()
    }
}
