package com.cashflow.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowLoadingIndicator
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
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
        modifier = modifier.semantics {
            contentDescription = "$spokenPrefix$formatted"
        },
    )
}

@Composable
fun CashFlowLoadingView(
    message: String = "Securing local data...",
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(CashFlowTheme.spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CashFlowLoadingIndicator()
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.lg))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
            .padding(CashFlowTheme.spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(44.dp),
        )
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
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
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.lg))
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
            .padding(CashFlowTheme.spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(44.dp),
        )
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.lg))
            CashFlowTonalButton(text = "Retry", onClick = onRetry)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeatureShellScreen(
    title: String,
    subtitle: String,
    badgeLabel: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onLockVault: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit = {},
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text(text = title, style = MaterialTheme.typography.headlineMedium)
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
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                horizontal = CashFlowTheme.spacing.screenHorizontal,
                vertical = CashFlowTheme.spacing.md,
            ),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            item(key = "header_card") {
                CashFlowCard {
                    CashFlowStatusBadge(
                        label = badgeLabel,
                        containerColor = CashFlowTheme.semanticColors.securityVerifiedContainer,
                        contentColor = CashFlowTheme.semanticColors.securityVerified,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            content()
        }
    }
}
