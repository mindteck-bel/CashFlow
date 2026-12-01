package com.cashflow.feature.authentication

import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.cashflow.core.ui.navigation.CashFlowRoute

/**
 * Self-contained onboarding navigation flow sharing a single [OnboardingViewModel]
 * across Welcome -> Security Setup -> PIN Creation -> Biometric Config -> Recovery Key Setup
 * -> Notification Access Setup.
 */
@Composable
fun OnboardingFlowHost(
    onOnboardingCompleted: () -> Unit,
    onboardingViewModel: OnboardingViewModel = hiltViewModel(),
) {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = CashFlowRoute.Welcome,
    ) {
        authenticationNavGraph(
            onboardingViewModel = onboardingViewModel,
            onBack = { navController.popBackStack() },
            onNavigate = { route -> navController.navigate(route) },
            onOnboardingCompleted = onOnboardingCompleted,
        )
    }
}

fun NavGraphBuilder.authenticationNavGraph(
    onboardingViewModel: OnboardingViewModel? = null,
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    onOnboardingCompleted: () -> Unit = {},
) {
    composable<CashFlowRoute.Welcome> {
        val vm = onboardingViewModel ?: hiltViewModel()
        WelcomeOnboardingScreen(
            viewModel = vm,
            onContinue = { onNavigate(CashFlowRoute.SecuritySetup) },
        )
    }
    composable<CashFlowRoute.SecuritySetup> {
        SecuritySetupScreen(
            onBack = onBack,
            onContinue = { onNavigate(CashFlowRoute.PinCreation) },
        )
    }
    composable<CashFlowRoute.PinCreation> {
        val vm = onboardingViewModel ?: hiltViewModel()
        PinCreationScreen(
            viewModel = vm,
            onBack = onBack,
            onVaultCreated = { onNavigate(CashFlowRoute.BiometricConfig) },
        )
    }
    composable<CashFlowRoute.BiometricConfig> {
        val vm = onboardingViewModel ?: hiltViewModel()
        BiometricConfigScreen(
            viewModel = vm,
            onContinue = { onNavigate(CashFlowRoute.RecoveryKeySetup) },
        )
    }
    composable<CashFlowRoute.RecoveryKeySetup> {
        val vm = onboardingViewModel ?: hiltViewModel()
        RecoveryKeySetupScreen(
            viewModel = vm,
            onCompleted = { onNavigate(CashFlowRoute.NotificationAccessSetup) },
        )
    }
    composable<CashFlowRoute.NotificationAccessSetup> {
        NotificationAccessSetupScreen(
            onFinished = onOnboardingCompleted,
        )
    }
}
