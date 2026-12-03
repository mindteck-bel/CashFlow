package com.cashflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.repository.RoomAccountMaintenanceStore
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomCustomAccountTypeRepository
import com.cashflow.core.database.repository.RoomBalanceSnapshotRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomIgnoredAccountReferenceRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.finance.FinancialSummaryCalculator
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.model.TransactionType
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.time.WallClock
import com.cashflow.feature.accounts.domain.AccountInput
import com.cashflow.feature.accounts.domain.AccountManagementUseCase
import com.cashflow.feature.transactions.domain.ManualTransactionInput
import com.cashflow.feature.transactions.domain.TransactionManagementUseCase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3LedgerIntegrationTest {

    private lateinit var db: CashFlowDatabase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var customTypeRepo: RoomCustomAccountTypeRepository
    private lateinit var merchantRepo: RoomMerchantRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var clarificationRepo: RoomClarificationRepository
    private lateinit var snapshotRepo: RoomBalanceSnapshotRepository
    private lateinit var accountUseCase: AccountManagementUseCase
    private lateinit var txnUseCase: TransactionManagementUseCase

    private val now = 1_780_000_000_000L
    private val clock = object : WallClock {
        override fun nowEpochMs(): Long = now
    }

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DatabaseSeeder(clock).seedIfNeeded(db, now)

        accountRepo = RoomAccountRepository { db }
        customTypeRepo = RoomCustomAccountTypeRepository { db }
        merchantRepo = RoomMerchantRepository { db }
        txnRepo = RoomTransactionRepository { db }
        clarificationRepo = RoomClarificationRepository { db }
        snapshotRepo = RoomBalanceSnapshotRepository { db }
        accountUseCase = AccountManagementUseCase(
            accountRepository = accountRepo,
            transactionRepository = txnRepo,
            balanceSnapshotRepository = snapshotRepo,
            accountMaintenanceStore = RoomAccountMaintenanceStore { db },
            ignoredAccountReferenceRepository = RoomIgnoredAccountReferenceRepository { db },
            clarificationRepository = clarificationRepo,
            wallClock = clock,
        )
        txnUseCase = TransactionManagementUseCase(
            transactionRepository = txnRepo,
            accountRepository = accountRepo,
            customAccountTypeRepository = customTypeRepo,
            merchantRepository = merchantRepo,
            clarificationRepository = clarificationRepo,
            merchantLearningEngine = MerchantLearningEngine(merchantRepo, clock),
            wallClock = clock,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun manualTwoLeggedTransfer_creditCardRepayment_andSplitLoanEmi_reconcileAssetsLiabilitiesAndNetWorth() = runTest {
        val hdfc = (accountUseCase.createAccount(
            AccountInput("HDFC Bank", AccountType.BANK, "HDFC Bank", "4821", openingBalanceInput = "200000.00"),
        ) as AppResult.Success).value
        val sbi = (accountUseCase.createAccount(
            AccountInput("SBI Savings", AccountType.SAVINGS, "SBI", "9012", openingBalanceInput = "50000.00"),
        ) as AppResult.Success).value
        val card = (accountUseCase.createAccount(
            AccountInput(
                name = "HDFC Regalia",
                accountType = AccountType.CREDIT_CARD,
                institutionName = "HDFC Bank",
                maskedNumberInput = "7788",
                openingBalanceInput = "0.00",
                creditLimitInput = "300000.00",
                trackCardPurchasesIndividually = true,
            ),
        ) as AppResult.Success).value
        val loan = Account(
            id = "acc_car_loan",
            name = "HDFC Car Loan",
            accountType = AccountType.LOAN,
            institutionName = "HDFC Bank",
            maskedNumber = "3344",
            openingBalanceMinor = 50_000_000L, // ₹5,00,000 existing principal
            calculatedBalanceMinor = -50_000_000L,
            loanOriginalPrincipalMinor = 50_000_000L,
            loanInterestRateBps = 925,
            loanEmiAmountMinor = 1_500_000L,
            loanEmiDay = 5,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        accountRepo.upsert(loan)

        // 1) Manual two-legged Internal Transfer: ₹25,000 HDFC -> SBI
        val transfer = (txnUseCase.createManualTransaction(
            ManualTransactionInput(
                amountInput = "25000.00",
                accountId = hdfc.id,
                counterpartyAccountId = sbi.id,
                transactionType = TransactionType.INTERNAL_TRANSFER,
                direction = TransactionDirection.DEBIT,
                localDate = "01/12/2026",
                categoryId = DatabaseSeeder.CAT_INTERNAL_TRANSFER,
                merchantOrRecipient = "Self Transfer",
                description = "Savings top-up",
                referenceNumber = null,
            ),
        ) as AppResult.Success).value
        assertThat(transfer.linkedTransactionId).isNotNull()
        assertThat(accountRepo.getById(hdfc.id)!!.calculatedBalanceMinor).isEqualTo(17_500_000L) // ₹1,75,000
        assertThat(accountRepo.getById(sbi.id)!!.calculatedBalanceMinor).isEqualTo(7_500_000L) // ₹75,000

        // 2) Manual Credit Card Purchase ₹10,000 + Manual Two-Legged CC Repayment ₹6,000 from HDFC -> Card
        txnUseCase.createManualTransaction(
            ManualTransactionInput(
                amountInput = "10000.00",
                accountId = card.id,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                localDate = "02/12/2026",
                categoryId = DatabaseSeeder.CAT_SHOPPING,
                merchantOrRecipient = "Croma",
                description = "Headphones",
                referenceNumber = null,
            ),
        )
        val ccPay = (txnUseCase.createManualTransaction(
            ManualTransactionInput(
                amountInput = "6000.00",
                accountId = hdfc.id,
                counterpartyAccountId = card.id,
                transactionType = TransactionType.CREDIT_CARD_PAYMENT,
                direction = TransactionDirection.DEBIT,
                localDate = "03/12/2026",
                categoryId = DatabaseSeeder.CAT_CC_SETTLEMENT,
                merchantOrRecipient = "HDFC Regalia Bill",
                description = null,
                referenceNumber = null,
            ),
        ) as AppResult.Success).value
        assertThat(ccPay.linkedTransactionId).isNotNull()

        val updatedCard = accountRepo.getById(card.id)!!
        assertThat(updatedCard.creditCardOutstandingMinor).isEqualTo(400_000L) // ₹4,000 outstanding
        assertThat(updatedCard.calculatedBalanceMinor).isEqualTo(-400_000L)
        assertThat(updatedCard.availableCreditLimitMinor).isEqualTo(29_600_000L) // ₹2,96,000 available limit

        // 3) Manual Two-Legged Loan EMI ₹15,000 (₹11,000 principal + ₹4,000 interest) from HDFC -> Car Loan
        val emi = (txnUseCase.createManualTransaction(
            ManualTransactionInput(
                amountInput = "15000.00",
                accountId = hdfc.id,
                counterpartyAccountId = loan.id,
                transactionType = TransactionType.LOAN_REPAYMENT,
                direction = TransactionDirection.DEBIT,
                localDate = "05/12/2026",
                categoryId = DatabaseSeeder.CAT_LOAN_INTEREST,
                merchantOrRecipient = "HDFC Car Loan EMI",
                description = "Dec EMI",
                referenceNumber = null,
                principalInput = "11000.00",
                interestInput = "4000.00",
            ),
        ) as AppResult.Success).value
        assertThat(emi.linkedTransactionId).isNotNull()

        // Verify balances:
        // HDFC: ₹2,00,000 - ₹25,000 - ₹6,000 - ₹15,000 = ₹1,54,000
        // SBI: ₹50,000 + ₹25,000 = ₹75,000
        // Total Assets = ₹2,29,000
        // CC Liability = ₹4,000; Loan Liability = ₹5,00,000 - ₹11,000 = ₹4,89,000; Total Liabilities = ₹4,93,000
        // Net Worth = ₹2,29,000 - ₹4,93,000 = -₹2,64,000 (started at ₹2,50,000 - ₹5,00,000 = -₹2,50,000; delta = -₹14,000 == ₹10k Croma + ₹4k interest!)
        val accounts = accountRepo.getAll()
        val allTxns = txnRepo.observeTransactions(TransactionQueryFilter()).first()
        val recs = AccountBalanceReconciler.reconcileAll(accounts, allTxns).associateBy { it.accountId }
        val portfolio = AccountManagementUseCase.summarizePortfolio(accounts, allTxns, recs)

        assertThat(portfolio.totalAssets.amountMinor).isEqualTo(22_900_000L) // ₹2,29,000
        assertThat(portfolio.totalLiabilities.amountMinor).isEqualTo(49_300_000L) // ₹4,93,000
        assertThat(portfolio.netWorth.amountMinor).isEqualTo(-26_400_000L) // -₹2,64,000
        assertThat(portfolio.netCalculatedBalance.amountMinor).isEqualTo(-26_400_000L)
        // Available credit limit is tracked SEPARATELY (₹2,96,000) and NEVER added to totalAssets or netWorth!
        assertThat(portfolio.totalAvailableCreditLimit.amountMinor).isEqualTo(29_600_000L)

        // P&L Summary: ONLY ₹10,000 Croma + ₹4,000 loan interest = ₹14,000 net expenses!
        val summary = FinancialSummaryCalculator.summarize(allTxns, CurrencyCode.INR, accounts.associateBy { it.id })
        assertThat(summary.grossIncome.amountMinor).isEqualTo(0L)
        assertThat(summary.netExpenses.amountMinor).isEqualTo(1_400_000L)
        assertThat(summary.loanPrincipalRepaymentOutflow.amountMinor).isEqualTo(1_100_000L)

        // 4) Deleting the manual EMI deletes its auto-mirrored counterparty leg and restores BOTH HDFC & Loan balances!
        assertThat(txnUseCase.deleteTransaction(emi.id)).isTrue()
        assertThat(txnRepo.getById(emi.linkedTransactionId!!)).isNull()
        assertThat(accountRepo.getById(hdfc.id)!!.calculatedBalanceMinor).isEqualTo(16_900_000L) // ₹1,69,000
        assertThat(accountRepo.getById(loan.id)!!.calculatedBalanceMinor).isEqualTo(-50_000_000L) // restored to -₹5,00,000
    }
}
