package com.manihq.docmind.di

import com.manihq.docmind.MainViewModel
import com.manihq.docmind.feature.onboarding.OnboardingViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val appModule = module {
    viewModelOf(::MainViewModel)
    viewModelOf(::OnboardingViewModel)
}
