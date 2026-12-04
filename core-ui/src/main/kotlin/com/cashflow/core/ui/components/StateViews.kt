package com.cashflow.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.core.designsystem.components.CashFlowBrandLogo
import com.cashflow.core.designsystem.components.CashFlowLoadingIndicator
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowMotion
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.designsystem.theme.withTabularNumerals
import com.cashflow.core.money.CurrencyFormatter
import com.cashflow.core.money.Money

enum class MoneySentiment { NEUTRAL, INCOME, EXPENSE }

@Composable
fun MoneyText(
    money: Money,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    sentiment: MoneySentiment = MoneySentiment.NEUTRAL,
    showPositiveSign: Boolean = sentiment == MoneySentiment.INCOME,
    colorOverride: Color? = null,
    textAlign: TextAlign? = null,
    allowEllipsis: Boolean = false,
) {
    val semantics = CashFlowTheme.semanticColors
    val resolvedColor = colorOverride ?: when (sentiment) {
        MoneySentiment.INCOME -> semantics.income
        MoneySentiment.EXPENSE -> semantics.expense
        MoneySentiment.NEUTRAL -> MaterialTheme.colorScheme.onSurface
    }
    val formatted = CurrencyFormatter.format(money, showPositiveSign = showPositiveSign)
    val spokenPrefix = when (sentiment) {
        MoneySentiment.INCOME -> "Credit "
        MoneySentiment.EXPENSE -> "Debit "
        MoneySentiment.NEUTRAL -> ""
    }

    Text(
        text = formatted,
        style = style.withTabularNumerals(),
        color = resolvedColor,
        textAlign = textAlign,
        maxLines = 1,
        softWrap = false,
        overflow = if (allowEllipsis) TextOverflow.Ellipsis else TextOverflow.Visible,
        modifier = modifier.semantics {
            contentDescription = "$spokenPrefix$formatted"
        },
    )
}

/**
 * Preformatted currency / numeric string with the same single-line + tnum policy
 * as [MoneyText]. Use when the value is already formatted (KPI captions, legends).
 */
@Composable
fun MoneyText(
    formatted: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    color: Color = MaterialTheme.colorScheme.onSurface,
    textAlign: TextAlign? = TextAlign.End,
    allowEllipsis: Boolean = true,
    contentDescription: String? = formatted,
) {
    Text(
        text = formatted,
        style = style.withTabularNumerals(),
        color = color,
        textAlign = textAlign,
        maxLines = 1,
        softWrap = false,
        overflow = if (allowEllipsis) TextOverflow.Ellipsis else TextOverflow.Visible,
        modifier = modifier.semantics {
            this.contentDescription = contentDescription ?: formatted
        },
    )
}

@Composable
fun CashFlowLoadingView(
    message: String = "Preparing your CashFlow ledger...",
    modifier: Modifier = Modifier,
    subtitle: String? = "Offline · Private & Protected",
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(CashFlowTheme.spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CashFlowBrandLogo(size = 84.dp, animated = true)
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
        Text(
            text = "CashFlow",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
        CashFlowLoadingIndicator()
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = CashFlowTheme.semanticColors.securityVerified,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun CashFlowEmptyView(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.Inbox,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(CashFlowTheme.spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(36.dp),
        )
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
            CashFlowTonalButton(text = actionLabel, onClick = onAction)
        }
    }
}

@Composable
fun CashFlowErrorView(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(CashFlowTheme.spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(36.dp),
        )
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
            CashFlowTonalButton(text = "Retry", onClick = onRetry)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeatureShellScreen(
    title: String,
    subtitle: String? = null,
    badgeLabel: String? = null,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    loadingMessage: String = "Preparing your CashFlow ledger...",
    loadingContent: (LazyListScope.() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onLockVault: (() -> Unit)? = null,
    /**
     * Transient status / confirmation copy shown as a Material 3 Snackbar.
     * Prefer this over inline secondaryContainer banners for ephemeral feedback.
     */
    ephemeralMessage: String? = null,
    /** Invoked after the snackbar is presented so callers can clear ViewModel state. */
    onEphemeralMessageShown: (() -> Unit)? = null,
    /** When true, snackbar uses error container colors. */
    ephemeralIsError: Boolean = false,
    topBarActions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit = {},
) {
    // Keep toolbar Back and system/gesture back aligned for feature screens.
    BackHandler(enabled = onBack != null) {
        onBack?.invoke()
    }
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(ephemeralMessage, ephemeralIsError) {
        val message = ephemeralMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short,
            )
            onEphemeralMessageShown?.invoke()
        }
    }
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.navigationBars,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = if (ephemeralIsError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.inverseSurface
                    },
                    contentColor = if (ephemeralIsError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.inverseOnSurface
                    },
                )
            }
        },
        floatingActionButton = if (isLoading || floatingActionButton == null) ({}) else floatingActionButton,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    }
                },
                actions = {
                    topBarActions()
                    if (onLockVault != null) {
                        IconButton(onClick = onLockVault) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Lock vault",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { innerPadding ->
        val bottomPadding = if (!isLoading && floatingActionButton != null) {
            96.dp
        } else {
            CashFlowTheme.spacing.md
        }
        val effectsSpec = CashFlowMotion.themeEffectsSpec<Float>()
        val spatialSpec = CashFlowMotion.themeSpatialSpec<Float>()
        AnimatedContent(
            targetState = isLoading,
            transitionSpec = {
                (fadeIn(effectsSpec) + scaleIn(spatialSpec, initialScale = 0.98f))
                    .togetherWith(fadeOut(effectsSpec))
            },
            label = "feature_shell_loading_transition",
        ) { loading ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .then(
                        if (loading) {
                            Modifier.semantics { contentDescription = loadingMessage }
                        } else {
                            Modifier
                        },
                    ),
                contentPadding = PaddingValues(
                    start = CashFlowTheme.spacing.screenHorizontal,
                    top = CashFlowTheme.spacing.md,
                    end = CashFlowTheme.spacing.screenHorizontal,
                    bottom = bottomPadding,
                ),
                verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
                userScrollEnabled = !loading,
            ) {
                if (loading) {
                    if (loadingContent != null) {
                        loadingContent()
                    } else {
                        defaultScreenSkeleton()
                    }
                } else {
                    content()
                }
            }
        }
    }
}
