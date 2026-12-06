package com.manihq.docmind.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Construction
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.manihq.docmind.designsystem.component.EmptyState
import com.manihq.docmind.navigation.TopLevelDestination

/** Phase 1 app shell only: each tab is replaced by its real feature screen in later phases. */
@Composable
fun ShellScreen(tab: TopLevelDestination) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(Icons.Outlined.Construction, tab.label, "This screen is implemented in a later development phase.")
    }
}
