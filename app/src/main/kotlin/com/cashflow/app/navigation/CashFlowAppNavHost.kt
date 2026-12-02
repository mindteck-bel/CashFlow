package com.cashflow.app.navigation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.cashflow.app.BuildConfig
import com.cashflow.core.designsystem.theme.CashFlowMotion
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.hardening.ValidatedAppIntent
import com.cashflow.core.ui.navigation.CashFlowRoute
import com.cashflow.core.ui.navigation.TopLevelTab
import com.cashflow.feature.accounts.accountsNavGraph
import com.cashflow.feature.accounts.customAccountTypesNavGraph
import com.cashflow.feature.authentication.OnboardingFlowHost
import com.cashflow.feature.authentication.ReauthenticationDialog
import com.cashflow.feature.authentication.VaultLockScreen
import com.cashflow.feature.authentication.authenticationNavGraph
import com.cashflow.feature.backup.backupNavGraph
import com.cashflow.feature.clarification.clarificationNavGraph
import com.cashflow.feature.dashboard.dashboardNavGraph
import com.cashflow.feature.insights.insightsNavGraph
import com.cashflow.feature.settings.settingsNavGraph
import com.cashflow.feature.sms.smsNavGraph
import com.cashflow.feature.subscriptions.subscriptionsNavGraph
import com.cashflow.feature.transactions.transactionsNavGraph

@Composable
fun CashFlowRootApp(
    sessionState: VaultSessionState,
    pendingDeepLink: ValidatedAppIntent.SafeInternalRoute? = null,
    onConsumeDeepLink: () -> Unit = {},
    onLockVault: () -> Unit,
    onCancelReauth: () -> Unit = onLockVault,
) {
    var onboardingInProgress by rememberSaveable {
        mutableStateOf(sessionState is VaultSessionState.Uninitialized)
    }

    LaunchedEffect(sessionState) {
        if (sessionState is VaultSessionState.Uninitialized) {
            onboardingInProgress = true
        } else if (sessionState is VaultSessionState.Locked) {
            onboardingInProgress = false
        }
    }

    when {
        onboardingInProgress || sessionState is VaultSessionState.Uninitialized -> {
            OnboardingFlowHost(
                onOnboardingCompleted = { onboardingInProgress = false },
            )
        }
        sessionState is VaultSessionState.Locked -> {
            VaultLockScreen()
        }
        sessionState is VaultSessionState.ReauthRequired -> {
            PrivacyCurtainOverlay()
            ReauthenticationDialog(
                actionTitle = "Confirm Your Identity",
                actionDescription = sessionState.reason,
                onDismiss = onCancelReauth,
                onAuthenticated = {},
            )
        }
        sessionState is VaultSessionState.Unlocked -> {
            AuthenticatedAppShell(
                pendingDeepLink = pendingDeepLink,
                onConsumeDeepLink = onConsumeDeepLink,
                onLockVault = onLockVault,
            )
        }
    }
}

/**
 * Opaque background privacy curtain displayed when the Activity pauses or is no longer the top
 * resumed Activity, complementing `FLAG_SECURE` and `setRecentsScreenshotEnabled(false)` without
 * covering in-app modals and dialogs.
 */
