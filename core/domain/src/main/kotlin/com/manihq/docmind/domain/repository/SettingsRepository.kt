package com.manihq.docmind.domain.repository

import com.manihq.docmind.domain.model.AiProviderType
import com.manihq.docmind.domain.model.AppSettings
import com.manihq.docmind.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun completeOnboarding(name: String)
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setAiProvider(provider: AiProviderType)
    suspend fun setRemoteAiConsent(granted: Boolean)
    suspend fun setUserName(name: String)
}
