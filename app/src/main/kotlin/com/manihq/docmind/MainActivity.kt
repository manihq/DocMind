package com.manihq.docmind

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.manihq.docmind.designsystem.theme.DocMindTheme
import com.manihq.docmind.designsystem.theme.ThemePreference
import com.manihq.docmind.domain.model.AppSettings
import com.manihq.docmind.domain.model.ThemeMode
import com.manihq.docmind.domain.repository.SettingsRepository
import com.manihq.docmind.navigation.DocMindNavHost
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.koin.androidx.viewmodel.ext.android.viewModel

/** Activity-level state: settings drive the theme and the start destination. Null while loading. */
class MainViewModel(settingsRepository: SettingsRepository) : ViewModel() {
    val settings: StateFlow<AppSettings?> = settingsRepository.settings
        .map<AppSettings, AppSettings?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

class MainActivity : ComponentActivity() {
    private val mainViewModel: MainViewModel by viewModel()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Keep the system splash until preferences are loaded, so the right first screen is shown.
        splash.setKeepOnScreenCondition { mainViewModel.settings.value == null }
        enableEdgeToEdge()
        setContent {
            val settings by mainViewModel.settings.collectAsStateWithLifecycle()
            val loaded = settings ?: return@setContent
            DocMindTheme(loaded.themeMode.toPreference()) {
                DocMindNavHost(onboardingCompleted = loaded.onboardingCompleted)
            }
        }
    }
}

private fun ThemeMode.toPreference() = when (this) {
    ThemeMode.SYSTEM -> ThemePreference.SYSTEM
    ThemeMode.LIGHT -> ThemePreference.LIGHT
    ThemeMode.DARK -> ThemePreference.DARK
}
