package com.manihq.docmind.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.manihq.docmind.feature.onboarding.OnboardingScreen
import com.manihq.docmind.feature.onboarding.SplashScreen
import com.manihq.docmind.feature.shell.ShellScreen

@Composable
fun DocMindNavHost(onboardingCompleted: Boolean, navController: NavHostController = rememberNavController()) {
    val entry by navController.currentBackStackEntryAsState()
    val destination = entry?.destination
    val showBar = TopLevelDestination.entries.any { destination.isOn(it) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            AnimatedVisibility(showBar, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { tab ->
                        val selected = destination.isOn(tab)
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navController.navigateToTab(tab) },
                            icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = SplashRoute,
            modifier = Modifier.padding(padding),
            enterTransition = { fadeIn() },
            exitTransition = { fadeOut() },
        ) {
            composable<SplashRoute> {
                SplashScreen(onFinished = {
                    navController.navigate(if (onboardingCompleted) HomeRoute else OnboardingRoute) {
                        popUpTo<SplashRoute> { inclusive = true }
                    }
                })
            }
            composable<OnboardingRoute> {
                OnboardingScreen(onFinished = { navController.navigate(HomeRoute) { popUpTo<OnboardingRoute> { inclusive = true } } })
            }
            composable<HomeRoute> { ShellScreen(TopLevelDestination.HOME) }
            composable<LibraryRoute> { ShellScreen(TopLevelDestination.LIBRARY) }
            composable<SearchRoute> { ShellScreen(TopLevelDestination.SEARCH) }
            composable<SettingsRoute> { ShellScreen(TopLevelDestination.SETTINGS) }
        }
    }
}

private fun NavDestination?.isOn(tab: TopLevelDestination) = this?.hierarchy?.any { it.hasRoute(tab.route::class) } == true

fun NavHostController.navigateToTab(tab: TopLevelDestination) {
    navigate(tab.route) {
        popUpTo<HomeRoute> { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
