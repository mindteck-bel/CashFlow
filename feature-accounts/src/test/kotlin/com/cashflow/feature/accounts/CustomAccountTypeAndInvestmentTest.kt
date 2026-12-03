package com.cashflow.feature.accounts

import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.FinancialSummaryCalculator
import com.cashflow.core.finance.PortfolioOverviewCalculator
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountGroup
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.AccountsListGroup
import com.cashflow.core.model.AssetLiabilityKind
import com.cashflow.core.model.CustomAccountType
import com.cashflow.core.model.InstrumentKind
import com.cashflow.core.model.InvestmentHolding
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.repository.CustomAccountTypeRepository
import com.cashflow.core.time.WallClock
import com.cashflow.feature.accounts.domain.CustomAccountTypeInput
import com.cashflow.feature.accounts.domain.CustomAccountTypeManagementUseCase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Test

class CustomAccountTypeAndInvestmentTest {

    private class FakeClock(private var now: Long = 1_700_000_000_000L) : WallClock {
        override fun nowEpochMs(): Long = now
        fun advance(byMs: Long) {
            now += byMs
        }
    }

    private class InMemoryCustomTypeRepo : CustomAccountTypeRepository {
        private val items = MutableStateFlow<List<CustomAccountType>>(emptyList())

        override fun observeActive(): Flow<List<CustomAccountType>> =
            items.map { list -> list.filterNot { it.isArchived } }

        override fun observeAll(): Flow<List<CustomAccountType>> = items

        override suspend fun getAll(): List<CustomAccountType> = items.value

        override suspend fun getById(id: String): CustomAccountType? = items.value.find { it.id == id }

        override suspend fun findByName(name: String): CustomAccountType? =
            items.value.find { it.name.equals(name, ignoreCase = true) }

        override suspend fun upsert(type: CustomAccountType) {
            val without = items.value.filterNot { it.id == type.id }
            items.value = without + type
        }

        override suspend fun setArchived(id: String, archived: Boolean, updatedAtEpochMs: Long) {
            items.value = items.value.map {
                if (it.id == id) it.copy(isArchived = archived, updatedAtEpochMs = updatedAtEpochMs) else it
            }
        }
    }

    @Test
    fun custom_type_create_rejects_duplicates_and_archive_preserves_record() = runTest {
        val repo = InMemoryCustomTypeRepo()
        val useCase = CustomAccountTypeManagementUseCase(repo, FakeClock())

        val created = useCase.create(
            CustomAccountTypeInput(
                name = "Chit Fund",
                accountGroup = AccountGroup.INVESTMENTS,
                assetLiabilityKind = AssetLiabilityKind.ASSET,
            ),
        )
        assertThat(created).isInstanceOf(AppResult.Success::class.java)
        val type = (created as AppResult.Success).value

        val duplicate = useCase.create(CustomAccountTypeInput(name = "chit fund"))
        assertThat(duplicate).isInstanceOf(AppResult.Failure::class.java)

        val archived = useCase.archive(type.id)
        assertThat(archived).isInstanceOf(AppResult.Success::class.java)
        assertThat(repo.getById(type.id)?.isArchived).isTrue()
        assertThat(repo.getAll()).hasSize(1)
    }

    @Test
    fun portfolio_grouping_uses_account_group_helpers() {
        assertThat(AccountType.NPS.groupTitleLike()).isEqualTo("Retirement")
        assertThat(AccountType.MUTUAL_FUND.groupTitleLike()).isEqualTo("Investments")
        assertThat(AccountType.MUTUAL_FUND.accountGroup).isEqualTo(AccountGroup.INVESTMENTS)
        assertThat(AccountType.FIXED_DEPOSIT.accountGroup).isEqualTo(AccountGroup.BANKING)
        assertThat(AccountType.MEAL_BENEFIT.groupTitleLike()).isEqualTo("Meal & Benefit Cards")
        assertThat(AccountType.CASH.groupTitleLike()).isEqualTo("Bank & Cash")
        assertThat(AccountType.CREDIT_CARD.groupTitleLike()).isEqualTo("Credit Cards")
        assertThat(AccountType.LOAN.groupTitleLike()).isEqualTo("Loans")

        val overview = PortfolioOverviewCalculator.summarize(
            accounts = listOf(
                Account(
                    id = "a1",
                    name = "Cash",
                    accountType = AccountType.CASH,
                    openingBalanceMinor = 1_000_00L,
                    calculatedBalanceMinor = 1_000_00L,
                    createdAtEpochMs = 1L,
                    updatedAtEpochMs = 1L,
                    ownershipStatus = AccountOwnershipStatus.CONFIRMED,
                ),
            ),
            transactions = emptyList(),
            holdings = listOf(
                InvestmentHolding(
                    id = "h1",
                    accountId = "mf1",
                    instrumentKind = InstrumentKind.MUTUAL_FUND_SCHEME,
                    displayName = "Fund",
                    costBasisMinor = 2_000_00L,
                    createdAtEpochMs = 1L,
                    updatedAtEpochMs = 1L,
                ),
            ),
        )
        assertThat(overview.investmentValue.amount.amountMinor).isEqualTo(2_000_00L)
        assertThat(overview.bankAndCashBalances.amount.amountMinor).isEqualTo(1_000_00L)
        assertThat(FinancialSummaryCalculator.summarize(emptyList(), CurrencyCode.INR).grossExpenses.amountMinor)
            .isEqualTo(0L)
    }
}

private fun AccountType.groupTitleLike(): String = when (accountsListGroup) {
    AccountsListGroup.BANK_AND_CASH -> "Bank & Cash"
    AccountsListGroup.MEAL_AND_BENEFIT -> "Meal & Benefit Cards"
    AccountsListGroup.INVESTMENTS -> "Investments"
    AccountsListGroup.RETIREMENT -> "Retirement"
    AccountsListGroup.CREDIT_CARDS -> "Credit Cards"
    AccountsListGroup.LOANS -> "Loans"
}
