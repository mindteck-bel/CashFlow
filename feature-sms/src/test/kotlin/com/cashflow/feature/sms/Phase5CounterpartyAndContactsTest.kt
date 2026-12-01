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
import com.cashflow.core.intelligence.LocalContactEntry
import com.cashflow.core.intelligence.LocalContactsLookup
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.security.preferences.SharedPrefsAppPreferencesStore
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.time.WallClock
import com.cashflow.feature.sms.contacts.AndroidLocalContactsLookup
import com.cashflow.feature.sms.ingestion.DefaultSmsPipelineProcessor
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase5CounterpartyAndContactsTest {

    private lateinit var context: Context
    private lateinit var database: CashFlowDatabase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var prefsStore: SharedPrefsAppPreferencesStore

    private val now = 1_796_092_800_000L
    private val wallClock = object : WallClock {
        override fun nowEpochMs(): Long = now
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("cashflow_app_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        database = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(SqlCipherDatabaseFactory(NoOpSafeLogger).hardeningCallback(isSqlCipher = false))
            .build()
        accountRepo = RoomAccountRepository { database }
        txnRepo = RoomTransactionRepository { database }
        prefsStore = SharedPrefsAppPreferencesStore(context)

        runBlocking {
            DatabaseSeeder(wallClock).seedIfNeeded(database, now)
            accountRepo.upsert(
                Account(
                    id = "acc_hdfc_4821",
                    name = "HDFC Bank ••••4821",
                    accountType = AccountType.SAVINGS,
                    institutionName = "HDFC Bank",
                    canonicalInstitutionKey = "hdfc_bank",
                    maskedNumber = "4821",
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                ),
            )
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `pipeline resolves local contact name and preserves UPI narration on P2P transfer`() = runBlocking {
        val contactsStub = object : LocalContactsLookup {
            override suspend fun getContactsIfPermitted(): List<LocalContactEntry> = listOf(
                LocalContactEntry("Ravi Kumar", listOf("+91 9876543210")),
            )
        }
        val processor = DefaultSmsPipelineProcessor(
            parsingEngine = SmsParsingEngine(),
            smsAuditRepository = RoomSmsAuditRepository { database },
            accountRepository = accountRepo,
            transactionRepository = txnRepo,
            merchantRepository = RoomMerchantRepository { database },
            clarificationRepository = RoomClarificationRepository { database },
            balanceSnapshotRepository = RoomBalanceSnapshotRepository { database },
            clarificationDispatcher = ClarificationNotificationDispatcher.NoOp,
            wallClock = wallClock,
            ignoredAccountReferenceRepository = RoomIgnoredAccountReferenceRepository { database },
            localContactsLookup = contactsStub,
        )

        val result = processor.processSms(
            input = RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Rs. 1,500.00 debited from A/c XX4821 to VPA 9876543210@ybl Remarks: Dinner Split Ref 633512349999",
                receivedAtEpochMs = now,
            ),
            triggerSource = SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )
        assertThat(result.createdTransactionIds).hasSize(1)

        val saved = txnRepo.observeTransactions().first().single()
        assertThat(saved.matchedContactName).isEqualTo("Ravi Kumar")
        assertThat(saved.recipientName).isEqualTo("Ravi Kumar")
        assertThat(saved.recipientUpiVpa).isEqualTo("9876543210@ybl")
        assertThat(saved.upiNarration).isEqualTo("Dinner Split")
    }

    @Test
    fun `AndroidLocalContactsLookup is strictly off by default and persists user opt-in toggle`() = runBlocking {
        assertThat(prefsStore.contactMatchingEnabled.value).isFalse()

        val lookup = AndroidLocalContactsLookup(context, prefsStore)
        assertThat(lookup.getContactsIfPermitted()).isEmpty()

        prefsStore.setContactMatchingEnabled(true)
        assertThat(SharedPrefsAppPreferencesStore(context).contactMatchingEnabled.value).isTrue()
        // Without READ_CONTACTS runtime permission granted, still returns empty list safely
        assertThat(lookup.getContactsIfPermitted()).isEmpty()
    }
}
