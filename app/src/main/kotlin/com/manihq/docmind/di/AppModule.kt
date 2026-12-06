package com.manihq.docmind.di

import com.manihq.docmind.BuildConfig
import com.manihq.docmind.MainViewModel
import com.manihq.docmind.data.network.AiConfig
import com.manihq.docmind.feature.chat.ChatViewModel
import com.manihq.docmind.feature.details.DocumentDetailViewModel
import com.manihq.docmind.feature.home.HomeViewModel
import com.manihq.docmind.feature.library.LibraryViewModel
import com.manihq.docmind.feature.onboarding.OnboardingViewModel
import com.manihq.docmind.feature.history.HistoryViewModel
import com.manihq.docmind.feature.search.SearchViewModel
import com.manihq.docmind.feature.settings.SettingsViewModel
import com.manihq.docmind.feature.study.FlashcardsViewModel
import com.manihq.docmind.feature.study.QuizViewModel
import com.manihq.docmind.feature.study.SummaryViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val appModule = module {
    single { AiConfig(backendUrl = BuildConfig.AI_BACKEND_URL, geminiDevApiKey = BuildConfig.GEMINI_DEV_API_KEY) }
    viewModelOf(::MainViewModel)
    viewModelOf(::OnboardingViewModel)
    viewModelOf(::HomeViewModel)
    viewModelOf(::LibraryViewModel)
    viewModelOf(::DocumentDetailViewModel)
    viewModelOf(::ChatViewModel)
    viewModelOf(::SearchViewModel)
    viewModelOf(::SummaryViewModel)
    viewModelOf(::FlashcardsViewModel)
    viewModelOf(::QuizViewModel)
    viewModelOf(::SettingsViewModel)
    viewModelOf(::HistoryViewModel)
}
