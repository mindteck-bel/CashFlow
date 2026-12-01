package com.cashflow.feature.sms

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.Telephony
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
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.sms.HistoricalImportRange
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.cashflow.feature.sms.ingestion.DefaultSmsPipelineProcessor
import com.cashflow.feature.sms.worker.HistoricalImportProgress
import com.cashflow.feature.sms.worker.HistoricalSmsInboxScanner
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoricalSmsInboxImportTest {

    private data class FakeSmsRow(
        val id: Long,
        val address: String,
        val body: String,
        val dateEpochMs: Long,
    )

    private class ReadOnlyFakeSmsProvider(
        private val rowsProvider: () -> List<FakeSmsRow>,
    ) : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            val cols = projection ?: arrayOf(
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
            )
            var filtered = rowsProvider()
            if (!selection.isNullOrBlank() && selectionArgs != null) {
                val clauses = selection.split(" AND ").map { it.trim() }
                clauses.forEachIndexed { idx, clause ->
                    val argVal = selectionArgs.getOrNull(idx)?.toLongOrNull() ?: return@forEachIndexed
                    filtered = when {
                        clause.contains(">=") -> filtered.filter { it.dateEpochMs >= argVal }
                        clause.contains("<=") -> filtered.filter { it.dateEpochMs <= argVal }
                        else -> filtered
                    }
                }
            }
            filtered = filtered.sortedBy { it.dateEpochMs }
            val cursor = MatrixCursor(cols)
            for (row in filtered) {
                cursor.addRow(arrayOf<Any>(row.id, row.address, row.body, row.dateEpochMs))
            }
            return cursor
        }

        override fun getType(uri: Uri): String = "vnd.android.cursor.dir/sms"
        override fun insert(uri: Uri, values: ContentValues?): Uri =
            throw UnsupportedOperationException("Historical import must be strictly read-only")

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
            throw UnsupportedOperationException("Historical import must be strictly read-only")

        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
            throw UnsupportedOperationException("Historical import must be strictly read-only")
    }

    private lateinit var context: Context
    private lateinit var database: CashFlowDatabase
    private lateinit var vaultSessionManager: VaultSessionManagerImpl
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var clarificationRepo: RoomClarificationRepository
    private lateinit var scanner: HistoricalSmsInboxScanner

    private val zone = ZoneOffset.UTC
    private val nowEpochMs = LocalDate.of(2026, 12, 1)
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()
    private val fakeRows = mutableListOf<FakeSmsRow>()

    private val wallClock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }
    private val monoClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = nowEpochMs
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(SqlCipherDatabaseFactory(NoOpSafeLogger).hardeningCallback(isSqlCipher = false))
            .build()

        val accountRepo = RoomAccountRepository { database }
        txnRepo = RoomTransactionRepository { database }
        val snapshotRepo = RoomBalanceSnapshotRepository { database }
        val smsRepo = RoomSmsAuditRepository { database }
        val merchantRepo = RoomMerchantRepository { database }
        clarificationRepo = RoomClarificationRepository { database }

        runBlocking {
            DatabaseSeeder(wallClock).seedIfNeeded(database, nowEpochMs)
            accountRepo.upsert(
                com.cashflow.core.model.Account(
                    id = "acc_hdfc_1234",
                    name = "HDFC Bank ••••1234",
                    accountType = com.cashflow.core.model.AccountType.SAVINGS,
                    institutionName = "HDFC Bank",
                    canonicalInstitutionKey = "hdfc_bank",
                    maskedNumber = "1234",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            accountRepo.upsert(
                com.cashflow.core.model.Account(
                    id = "acc_icici_9876",
                    name = "ICICI Bank ••••9876",
                    accountType = com.cashflow.core.model.AccountType.SAVINGS,
                    institutionName = "ICICI Bank",
                    canonicalInstitutionKey = "icici_bank",
                    maskedNumber = "9876",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            accountRepo.upsert(
                com.cashflow.core.model.Account(
                    id = "acc_sbi_5678",
                    name = "SBI ••••5678",
                    accountType = com.cashflow.core.model.AccountType.SAVINGS,
                    institutionName = "State Bank of India",
                    canonicalInstitutionKey = "sbi",
                    maskedNumber = "5678",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
        }

        vaultSessionManager = VaultSessionManagerImpl(monoClock, NoOpSafeLogger)
        vaultSessionManager.unlock(ByteArray(32) { 1 })

        val processor = DefaultSmsPipelineProcessor(
            parsingEngine = SmsParsingEngine(),
            smsAuditRepository = smsRepo,
            accountRepository = accountRepo,
            transactionRepository = txnRepo,
            merchantRepository = merchantRepo,
            clarificationRepository = clarificationRepo,
            balanceSnapshotRepository = snapshotRepo,
            clarificationDispatcher = ClarificationNotificationDispatcher.NoOp,
            wallClock = wallClock,
            ignoredAccountReferenceRepository = RoomIgnoredAccountReferenceRepository { database },
        )

        scanner = HistoricalSmsInboxScanner(
            vaultSessionManager = vaultSessionManager,
            pipelineProcessor = processor,
            wallClock = wallClock,
            safeLogger = NoOpSafeLogger,
        )

        val provider = ReadOnlyFakeSmsProvider { fakeRows.toList() }
        ShadowContentResolver.registerProviderInternal("sms", provider)
        shadowOf(context as Application).grantPermissions(Manifest.permission.READ_SMS)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `scanner filters by date range, rejects OTP and promos, and deduplicates completely on second scan`() = runTest {
        val dayMs = 86_400_000L
        fakeRows.clear()
        // 10 days ago — inside Last 30 days (Swiggy auto-categorized)
        fakeRows += FakeSmsRow(
            id = 101L,
            address = "VM-HDFCBK",
            body = "Sent Rs.420.00 From HDFC Bank A/C *1234 To SWIGGY On 21/11/26 Ref 500001111111 Avl Bal Rs.30,000.00",
            dateEpochMs = nowEpochMs - 10L * dayMs,
        )
        // 12 days ago — OTP mentioning money (must be ignored)
        fakeRows += FakeSmsRow(
            id = 102L,
            address = "VM-HDFCBK",
            body = "739201 is your OTP for Rs. 4,500 at AMAZON. Do not share with anyone.",
            dateEpochMs = nowEpochMs - 12L * dayMs,
        )
        // 15 days ago — Promotional offer (must be ignored)
        fakeRows += FakeSmsRow(
            id = 103L,
            address = "AD-ICICIB",
            body = "Pre-approved personal loan up to Rs.5,00,000! Apply now for instant cashback.",
            dateEpochMs = nowEpochMs - 15L * dayMs,
        )
        // 60 days ago — inside Last 90 days, outside Last 30 days (unknown local shop -> needs review)
        fakeRows += FakeSmsRow(
            id = 104L,
            address = "VM-ICICIB",
            body = "ICICI Bank Acct XX9876 debited for Rs 850.00 on 02-Oct-26; SHARMA HARDWARE credited. UPI:500002222222.",
            dateEpochMs = nowEpochMs - 60L * dayMs,
        )
        // 200 days ago — inside Last 1 year, outside Last 90 days
        fakeRows += FakeSmsRow(
            id = 105L,
            address = "VM-SBIINB",
            body = "Dear UPI user A/C X5678 debited by Rs. 1,500.00 on date 15May26 trf to ZOMATO Refno 500003333333",
            dateEpochMs = nowEpochMs - 200L * dayMs,
        )
        // 450 days ago — outside Last 1 year (Sep 2025, covered by Custom range)
        fakeRows += FakeSmsRow(
            id = 106L,
            address = "VM-HDFCBK",
            body = "Sent Rs.299.00 From HDFC Bank A/C *1234 To NETFLIX On 07/09/25 Ref 500004444444 Avl Bal Rs.29,000.00",
            dateEpochMs = nowEpochMs - 450L * dayMs,
        )
        // 600 days ago — outside Custom range, covered by All messages
        fakeRows += FakeSmsRow(
            id = 107L,
            address = "VM-HDFCBK",
            body = "Sent Rs.199.00 From HDFC Bank A/C *1234 To SWIGGY On 10/04/25 Ref 500005555555 Avl Bal Rs.28,000.00",
            dateEpochMs = nowEpochMs - 600L * dayMs,
        )

        // 1. Scan Last 30 days -> only rows 101, 102, 103 checked; 1 imported, 2 ignored
        val res30 = scanner.scanInbox(context, HistoricalImportRange.LAST_30_DAYS, zoneId = zone)
        assertThat(res30.completed).isTrue()
        assertThat(res30.checked).isEqualTo(3)
        assertThat(res30.imported).isEqualTo(1)
        assertThat(res30.ignoredNonFinancial).isEqualTo(2)
        assertThat(res30.duplicatesSkipped).isEqualTo(0)

        // 2. Re-scan Last 30 days -> 0 new imports, duplicate skipped cleanly
        val res30Again = scanner.scanInbox(context, HistoricalImportRange.LAST_30_DAYS, zoneId = zone)
        assertThat(res30Again.completed).isTrue()
        assertThat(res30Again.imported).isEqualTo(0)
        assertThat(res30Again.duplicatesSkipped).isEqualTo(1)
        assertThat(res30Again.ignoredNonFinancial).isEqualTo(2)
        assertThat(txnRepo.observeTransactions().first()).hasSize(1)

        // 3. Scan Last 90 days -> adds only row 104 (needs review); row 101 skipped as duplicate
        val res90 = scanner.scanInbox(context, HistoricalImportRange.LAST_90_DAYS, zoneId = zone)
        assertThat(res90.completed).isTrue()
        assertThat(res90.checked).isEqualTo(4)
        assertThat(res90.imported).isEqualTo(1)
        assertThat(res90.needsReview).isEqualTo(1)
        assertThat(res90.duplicatesSkipped).isEqualTo(1)
        assertThat(txnRepo.observeTransactions().first()).hasSize(2)

        // 4. Scan Last 1 year -> adds only row 105; rows 101 & 104 skipped as duplicates
        val res1y = scanner.scanInbox(context, HistoricalImportRange.LAST_1_YEAR, zoneId = zone)
        assertThat(res1y.completed).isTrue()
        assertThat(res1y.checked).isEqualTo(5)
        assertThat(res1y.imported).isEqualTo(1)
        assertThat(res1y.duplicatesSkipped).isEqualTo(2)
        assertThat(txnRepo.observeTransactions().first()).hasSize(3)

        // 5. Custom date range covering Sep 2025 -> imports only row 106
        val resCustom = scanner.scanInbox(
            context = context,
            range = HistoricalImportRange.CUSTOM,
            customFromIso = "2025-09-01",
            customToIso = "2025-09-30",
            zoneId = zone,
        )
        assertThat(resCustom.completed).isTrue()
        assertThat(resCustom.checked).isEqualTo(1)
        assertThat(resCustom.imported).isEqualTo(1)
        assertThat(txnRepo.observeTransactions().first()).hasSize(4)

        // 6. All messages -> imports only row 107; 4 earlier financial SMS skipped as duplicates
        val resAll = scanner.scanInbox(context, HistoricalImportRange.ALL_MESSAGES, zoneId = zone)
        assertThat(resAll.completed).isTrue()
        assertThat(resAll.checked).isEqualTo(7)
        assertThat(resAll.imported).isEqualTo(1)
        assertThat(resAll.duplicatesSkipped).isEqualTo(4)
        assertThat(resAll.ignoredNonFinancial).isEqualTo(2)
        assertThat(txnRepo.observeTransactions().first()).hasSize(5)
    }

    @Test
    fun `scanner processes over 200 messages in chunks with progress reporting and zero duplicates on re-import`() = runTest {
        fakeRows.clear()
        // 230 messages: 210 unique Swiggy debits + 20 OTPs -> exercises 200-SMS chunking across 2 batches
        for (i in 1..210) {
            val amount = 100 + i
            fakeRows += FakeSmsRow(
                id = 1000L + i,
                address = "VM-HDFCBK",
                body = "Sent Rs.$amount.00 From HDFC Bank A/C *4321 To SWIGGY On 20/11/26 Ref 6000000${1000 + i}",
                dateEpochMs = nowEpochMs - (211 - i) * 60_000L,
            )
        }
        for (i in 1..20) {
            fakeRows += FakeSmsRow(
                id = 2000L + i,
                address = "VM-HDFCBK",
                body = "${100000 + i} is your OTP for login. Do not share.",
                dateEpochMs = nowEpochMs - i * 30_000L,
            )
        }

        val progressUpdates = mutableListOf<HistoricalImportProgress>()
        val firstRun = scanner.scanInbox(
            context = context,
            range = HistoricalImportRange.ALL_MESSAGES,
            zoneId = zone,
            onProgress = { progressUpdates += it },
        )

        assertThat(firstRun.completed).isTrue()
        assertThat(firstRun.checked).isEqualTo(230)
        assertThat(firstRun.imported).isEqualTo(210)
        assertThat(firstRun.ignoredNonFinancial).isEqualTo(20)
        assertThat(firstRun.duplicatesSkipped).isEqualTo(0)
        assertThat(progressUpdates.size).isAtLeast(5)
        assertThat(txnRepo.observeTransactions().first()).hasSize(210)

        // Second full scan produces 0 new transactions
        val secondRun = scanner.scanInbox(
            context = context,
            range = HistoricalImportRange.ALL_MESSAGES,
            zoneId = zone,
        )
        assertThat(secondRun.completed).isTrue()
        assertThat(secondRun.imported).isEqualTo(0)
        assertThat(secondRun.duplicatesSkipped).isEqualTo(210)
        assertThat(txnRepo.observeTransactions().first()).hasSize(210)
    }

    @Test
    fun `scanner refuses to run when vault is locked or READ_SMS is denied and halts immediately if vault locks mid-scan`() = runTest {
        fakeRows.clear()
        for (i in 1..10) {
            fakeRows += FakeSmsRow(
                id = 3000L + i,
                address = "VM-HDFCBK",
                body = "Sent Rs.${200 + i}.00 From HDFC Bank A/C *1234 To SWIGGY On 25/11/26 Ref 700000000$i",
                dateEpochMs = nowEpochMs - i * 60_000L,
            )
        }

        // Vault locked before start
        vaultSessionManager.lock("TEST_LOCK")
        val lockedOutcome = scanner.scanInbox(context, HistoricalImportRange.LAST_30_DAYS, zoneId = zone)
        assertThat(lockedOutcome.completed).isFalse()
        assertThat(lockedOutcome.errorMessage).isNotNull()
        assertThat(txnRepo.observeTransactions().first()).isEmpty()

        // Unlock vault, revoke READ_SMS
        vaultSessionManager.unlock(ByteArray(32) { 2 })
        shadowOf(context as Application).denyPermissions(Manifest.permission.READ_SMS)
        val noPermOutcome = scanner.scanInbox(context, HistoricalImportRange.LAST_30_DAYS, zoneId = zone)
        assertThat(noPermOutcome.completed).isFalse()
        assertThat(noPermOutcome.errorMessage).isNotNull()

        // Re-grant READ_SMS, lock vault after first progress callback -> stops cleanly
        shadowOf(context as Application).grantPermissions(Manifest.permission.READ_SMS)
        var lockedMidScan = false
        val midLockOutcome = scanner.scanInbox(
            context = context,
            range = HistoricalImportRange.LAST_30_DAYS,
            zoneId = zone,
            onProgress = {
                if (!lockedMidScan) {
                    lockedMidScan = true
                    vaultSessionManager.lock("MID_SCAN_LOCK")
                }
            },
        )
        assertThat(midLockOutcome.completed).isFalse()
        assertThat(midLockOutcome.errorMessage).contains("locked")
        assertThat(midLockOutcome.checked).isLessThan(10)
    }
}
