package com.manihq.docmind.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.manihq.docmind.domain.model.AiProviderType
import com.manihq.docmind.domain.model.AppSettings
import com.manihq.docmind.domain.model.ThemeMode
import com.manihq.docmind.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "docmind_settings")

class DataStoreSettingsRepository(private val store: DataStore<Preferences>) : SettingsRepository {

    constructor(context: Context) : this(context.dataStore)

    override val settings: Flow<AppSettings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            AppSettings(
                onboardingCompleted = prefs[ONBOARDED] ?: false,
                themeMode = ThemeMode.entries.firstOrNull { it.name == prefs[THEME] } ?: ThemeMode.SYSTEM,
                aiProvider = AiProviderType.entries.firstOrNull { it.name == prefs[PROVIDER] } ?: AiProviderType.MOCK,
                remoteAiConsent = prefs[CONSENT] ?: false,
                userName = prefs[NAME].orEmpty(),
            )
        }

    override suspend fun completeOnboarding(name: String) {
        store.edit {
            it[ONBOARDED] = true
            it[NAME] = name.trim().take(40)
        }
    }

    override suspend fun setThemeMode(mode: ThemeMode) { store.edit { it[THEME] = mode.name } }
    /** Consent is given per provider, so switching providers asks again before anything is sent. */
    override suspend fun setAiProvider(provider: AiProviderType) {
        store.edit {
            if (it[PROVIDER] != provider.name) it[CONSENT] = false
            it[PROVIDER] = provider.name
        }
    }

    override suspend fun setUserName(name: String) { store.edit { it[NAME] = name.trim().take(40) } }
    override suspend fun setRemoteAiConsent(granted: Boolean) { store.edit { it[CONSENT] = granted } }

    private companion object {
        val ONBOARDED = booleanPreferencesKey("onboarding_completed")
        val THEME = stringPreferencesKey("theme_mode")
        val PROVIDER = stringPreferencesKey("ai_provider")
        val CONSENT = booleanPreferencesKey("remote_ai_consent")
        val NAME = stringPreferencesKey("user_name")
    }
}