@Composable
fun PrivacyCurtainOverlay(
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = "CashFlow Vault Protected",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp),
            )
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
            Text(
                text = "CashFlow Protected",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
private fun AuthenticatedAppShell(
    pendingDeepLink: ValidatedAppIntent.SafeInternalRoute?,
    onConsumeDeepLink: () -> Unit,
    onLockVault: () -> Unit,
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    LaunchedEffect(pendingDeepLink) {
        val route = pendingDeepLink ?: return@LaunchedEffect
        when (route.host) {
            "clarification" -> {
                if (route.itemId != null) {
                    navController.navigate(CashFlowRoute.SmartClarificationSheet(route.itemId!!))
                } else {
                    navController.navigate(CashFlowRoute.PendingClarifications)
                }
            }
            "transactions" -> navController.navigate(CashFlowRoute.TransactionList())
            "subscriptions" -> navController.navigate(CashFlowRoute.SubscriptionDashboard)
            "settings" -> navController.navigate(CashFlowRoute.SettingsHub)
            else -> Unit
        }
        onConsumeDeepLink()
    }

    val showBottomBar = TopLevelTab.entries.any { tab ->
        currentDestination?.hasRoute(tab.route::class) == true
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    TopLevelTab.entries.forEach { tab ->
                        val selected = currentDestination?.hasRoute(tab.route::class) == true
                        val iconScale by animateFloatAsState(
                            // Calm selection scale — expressive motion, not oversized bounce.
                            targetValue = if (selected) 1.08f else 1f,
                            animationSpec = CashFlowMotion.themeFastSpatialSpec(),
                            label = "nav_icon_scale_${tab.name}",
                        )
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = tab.icon(),
                                    contentDescription = tab.label,
                                    modifier = Modifier.graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    },
                                )
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            NavHost(
                navController = navController,
                startDestination = CashFlowRoute.HomeDashboard,
                enterTransition = {
                    slideInHorizontally(
                        animationSpec = CashFlowMotion.expressiveSpatialSpec<IntOffset>(),
                        initialOffsetX = { fullWidth -> fullWidth / 6 },
                    ) + fadeIn(animationSpec = CashFlowMotion.expressiveEffectsSpec<Float>())
                },
                exitTransition = {
                    slideOutHorizontally(
                        animationSpec = CashFlowMotion.expressiveSpatialSpec<IntOffset>(),
                        targetOffsetX = { fullWidth -> -fullWidth / 10 },
                    ) + fadeOut(animationSpec = CashFlowMotion.expressiveEffectsSpec<Float>())
                },
                popEnterTransition = {
                    slideInHorizontally(
                        animationSpec = CashFlowMotion.expressiveSpatialSpec<IntOffset>(),
                        initialOffsetX = { fullWidth -> -fullWidth / 10 },
                    ) + fadeIn(animationSpec = CashFlowMotion.expressiveEffectsSpec<Float>())
                },
                popExitTransition = {
                    slideOutHorizontally(
                        animationSpec = CashFlowMotion.expressiveSpatialSpec<IntOffset>(),
                        targetOffsetX = { fullWidth -> fullWidth / 6 },
                    ) + fadeOut(animationSpec = CashFlowMotion.expressiveEffectsSpec<Float>())
                },
            ) {
                val navigate: (CashFlowRoute) -> Unit = { route ->
                    val isTopLevel = TopLevelTab.entries.any { it.route::class == route::class }
                    if (isTopLevel) {
                        navController.navigate(route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    } else {
                        navController.navigate(route) {
                            launchSingleTop = true
                        }
                    }
                }
                val goBack: () -> Unit = {
                    if (!navController.popBackStack()) {
                        navController.navigate(CashFlowRoute.HomeDashboard) {
                            launchSingleTop = true
                        }
                    }
                }

                authenticationNavGraph(onBack = goBack, onNavigate = navigate)
                dashboardNavGraph(onNavigate = navigate, onLockVault = onLockVault)
                transactionsNavGraph(onBack = goBack, onNavigate = navigate, onLockVault = onLockVault)
                smsNavGraph(onBack = goBack)
                clarificationNavGraph(onBack = goBack, onNavigate = navigate)
                subscriptionsNavGraph(onBack = goBack, onNavigate = navigate, onLockVault = onLockVault)
                accountsNavGraph(onBack = goBack, onNavigate = navigate)
                customAccountTypesNavGraph(onBack = goBack)
                insightsNavGraph(onBack = goBack, onNavigate = navigate, onLockVault = onLockVault)
                settingsNavGraph(
                    onBack = goBack,
                    onNavigate = navigate,
                    onLockVault = onLockVault,
                    appVersionName = BuildConfig.VERSION_NAME,
                    appVersionCode = BuildConfig.VERSION_CODE,
                )
                backupNavGraph(onBack = goBack)
            }
        }
    }
}

private fun TopLevelTab.icon(): ImageVector = when (this) {
    TopLevelTab.HOME -> Icons.Rounded.Home
    TopLevelTab.TRANSACTIONS -> Icons.AutoMirrored.Rounded.ReceiptLong
    TopLevelTab.INSIGHTS -> Icons.Rounded.AutoGraph
    TopLevelTab.SUBSCRIPTIONS -> Icons.Rounded.Repeat
    TopLevelTab.SETTINGS -> Icons.Rounded.Settings
}
