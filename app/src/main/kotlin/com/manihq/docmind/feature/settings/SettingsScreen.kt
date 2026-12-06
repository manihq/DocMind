package com.manihq.docmind.feature.settings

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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.manihq.docmind.BuildConfig
import com.manihq.docmind.data.network.AiConfig
import com.manihq.docmind.data.system.ConnectivityObserver
import com.manihq.docmind.data.system.PrivacyManager
import com.manihq.docmind.designsystem.component.ConfirmDialog
import com.manihq.docmind.designsystem.component.DocButton
import com.manihq.docmind.designsystem.component.DocButtonStyle
import com.manihq.docmind.designsystem.component.DocCard
import com.manihq.docmind.designsystem.component.StatusChip
import com.manihq.docmind.designsystem.component.StatusTone
import com.manihq.docmind.designsystem.theme.Spacing
import com.manihq.docmind.domain.AppInfo
import com.manihq.docmind.domain.model.AiProviderType
import com.manihq.docmind.domain.model.AppSettings
import com.manihq.docmind.domain.model.ThemeMode
import com.manihq.docmind.domain.repository.SettingsRepository
import com.manihq.docmind.domain.util.Outcome
import com.manihq.docmind.feature.common.formatBytes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val privacy: PrivacyManager,
    private val config: AiConfig,
    connectivity: ConnectivityObserver,
) : ViewModel() {
    val state: StateFlow<AppSettings> = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings(onboardingCompleted = true))
    val online: StateFlow<Boolean> = connectivity.isOnline.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    private val _storage = MutableStateFlow(0L)
    val storage: StateFlow<Long> = _storage.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Providers offered in this build. Direct Gemini access exists only in debug builds. */
    val providers: List<AiProviderType> = AiProviderType.entries.filter { it != AiProviderType.GEMINI_DEV || BuildConfig.DEBUG }

    fun isConfigured(provider: AiProviderType) = when (provider) {
        AiProviderType.MOCK -> true
        AiProviderType.BACKEND -> config.backendUrl.isNotBlank()
        AiProviderType.GEMINI_DEV -> config.geminiDevApiKey.isNotBlank()
    }

    init { refreshStorage() }

    fun refreshStorage() = viewModelScope.launch { _storage.value = privacy.storageBytes() }
    fun setTheme(mode: ThemeMode) = viewModelScope.launch { settings.setThemeMode(mode) }
    fun setProvider(provider: AiProviderType) = viewModelScope.launch { settings.setAiProvider(provider) }
    fun setConsent(granted: Boolean) = viewModelScope.launch { settings.setRemoteAiConsent(granted) }

    fun clearChats() = viewModelScope.launch {
        privacy.clearChatHistory()
        _message.value = "Chat history deleted."
        refreshStorage()
    }

    fun deleteAll() = viewModelScope.launch {
        _message.value = when (val r = privacy.deleteAllData()) {
            is Outcome.Success -> "All documents and generated data were deleted from this device."
            is Outcome.Failure -> r.error.message
        }
        refreshStorage()
    }

    fun messageShown() { _message.value = null }
}

@Composable
fun SettingsScreen(onOpenHistory: () -> Unit, viewModel: SettingsViewModel = koinViewModel()) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val online by viewModel.online.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmClearChats by remember { mutableStateOf(false) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); viewModel.messageShown() } }

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }) }, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = Spacing.md, end = Spacing.md, bottom = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item {
                Section("Appearance") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { i, mode ->
                            SegmentedButton(
                                selected = settings.themeMode == mode,
                                onClick = { viewModel.setTheme(mode) },
                                shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                                label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                            )
                        }
                    }
                }
            }
            item {
                Section("AI provider") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (online) Icons.Outlined.Wifi else Icons.Outlined.WifiOff, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text(if (online) "Online" else "Offline: remote AI is unavailable. Library, search and the offline demo still work.", style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.selectableGroup()) {
                        viewModel.providers.forEach { provider ->
                            val configured = viewModel.isConfigured(provider)
                            Row(
                                Modifier.fillMaxWidth().selectable(selected = settings.aiProvider == provider, role = Role.RadioButton, onClick = { viewModel.setProvider(provider) }).padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = settings.aiProvider == provider, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(provider.label, style = MaterialTheme.typography.bodyLarge)
                                    Text(provider.description(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (!configured) StatusChip("Not configured", StatusTone.Error)
                            }
                        }
                    }
                    if (settings.aiProvider.requiresNetwork) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth().toggleable(value = settings.remoteAiConsent, role = Role.Switch, onValueChange = viewModel::setConsent),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Allow sending excerpts", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "Questions and the most relevant excerpts are sent to ${settings.aiProvider.label}. Original files are never uploaded.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = settings.remoteAiConsent, onCheckedChange = null)
                        }
                    }
                }
            }
            item {
                Section("Privacy and storage") {
                    Text("Stored on this device: ${formatBytes(storage)}", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Documents, extracted text, embeddings, chats and study material are kept in app-private storage and excluded from backups. " +
                            "On-device embeddings are always used for indexing; nothing leaves the device unless you enable a remote provider above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    DocButton("Conversation history", onClick = onOpenHistory, style = DocButtonStyle.Tonal, icon = Icons.Outlined.History, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    DocButton("Clear chat history", onClick = { confirmClearChats = true }, style = DocButtonStyle.Outlined, icon = Icons.AutoMirrored.Outlined.Chat, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    DocButton("Delete all data", onClick = { confirmDeleteAll = true }, style = DocButtonStyle.Outlined, icon = Icons.Outlined.DeleteForever, modifier = Modifier.fillMaxWidth())
                }
            }
            item {
                Section("About") {
                    Text("${AppInfo.NAME} ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge)
                    Text(AppInfo.TAGLINE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "AI answers can be wrong. DocMind cites the pages it used so you can check them; similarity scores rank passages but do not prove an answer is correct.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (confirmClearChats) ConfirmDialog("Clear chat history?", "All conversations will be deleted. Documents are kept.", "Clear", onConfirm = { confirmClearChats = false; viewModel.clearChats() }, onDismiss = { confirmClearChats = false }, destructive = true)
    if (confirmDeleteAll) ConfirmDialog("Delete all data?", "Every document, extracted text, index, chat, summary, flashcard and quiz will be permanently deleted from this device.", "Delete everything", onConfirm = { confirmDeleteAll = false; viewModel.deleteAll() }, onDismiss = { confirmDeleteAll = false }, destructive = true)
}

private fun AiProviderType.description() = when (this) {
    AiProviderType.MOCK -> "Works offline. Builds extractive answers from retrieved passages; not a real language model."
    AiProviderType.BACKEND -> "Production setup: your DocMind backend holds the Gemini key. See docs/AI_BACKEND.md."
    AiProviderType.GEMINI_DEV -> "Debug builds only, using a personal key from local.properties."
}

@Composable
private fun Section(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    DocCard(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        content()
    }
}
