package com.cashflow.feature.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.error.AppResult
import com.cashflow.core.model.AccountGroup
import com.cashflow.core.model.AssetLiabilityKind
import com.cashflow.core.model.CustomAccountType
import com.cashflow.core.repository.CustomAccountTypeRepository
import com.cashflow.core.ui.components.CashFlowCompactSelectField
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import com.cashflow.feature.accounts.domain.CustomAccountTypeInput
import com.cashflow.feature.accounts.domain.CustomAccountTypeManagementUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CustomAccountTypesUiState(
    val activeTypes: List<CustomAccountType> = emptyList(),
    val archivedTypes: List<CustomAccountType> = emptyList(),
    val statusMessage: String? = null,
)

@HiltViewModel
class CustomAccountTypesViewModel @Inject constructor(
    repository: CustomAccountTypeRepository,
    private val useCase: CustomAccountTypeManagementUseCase,
) : ViewModel() {
    private val messageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<CustomAccountTypesUiState> = combine(
        repository.observeAll(),
        messageFlow,
    ) { all, msg ->
        CustomAccountTypesUiState(
            activeTypes = all.filterNot { it.isArchived },
            archivedTypes = all.filter { it.isArchived },
            statusMessage = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CustomAccountTypesUiState(),
    )

    fun create(input: CustomAccountTypeInput) {
        viewModelScope.launch {
            when (val res = useCase.create(input)) {
                is AppResult.Success -> messageFlow.value = "Added “${res.value.name}”"
                is AppResult.Failure -> messageFlow.value = res.error.message
            }
        }
    }

    fun rename(id: String, name: String) {
        viewModelScope.launch {
            when (val res = useCase.rename(id, name)) {
                is AppResult.Success -> messageFlow.value = "Renamed to “${res.value.name}”"
                is AppResult.Failure -> messageFlow.value = res.error.message
            }
        }
    }

    fun archive(id: String) {
        viewModelScope.launch {
            when (val res = useCase.archive(id)) {
                is AppResult.Success -> messageFlow.value = "Type archived (history kept)"
                is AppResult.Failure -> messageFlow.value = res.error.message
            }
        }
    }

    fun restore(id: String) {
        viewModelScope.launch {
            when (val res = useCase.restore(id)) {
                is AppResult.Success -> messageFlow.value = "Type restored"
                is AppResult.Failure -> messageFlow.value = res.error.message
            }
        }
    }

    fun setPaymentSourceEligible(id: String, eligible: Boolean) {
        viewModelScope.launch {
            when (val res = useCase.setPaymentSourceEligible(id, eligible)) {
                is AppResult.Success -> {
                    messageFlow.value = if (eligible) {
                        "“${res.value.name}” can be used for expenses"
                    } else {
                        "“${res.value.name}” hidden from expense payment sources"
                    }
                }
                is AppResult.Failure -> messageFlow.value = res.error.message
            }
        }
    }
}

fun NavGraphBuilder.customAccountTypesNavGraph(onBack: () -> Unit) {
    composable<CashFlowRoute.CustomAccountTypes> {
        CustomAccountTypesScreen(onBack = onBack)
    }
}

@Composable
fun CustomAccountTypesScreen(
    onBack: () -> Unit,
    viewModel: CustomAccountTypesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var nameInput by remember { mutableStateOf("") }
    var groupInput by remember { mutableStateOf(AccountGroup.CUSTOM) }
    var kindInput by remember { mutableStateOf(AssetLiabilityKind.ASSET) }
    var paymentEligibleInput by remember { mutableStateOf(false) }
    var colorInput by remember { mutableStateOf("teal") }

    FeatureShellScreen(
        title = "Custom account types",
        onBack = onBack,
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.padding(CashFlowTheme.spacing.md),
                    verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                ) {
                    Text("New type", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "System types stay separate. Archiving keeps linked accounts and history.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CashFlowCompactSelectField(
                        label = "Group",
                        selected = groupInput,
                        options = AccountGroup.entries,
                        optionLabel = { it.displayLabel() },
                        onSelected = { groupInput = it },
                    )
                    CashFlowCompactSelectField(
                        label = "Asset or liability",
                        selected = kindInput,
                        options = AssetLiabilityKind.entries,
                        optionLabel = {
                            when (it) {
                                AssetLiabilityKind.ASSET -> "Asset"
                                AssetLiabilityKind.LIABILITY -> "Liability"
                            }
                        },
                        onSelected = { kindInput = it },
                    )
                    CashFlowCompactSelectField(
                        label = "Colour",
                        selected = colorInput,
                        options = listOf("teal", "charcoal", "slate", "olive", "sand"),
                        optionLabel = { it.replaceFirstChar { c -> c.uppercase() } },
                        onSelected = { colorInput = it },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Use for expenses", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Only when this type can pay for purchases (wallet-like). Off by default.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = paymentEligibleInput,
                            onCheckedChange = { paymentEligibleInput = it },
                        )
                    }
                    Button(
                        onClick = {
                            viewModel.create(
                                CustomAccountTypeInput(
                                    name = nameInput,
                                    accountGroup = groupInput,
                                    assetLiabilityKind = kindInput,
                                    isPaymentSourceEligible = paymentEligibleInput,
                                    colorToken = colorInput,
                                ),
                            )
                            nameInput = ""
                            paymentEligibleInput = false
                        },
                        enabled = nameInput.trim().length >= 2,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Add type")
                    }
                    state.statusMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        if (state.activeTypes.isEmpty() && state.archivedTypes.isEmpty()) {
            item {
                CashFlowEmptyView(
                    title = "No custom types yet",
                    subtitle = "Add a type when the built-in list does not fit your accounts.",
                )
            }
        }

        if (state.activeTypes.isNotEmpty()) {
            item {
                Text("Active", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            items(state.activeTypes, key = { it.id }) { type ->
                CustomTypeRow(
                    type = type,
                    onArchive = { viewModel.archive(type.id) },
                    onRename = { viewModel.rename(type.id, it) },
                    onPaymentEligibleChange = { eligible ->
                        viewModel.setPaymentSourceEligible(type.id, eligible)
                    },
                )
            }
        }

        if (state.archivedTypes.isNotEmpty()) {
            item {
                Text("Archived", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            items(state.archivedTypes, key = { "arch_${it.id}" }) { type ->
                CustomTypeRow(
                    type = type,
                    onArchive = null,
                    onRestore = { viewModel.restore(type.id) },
                    onRename = null,
                )
            }
        }
    }
}

@Composable
private fun CustomTypeRow(
    type: CustomAccountType,
    onArchive: (() -> Unit)?,
    onRename: ((String) -> Unit)?,
    onRestore: (() -> Unit)? = null,
    onPaymentEligibleChange: ((Boolean) -> Unit)? = null,
) {
    var editing by remember(type.id) { mutableStateOf(false) }
    var renameInput by remember(type.id, type.name) { mutableStateOf(type.name) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(CashFlowTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(type.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        buildString {
                            append(type.accountGroup.displayLabel())
                            append(" • ")
                            append(
                                when (type.assetLiabilityKind) {
                                    AssetLiabilityKind.ASSET -> "Asset"
                                    AssetLiabilityKind.LIABILITY -> "Liability"
                                },
                            )
                            append(
                                if (type.isPaymentSourceEligible) {
                                    " • Expense payment source"
                                } else {
                                    " • Not for expenses"
                                },
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row {
                    if (onRename != null) {
                        TextButton(onClick = { editing = !editing }) {
                            Text(if (editing) "Cancel" else "Rename")
                        }
                    }
                    if (onArchive != null) {
                        OutlinedButton(onClick = onArchive) { Text("Archive") }
                    }
                    if (onRestore != null) {
                        Button(onClick = onRestore) { Text("Restore") }
                    }
                }
            }
            if (onPaymentEligibleChange != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Use for expenses", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = type.isPaymentSourceEligible,
                        onCheckedChange = onPaymentEligibleChange,
                    )
                }
            }
            if (editing && onRename != null) {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("New name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        onRename(renameInput)
                        editing = false
                    },
                    enabled = renameInput.trim().length >= 2,
                ) {
                    Text("Save name")
                }
            }
        }
    }
}

private fun AccountGroup.displayLabel(): String = when (this) {
    AccountGroup.BANKING -> "Bank & cash"
    AccountGroup.CREDIT_AND_LIABILITIES -> "Credit cards & loans"
    AccountGroup.RETIREMENT_AND_GOVERNMENT -> "Retirement"
    AccountGroup.INVESTMENTS -> "Investments"
    AccountGroup.EVERYDAY_MONEY -> "Cash / wallet"
    AccountGroup.CUSTOM -> "Custom"
}
