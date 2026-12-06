package com.manihq.docmind.di

import com.manihq.docmind.BuildConfig
import com.manihq.docmind.MainViewModel
import com.manihq.docmind.data.network.AiConfig
import com.manihq.docmind.feature.onboarding.OnboardingViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val appModule = module {
    single { AiConfig(backendUrl = BuildConfig.AI_BACKEND_URL, geminiDevApiKey = BuildConfig.GEMINI_DEV_API_KEY) }
    viewModelOf(::MainViewModel)
    viewModelOf(::OnboardingViewModel)
}
