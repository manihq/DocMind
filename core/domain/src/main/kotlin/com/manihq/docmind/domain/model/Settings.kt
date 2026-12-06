package com.manihq.docmind.domain.model

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Which AI implementation the app uses. See docs/AI_BACKEND.md for how each is configured. */
enum class AiProviderType(val label: String, val requiresNetwork: Boolean) {
    /** Deterministic offline provider for demos and tests. Clearly labelled in the UI; not a real model. */
    MOCK("Offline demo (mock AI)", requiresNetwork = false),
    /** Production path: the app talks to your backend, which holds the Gemini key. */
    BACKEND("DocMind backend (Gemini)", requiresNetwork = true),
    /** Debug builds only: direct Gemini calls with a developer key from local.properties. */
    GEMINI_DEV("Gemini direct (debug only)", requiresNetwork = true),
}

data class AppSettings(
    val onboardingCompleted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val aiProvider: AiProviderType = AiProviderType.MOCK,
    /** The user has acknowledged that document excerpts are sent to the remote AI provider. */
    val remoteAiConsent: Boolean = false,
    val userName: String = "",
)
