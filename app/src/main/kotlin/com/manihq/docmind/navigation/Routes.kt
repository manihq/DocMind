package com.manihq.docmind.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable

@Serializable data object SplashRoute
@Serializable data object OnboardingRoute
@Serializable data object HomeRoute
@Serializable data object LibraryRoute
@Serializable data object SearchRoute
@Serializable data object SettingsRoute
@Serializable data object HistoryRoute
/** [page] > 0 scrolls to that page (used by citations). */
@Serializable data class DocumentRoute(val id: String, val page: Int = 0)
/** [documentId] null = ask across all ready documents; [conversationId] null = new conversation. */
/** Summary, flashcards or quiz for one document; [tool] is a [StudyTool] name. */
@Serializable data class StudyRoute(val documentId: String, val tool: String)

enum class StudyTool(val label: String) { SUMMARY("Summary"), FLASHCARDS("Flashcards"), QUIZ("Quiz") }

@Serializable data class ChatRoute(val documentId: String? = null, val conversationId: String? = null)

enum class TopLevelDestination(val label: String, val selectedIcon: ImageVector, val icon: ImageVector, val route: Any) {
    HOME("Home", Icons.Filled.Home, Icons.Outlined.Home, HomeRoute),
    LIBRARY("Library", Icons.Filled.Folder, Icons.Outlined.Folder, LibraryRoute),
    SEARCH("Search", Icons.Filled.Search, Icons.Outlined.Search, SearchRoute),
    SETTINGS("Settings", Icons.Filled.Settings, Icons.Outlined.Settings, SettingsRoute),
}
