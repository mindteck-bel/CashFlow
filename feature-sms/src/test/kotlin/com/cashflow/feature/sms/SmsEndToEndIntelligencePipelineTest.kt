package com.cashflow.feature.sms

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.SqlCipherDatabaseFactory
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBalanceSnapshotRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomIgnoredAccountReferenceRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.intelligence.ClarificationNotificationDispatcher
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.intelligence.TransactionClassificationEngine
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.intelligence.AccountIdentityResolver
import com.cashflow.core.model.SmsProcessingStatus
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.model.SmsSourceChannel
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.time.WallClock
import com.cashflow.feature.sms.ingestion.DefaultSmsPipelineProcessor
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmsEndToEndIntelligencePipelineTest {

    private lateinit var context: Context
    private lateinit var database: CashFlowDatabase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var merchantRepo: RoomMerchantRepository
    private lateinit var clarificationRepo: RoomClarificationRepository
    private lateinit var snapshotRepo: RoomBalanceSnapshotRepository
    private lateinit var smsRepo: RoomSmsAuditRepository
    private lateinit var learningEngine: MerchantLearningEngine
    private lateinit var processor: DefaultSmsPipelineProcessor
    private val dispatchedClarifications = mutableListOf<PendingClarification>()

    private var nowEpochMs = 1_764_556_800_000L
    private val clock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(SqlCipherDatabaseFactory(NoOpSafeLogger).hardeningCallback(isSqlCipher = false))
            .build()

        accountRepo = RoomAccountRepository { database }
        txnRepo = RoomTransactionRepository { database }
        merchantRepo = RoomMerchantRepository { database }
        clarificationRepo = RoomClarificationRepository { database }
        snapshotRepo = RoomBalanceSnapshotRepository { database }
        smsRepo = RoomSmsAuditRepository { database }
        learningEngine = MerchantLearningEngine(merchantRepo, clock)

        runBlocking {
            DatabaseSeeder(clock).seedIfNeeded(database, nowEpochMs)
            accountRepo.upsert(
                Account(
                    id = "acc_hdfc_1234",
                    name = "HDFC Bank ••••1234",
                    accountType = AccountType.SAVINGS,
                    institutionName = "HDFC Bank",
                    canonicalInstitutionKey = "hdfc_bank",
                    maskedNumber = "1234",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            accountRepo.upsert(
                Account(
                    id = "acc_sbi_9876",
                    name = "SBI ••••9876",
                    accountType = AccountType.SAVINGS,
                    institutionName = "State Bank of India",
                    canonicalInstitutionKey = "sbi",
                    maskedNumber = "9876",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
        }

        dispatchedClarifications.clear()
        val dispatcher = object : ClarificationNotificationDispatcher {
            override suspend fun onClarificationCreated(
                clarification: PendingClarification,
                transaction: com.cashflow.core.model.FinancialTransaction,
                account: Account,
            ) {
                dispatchedClarifications += clarification
            }
        }

        processor = DefaultSmsPipelineProcessor(
            parsingEngine = SmsParsingEngine(),
            smsAuditRepository = smsRepo,
            accountRepository = accountRepo,
            transactionRepository = txnRepo,
            merchantRepository = merchantRepo,
            clarificationRepository = clarificationRepo,
            balanceSnapshotRepository = snapshotRepo,
            clarificationDispatcher = dispatcher,
            wallClock = clock,
            ignoredAccountReferenceRepository = RoomIgnoredAccountReferenceRepository { database },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `seeded merchant auto-categorizes at HIGH confidence while L2 UTR merge deduplicates cross-channel alerts`() = runTest {
        // 1. Bank alert with UTR 433512345678 and aggregator-only merchant -> saved & pending clarification
        val bankSms = RawSmsInput(
            senderAddress = "VM-HDFCBK",
            body = "Sent Rs.450.00 From HDFC Bank A/C *1234 To RAZORPAY On 01/12/26 Ref 433512345678 Avl Bal Rs.50,000.00",
            receivedAtEpochMs = nowEpochMs,
            androidSmsId = 1001L,
        )
        val res1 = processor.processSms(bankSms, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        assertThat(res1.createdTransactionIds).hasSize(1)
        assertThat(res1.pendingClarificationIds).hasSize(1)
        assertThat(dispatchedClarifications).hasSize(1)

        // 2. Second alert for same UTR carrying actual merchant SWIGGY -> L2 merges instead of duplicating!
        val upiSms = RawSmsInput(
            senderAddress = "AX-HDFCBK",
            body = "Rs.450.00 debited from HDFC Bank A/c *1234 via UPI to SWIGGY swiggy@axisbank on 01/12/26. UPI Ref 433512345678.",
            receivedAtEpochMs = nowEpochMs + 15_000L,
            androidSmsId = 1002L,
        )
        val res2 = processor.processSms(upiSms, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        assertThat(res2.status).isEqualTo(SmsProcessingStatus.DUPLICATE)
        assertThat(res2.createdTransactionIds).isEmpty()
        assertThat(res2.mergedTransactionIds).hasSize(1)

        val allTxns = txnRepo.observeTransactions().first()
        assertThat(allTxns).hasSize(1)
        assertThat(allTxns.first().rawMerchantText).contains("SWIGGY")
        assertThat(allTxns.first().recipientName).isEqualTo("Swiggy")
        assertThat(allTxns.first().recipientUpiVpa).isEqualTo("swiggy@axisbank")
        assertThat(allTxns.first().categoryId).isEqualTo(TransactionClassificationEngine.CAT_FOOD_DINING)
        assertThat(allTxns.first().confidenceLevel).isEqualTo(ConfidenceLevel.HIGH)

        // 3. Direct Swiggy SMS auto-categorizes at HIGH confidence with 0 clarifications created
        val directSwiggy = RawSmsInput(
            senderAddress = "VM-HDFCBK",
            body = "Sent Rs.299.00 From HDFC Bank A/C *1234 To SWIGGY On 01/12/26 Ref 433599887766 Avl Bal Rs.49,701.00",
            receivedAtEpochMs = nowEpochMs + 300_000L,
            androidSmsId = 1003L,
        )
        val res3 = processor.processSms(directSwiggy, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        assertThat(res3.createdTransactionIds).hasSize(1)
        assertThat(res3.pendingClarificationIds).isEmpty()
        val swiggyTxn = txnRepo.getById(res3.createdTransactionIds.first())!!
        assertThat(swiggyTxn.verificationStatus).isEqualTo(VerificationStatus.AUTO_CATEGORIZED)
        assertThat(swiggyTxn.categoryId).isEqualTo(TransactionClassificationEngine.CAT_FOOD_DINING)
    }

    @Test
    fun `internal transfer pairing and credit card settlement exclude both legs from totals`() = runTest {
        // Internal transfer: HDFC *1234 DEBIT 25,000 + SBI *9876 CREDIT 25,000 within 2 minutes
        val debitSms = RawSmsInput(
            senderAddress = "VM-HDFCBK",
            body = "INR 25,000.00 debited from HDFC Bank A/c XX1234 on 01/12/26 via NEFT Ref 554433221100. Avl Bal INR 75,000.00",
            receivedAtEpochMs = nowEpochMs,
            androidSmsId = 2001L,
        )
        val creditSms = RawSmsInput(
            senderAddress = "VM-SBIINB",
            body = "Dear Customer, INR 25,000.00 credited to SBI A/c XX9876 on 01/12/26 Ref 554433221100. Avl Bal INR 1,25,000.00",
            receivedAtEpochMs = nowEpochMs + 60_000L,
            androidSmsId = 2002L,
        )
        val dRes = processor.processSms(debitSms, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        val cRes = processor.processSms(creditSms, SmsProcessingTriggerSource.REALTIME_BROADCAST)

        val dTxn = txnRepo.getById(dRes.createdTransactionIds.single())!!
        val cTxn = txnRepo.getById(cRes.createdTransactionIds.single())!!
        assertThat(dTxn.transactionType).isEqualTo(TransactionType.INTERNAL_TRANSFER)
        assertThat(cTxn.transactionType).isEqualTo(TransactionType.INTERNAL_TRANSFER)
        assertThat(dTxn.isExcludedFromTotals).isTrue()
        assertThat(cTxn.isExcludedFromTotals).isTrue()
        assertThat(dTxn.linkedTransactionId).isEqualTo(cTxn.id)
        assertThat(cTxn.linkedTransactionId).isEqualTo(dTxn.id)

        // Credit Card settlement: tracked HDFC Credit Card *7788 + Bank payment debit 14,500
        accountRepo.upsert(
            Account(
                id = "acc_hdfc_cc_7788",
                name = "HDFC Credit Card ••••7788",
                accountType = AccountType.CREDIT_CARD,
                institutionName = "HDFC Bank",
                maskedNumber = "7788",
                trackCardPurchasesIndividually = true,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        val ccBillSms = RawSmsInput(
            senderAddress = "VM-HDFCBK",
            body = "Rs.14,500.00 debited from HDFC Bank A/c XX1234 towards HDFC Bank Credit Card bill payment on 01/12/26 Ref 889900112233.",
            receivedAtEpochMs = nowEpochMs + 180_000L,
            androidSmsId = 2003L,
        )
        val ccRes = processor.processSms(ccBillSms, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        val ccTxn = txnRepo.getById(ccRes.createdTransactionIds.single())!!
        assertThat(ccTxn.transactionType).isEqualTo(TransactionType.CREDIT_CARD_PAYMENT)
        assertThat(ccTxn.isExcludedFromTotals).isTrue()
    }

    @Test
    fun `local merchant learning loop trains rule for unknown merchant and auto-categorizes future SMS while blocking aggregators`() = runTest {
        // 1. First SMS from unknown local merchant -> PENDING_CLARIFICATION
        val firstSms = RawSmsInput(
            senderAddress = "VM-HDFCBK",
            body = "Sent Rs.280.00 From HDFC Bank A/C *1234 To BLUE TOKAI On 01/12/26 Ref 770011223344",
            receivedAtEpochMs = nowEpochMs,
            androidSmsId = 3001L,
        )
        val firstRes = processor.processSms(firstSms, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        assertThat(firstRes.pendingClarificationIds).hasSize(1)
        val openQueue = clarificationRepo.observeByStatus(ClarificationStatus.OPEN).first()
        assertThat(openQueue).hasSize(1)

        // 2. User clarifies "BLUE TOKAI" -> Food & Dining + Remember locally
        val learned = learningEngine.learnFromUserCorrection(
            canonicalMerchantName = "Blue Tokai",
            rawMerchantText = "BLUE TOKAI",
            upiVpa = null,
            selectedCategoryId = TransactionClassificationEngine.CAT_FOOD_DINING,
            rememberForFuture = true,
        )
        assertThat(learned.createdRule).isNotNull()

        // 3. Second SMS from BLUE TOKAI -> HIGH confidence AUTO_CATEGORIZED + hitCount incremented!
        val secondSms = RawSmsInput(
            senderAddress = "VM-HDFCBK",
            body = "Sent Rs.310.00 From HDFC Bank A/C *1234 To BLUE TOKAI On 01/12/26 Ref 770011223399",
            receivedAtEpochMs = nowEpochMs + 3_600_000L,
            androidSmsId = 3002L,
        )
        val secondRes = processor.processSms(secondSms, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        assertThat(secondRes.pendingClarificationIds).isEmpty()
        val secondTxn = txnRepo.getById(secondRes.createdTransactionIds.single())!!
        assertThat(secondTxn.verificationStatus).isEqualTo(VerificationStatus.AUTO_CATEGORIZED)
        assertThat(secondTxn.categoryId).isEqualTo(TransactionClassificationEngine.CAT_FOOD_DINING)
        assertThat(secondTxn.confidenceLevel).isEqualTo(ConfidenceLevel.HIGH)

        val storedRule = merchantRepo.getAllRules().single()
        assertThat(storedRule.hitCount).isEqualTo(1)

        // 4. Delete learned rule cleanly
        learningEngine.deleteRule(storedRule.id)
        assertThat(merchantRepo.getAllRules()).isEmpty()
    }

    @Test
    fun `PhonePe push then bank SMS merges to one ledger row on bank account with app attribution`() = runTest {
        // Align UPI push timestamps with bank SMS body date (01/12/25) so L3b ±5m window can match.
        val phonePe = RawSmsInput(
            senderAddress = "PHONPE",
            body = "Paid ₹450 to Swiggy on 01/12/25",
            receivedAtEpochMs = nowEpochMs,
            androidSmsId = null,
            sourceChannel = SmsSourceChannel.NOTIFICATION_UPI,
        )
        val upiRes = processor.processSms(phonePe, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        assertThat(upiRes.createdTransactionIds).hasSize(1)
        val upiTxn = txnRepo.getById(upiRes.createdTransactionIds.single())!!
        assertThat(upiTxn.sourceAppCode).isEqualTo("PHONPE")
        assertThat(upiTxn.accountId).isEqualTo(AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID)

        val bankSms = RawSmsInput(
            senderAddress = "VM-HDFCBK",
            body = "Sent Rs.450.00 From HDFC Bank A/C *1234 To SWIGGY On 01/12/25 Ref 433512345678 Avl Bal Rs.50,000.00",
            receivedAtEpochMs = nowEpochMs + 30_000L,
            androidSmsId = 4101L,
            sourceChannel = SmsSourceChannel.NOTIFICATION_SMS,
        )
        val bankRes = processor.processSms(bankSms, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        assertThat(bankRes.status).isEqualTo(SmsProcessingStatus.DUPLICATE)
        assertThat(bankRes.mergedTransactionIds).hasSize(1)

        val allTxns = txnRepo.observeTransactions().first()
        assertThat(allTxns).hasSize(1)
        assertThat(allTxns.first().accountId).isEqualTo("acc_hdfc_1234")
        assertThat(allTxns.first().sourceAppCode).isEqualTo("PHONPE")
        assertThat(allTxns.first().referenceNumber).isEqualTo("433512345678")
        assertThat(allTxns.first().rawMerchantText!!.uppercase()).contains("SWIGGY")
    }

    @Test
    fun `bank SMS then GPay push merges and attributes Google Pay on the bank row`() = runTest {
        val bankSms = RawSmsInput(
            senderAddress = "VM-HDFCBK",
            body = "Sent Rs.450.00 From HDFC Bank A/C *1234 To SWIGGY On 01/12/25 Ref 433512399999 Avl Bal Rs.50,000.00",
            receivedAtEpochMs = nowEpochMs,
            androidSmsId = 4201L,
        )
        val bankRes = processor.processSms(bankSms, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        assertThat(bankRes.createdTransactionIds).hasSize(1)

        val gpay = RawSmsInput(
            senderAddress = "GPAY",
            body = "Paid ₹450 to Swiggy on 01/12/25",
            receivedAtEpochMs = nowEpochMs + 25_000L,
            sourceChannel = SmsSourceChannel.NOTIFICATION_UPI,
        )
        val gpayRes = processor.processSms(gpay, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        assertThat(gpayRes.status).isEqualTo(SmsProcessingStatus.DUPLICATE)
        assertThat(gpayRes.mergedTransactionIds).hasSize(1)

        val allTxns = txnRepo.observeTransactions().first()
        assertThat(allTxns).hasSize(1)
        assertThat(allTxns.first().accountId).isEqualTo("acc_hdfc_1234")
        assertThat(allTxns.first().sourceAppCode).isEqualTo("GPAY")
    }
}
