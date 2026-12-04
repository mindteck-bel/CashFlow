package com.cashflow.app.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cashflow.app.notifications.CashFlowNotificationCategory
import com.cashflow.app.notifications.CashFlowNotificationCenter
import com.cashflow.app.notifications.NotificationDispatchResult
import com.cashflow.core.finance.BudgetAndGoalCalculator
import com.cashflow.core.finance.BudgetHealthStatus
import com.cashflow.core.finance.FinancialInsightsEngine
import com.cashflow.core.finance.InsightsPeriod
import com.cashflow.core.model.FinancialObligationKind
import com.cashflow.core.model.FinancialObligationStatus
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionType
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.BudgetGoalRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.FinancialObligationRepository
import com.cashflow.core.repository.SubscriptionRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.time.WallClock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Evaluates active subscriptions and EMI recurring payments due soon and dispatches
 * deduplicated, lock-screen-safe reminders. Never touches the encrypted DB while locked.
 */
@Singleton
class UpcomingBillsAndEmiEvaluator @Inject constructor(
    private val vaultSessionManager: VaultSessionManager,
    private val subscriptionRepository: SubscriptionRepository,
    private val transactionRepository: TransactionRepository,
    private val financialObligationRepository: FinancialObligationRepository,
    private val deduplicationStore: ReminderDeduplicationStore,
    private val notificationCenter: CashFlowNotificationCenter,
    private val wallClock: WallClock,
) {
    suspend fun evaluate(today: LocalDate = currentLocalDate(wallClock)): Int {
        if (vaultSessionManager.sessionState.value !is VaultSessionState.Unlocked) {
            return 0
        }
        val nowMs = wallClock.nowEpochMs()
        var postedCount = 0

        // 1. Active subscriptions with reminders enabled
        val activeSubscriptions = subscriptionRepository
            .observeSubscriptions(SubscriptionStatus.ACTIVE)
            .first()
            .filter { it.remindersEnabled }

        for (sub in activeSubscriptions) {
            val dueDate = runCatching { LocalDate.parse(sub.nextDueDateLocal) }.getOrNull() ?: continue
            val daysUntilDue = ChronoUnit.DAYS.between(today, dueDate)
            if (daysUntilDue in 0L..sub.reminderDaysBefore.toLong()) {
                val dedupKey = ReminderDeduplicationStore.subscriptionKey(sub.id, sub.nextDueDateLocal)
                if (!deduplicationStore.hasNotified(dedupKey)) {
                    val duePhrase = when (daysUntilDue) {
                        0L -> "due today"
                        1L -> "due tomorrow"
                        else -> "due in $daysUntilDue days (${CashFlowDateFormatter.formatDisplay(sub.nextDueDateLocal)})"
                    }
                    val result = notificationCenter.postNotification(
                        category = CashFlowNotificationCategory.UPCOMING_SUBSCRIPTIONS,
                        notificationId = dedupKey.hashCode(),
                        unlockedTitle = "Upcoming Subscription: ${sub.name}",
                        unlockedBody = "${sub.amount.formatDisplay()} is $duePhrase.",
                        redactedPublicText = "You have an upcoming subscription reminder.",
                    )
                    if (result is NotificationDispatchResult.Posted) {
                        deduplicationStore.markNotified(dedupKey, nowMs)
                        postedCount++
                    }
                }
            }
        }

        // 2. EMI reminders inferred from recorded monthly EMI transactions (next cycle due within 3 days)
        val lookbackStart = today.minusDays(35).toString()
        val recentTxns = transactionRepository.observeByDateRange(lookbackStart, today.toString()).first()
        val latestEmiByKey = recentTxns
            .filter { it.transactionType == TransactionType.EMI && !it.isExcludedFromTotals }
            .groupBy { it.merchantId ?: it.rawMerchantText ?: it.accountId }
            .mapValues { (_, list) -> list.maxByOrNull { it.occurredAtEpochMs } }

        for ((groupKey, latestEmi) in latestEmiByKey) {
            if (latestEmi == null) continue
            val lastPaidDate = runCatching { LocalDate.parse(latestEmi.localDate) }.getOrNull() ?: continue
            val nextDueDate = lastPaidDate.plusMonths(1)
            val daysUntilDue = ChronoUnit.DAYS.between(today, nextDueDate)
            if (daysUntilDue in 0L..EMI_REMINDER_LEAD_DAYS) {
                val dedupKey = ReminderDeduplicationStore.emiKey(groupKey, nextDueDate.toString())
                if (!deduplicationStore.hasNotified(dedupKey)) {
                    val label = latestEmi.rawMerchantText ?: latestEmi.description ?: "Scheduled EMI"
                    val duePhrase = when (daysUntilDue) {
                        0L -> "due today"
                        1L -> "due tomorrow"
                        else -> "due in $daysUntilDue days (${CashFlowDateFormatter.formatDisplay(nextDueDate)})"
                    }
                    val result = notificationCenter.postNotification(
                        category = CashFlowNotificationCategory.EMI_REMINDERS,
                        notificationId = dedupKey.hashCode(),
                        unlockedTitle = "Upcoming EMI Reminder",
                        unlockedBody = "$label (${latestEmi.amount.formatDisplay()}) is $duePhrase.",
                        redactedPublicText = "You have an upcoming EMI payment reminder.",
                    )
                    if (result is NotificationDispatchResult.Posted) {
                        deduplicationStore.markNotified(dedupKey, nowMs)
                        postedCount++
                    }
                }
            }
        }

        // 3. Explicit Loan EMIs, Credit Card Bills, and Utility/Insurance obligations due within 3 days
        val upcomingObligations = financialObligationRepository
            .getAll()
            .filter {
                it.status == FinancialObligationStatus.UPCOMING ||
                    it.status == FinancialObligationStatus.OVERDUE
            }

        for (obligation in upcomingObligations) {
            val dueDate = runCatching { LocalDate.parse(obligation.dueDateLocal) }.getOrNull() ?: continue
            val daysUntilDue = ChronoUnit.DAYS.between(today, dueDate)
            if (daysUntilDue in 0L..EMI_REMINDER_LEAD_DAYS) {
                val dedupKey = ReminderDeduplicationStore.obligationKey(obligation.id, obligation.dueDateLocal)
                if (!deduplicationStore.hasNotified(dedupKey)) {
                    val duePhrase = when (daysUntilDue) {
                        0L -> "due today"
                        1L -> "due tomorrow"
                        else -> "due in $daysUntilDue days (${CashFlowDateFormatter.formatDisplay(obligation.dueDateLocal)})"
                    }
                    val category = if (obligation.kind == FinancialObligationKind.SUBSCRIPTION_RENEWAL) {
                        CashFlowNotificationCategory.UPCOMING_SUBSCRIPTIONS
                    } else {
                        CashFlowNotificationCategory.EMI_REMINDERS
                    }
                    val titlePrefix = when (obligation.kind) {
                        FinancialObligationKind.LOAN_EMI -> "Upcoming Loan EMI"
                        FinancialObligationKind.CREDIT_CARD_PAYMENT -> "Upcoming Card Bill"
                        FinancialObligationKind.UTILITY_BILL -> "Upcoming Bill Reminder"
                        FinancialObligationKind.INSURANCE_PREMIUM -> "Upcoming Insurance Due"
                        FinancialObligationKind.SUBSCRIPTION_RENEWAL -> "Upcoming Subscription"
                        FinancialObligationKind.OTHER -> "Upcoming Payment Due"
                    }
                    val result = notificationCenter.postNotification(
                        category = category,
                        notificationId = dedupKey.hashCode(),
                        unlockedTitle = "$titlePrefix: ${obligation.title}",
                        unlockedBody = "${obligation.amount.formatDisplay()} is $duePhrase.",
                        redactedPublicText = "You have an upcoming bill or EMI reminder.",
                    )
                    if (result is NotificationDispatchResult.Posted) {
                        deduplicationStore.markNotified(dedupKey, nowMs)
                        postedCount++
                    }
                }
            }
        }

        return postedCount
    }

    companion object {
        const val EMI_REMINDER_LEAD_DAYS = 3L
    }
}

/**
 * Evaluates active budgets and alerts once per threshold crossing per billing period
 * (`APPROACHING_LIMIT` >= warningThresholdPct, `EXCEEDED` >= 100%).
 */
@Singleton
class BudgetThresholdAlertEvaluator @Inject constructor(
    private val vaultSessionManager: VaultSessionManager,
    private val accountRepository: AccountRepository,
    private val budgetGoalRepository: BudgetGoalRepository,
    private val transactionRepository: TransactionRepository,
    private val categoryRepository: CategoryRepository,
    private val deduplicationStore: ReminderDeduplicationStore,
    private val notificationCenter: CashFlowNotificationCenter,
    private val wallClock: WallClock,
) {
    suspend fun evaluate(today: LocalDate = currentLocalDate(wallClock)): Int {
        if (vaultSessionManager.sessionState.value !is VaultSessionState.Unlocked) {
            return 0
        }
        val budgets = budgetGoalRepository.observeActiveBudgets().first()
        if (budgets.isEmpty()) return 0

        val accounts = accountRepository.getAll()
        val windowStart = LocalDate.of(today.year, 1, 1).toString()
        val transactions = transactionRepository.observeByDateRange(windowStart, today.toString()).first()
        val categories = categoryRepository.getAll()
        val evaluations = BudgetAndGoalCalculator.evaluate(
            budgets = budgets,
            goals = emptyList(),
            transactions = transactions,
            accounts = accounts,
            categories = categories,
            anchorDate = today,
        ).allBudgets

        val nowMs = wallClock.nowEpochMs()
        var postedCount = 0

        for (progress in evaluations) {
            if (progress.status == BudgetHealthStatus.ON_TRACK) continue

            // Use the evaluated budget period (month / quarter / year), not calendar YearMonth(today),
            // so quarterly/yearly budgets are not re-notified on every month boundary inside the same period.
            val dedupKey = ReminderDeduplicationStore.budgetThresholdKey(
                budgetId = progress.budget.id,
                periodKey = progress.periodLabel,
                status = progress.status,
            )
            if (deduplicationStore.hasNotified(dedupKey)) continue

            val pctText = progress.percentUsed.stripTrailingZeros().toPlainString()
            val title = when (progress.status) {
                BudgetHealthStatus.EXCEEDED -> "Budget Exceeded: ${progress.categoryName}"
                BudgetHealthStatus.APPROACHING_LIMIT -> "Budget Warning: ${progress.categoryName}"
                BudgetHealthStatus.ON_TRACK -> continue
            }
            val body = "${progress.actualSpent.formatDisplay()} of ${progress.plannedLimit.formatDisplay()} used ($pctText%)."

            val result = notificationCenter.postNotification(
                category = CashFlowNotificationCategory.BUDGET_WARNINGS,
                notificationId = dedupKey.hashCode(),
                unlockedTitle = title,
                unlockedBody = body,
                redactedPublicText = "A monthly budget threshold alert is ready.",
            )
            if (result is NotificationDispatchResult.Posted) {
                deduplicationStore.markNotified(dedupKey, nowMs)
                postedCount++
            }
        }

        return postedCount
    }
}

/**
 * Generates a deterministic local monthly financial summary notification once per completed month.
 */
@Singleton
class MonthlySummaryEvaluator @Inject constructor(
    private val vaultSessionManager: VaultSessionManager,
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val categoryRepository: CategoryRepository,
    private val subscriptionRepository: SubscriptionRepository,
    private val clarificationRepository: ClarificationRepository,
    private val deduplicationStore: ReminderDeduplicationStore,
    private val notificationCenter: CashFlowNotificationCenter,
    private val wallClock: WallClock,
) {
    suspend fun evaluate(today: LocalDate = currentLocalDate(wallClock)): Int {
        if (vaultSessionManager.sessionState.value !is VaultSessionState.Unlocked) {
            return 0
        }
        // Only trigger monthly summary during the first 5 days of a new month
        if (today.dayOfMonth > SUMMARY_WINDOW_MAX_DAY) return 0

        val previousMonth = YearMonth.from(today).minusMonths(1)
        val dedupKey = ReminderDeduplicationStore.monthlySummaryKey(previousMonth)
        if (deduplicationStore.hasNotified(dedupKey)) return 0

        val accounts = accountRepository.getAll()
        val trendWindowStart = previousMonth.minusMonths(6).atDay(1).toString()
        val trendWindowEnd = previousMonth.atEndOfMonth().toString()
        val transactions = transactionRepository.observeByDateRange(trendWindowStart, trendWindowEnd).first()
        val categories = categoryRepository.getAll()
        val subscriptions = subscriptionRepository.observeSubscriptions().first()
        val openClarifications = clarificationRepository.observeOpenCount().first()

        val report = FinancialInsightsEngine.compute(
            transactions = transactions,
            accounts = accounts,
            categories = categories,
            subscriptions = subscriptions,
            pendingClarificationsCount = openClarifications,
            period = InsightsPeriod.MONTHLY,
            anchorDate = previousMonth.atEndOfMonth(),
        )
        if (report.summary.grossIncome.amountMinor == 0L && report.summary.netExpenses.amountMinor == 0L) {
            return 0
        }

        val income = report.summary.grossIncome.formatDisplay()
        val expenses = report.summary.netExpenses.formatDisplay()
        val savings = report.summary.netCashFlow.formatDisplay()

        val result = notificationCenter.postNotification(
            category = CashFlowNotificationCategory.MONTHLY_SUMMARIES,
            notificationId = dedupKey.hashCode(),
            unlockedTitle = "Monthly Summary • $previousMonth",
            unlockedBody = "Income $income • Expenses $expenses • Net savings $savings.",
            redactedPublicText = "Your monthly financial summary is ready inside CashFlow.",
        )
        if (result is NotificationDispatchResult.Posted) {
            deduplicationStore.markNotified(dedupKey, wallClock.nowEpochMs())
            return 1
        }
        return 0
    }

    companion object {
        const val SUMMARY_WINDOW_MAX_DAY = 5
    }
}

// --- Battery-Optimized Hilt Periodic Workers ---

@HiltWorker
class UpcomingBillsAndEmiWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val evaluator: UpcomingBillsAndEmiEvaluator,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = runCatching {
        evaluator.evaluate()
        Result.success()
    }.getOrElse { Result.retry() }
}

@HiltWorker
class BudgetThresholdAlertWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val evaluator: BudgetThresholdAlertEvaluator,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = runCatching {
        evaluator.evaluate()
        Result.success()
    }.getOrElse { Result.retry() }
}

@HiltWorker
class MonthlySummaryWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val evaluator: MonthlySummaryEvaluator,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = runCatching {
        evaluator.evaluate()
        Result.success()
    }.getOrElse { Result.retry() }
}

/**
 * Schedules Doze-friendly periodic WorkManager jobs with `setRequiresBatteryNotLow(true)`.
 * Strictly ZERO persistent foreground services, ZERO manual wake locks, ZERO battery exemptions.
 */
object BackgroundWorkScheduler {

    const val WORK_UPCOMING_BILLS_EMI = "cashflow_periodic_upcoming_bills_emi"
    const val WORK_BUDGET_ALERTS = "cashflow_periodic_budget_alerts"
    const val WORK_MONTHLY_SUMMARY = "cashflow_periodic_monthly_summary"

    fun batteryOptimizedConstraints(): Constraints = Constraints.Builder()
        .setRequiresBatteryNotLow(true)
        .build()

    fun buildUpcomingBillsRequest(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<UpcomingBillsAndEmiWorker>(
            12L,
            TimeUnit.HOURS,
            2L,
            TimeUnit.HOURS,
        )
            .setConstraints(batteryOptimizedConstraints())
            .addTag(WORK_UPCOMING_BILLS_EMI)
            .build()

    fun buildBudgetAlertRequest(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<BudgetThresholdAlertWorker>(
            12L,
            TimeUnit.HOURS,
            2L,
            TimeUnit.HOURS,
        )
            .setConstraints(batteryOptimizedConstraints())
            .addTag(WORK_BUDGET_ALERTS)
            .build()

    fun buildMonthlySummaryRequest(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<MonthlySummaryWorker>(
            24L,
            TimeUnit.HOURS,
            4L,
            TimeUnit.HOURS,
        )
            .setConstraints(batteryOptimizedConstraints())
            .addTag(WORK_MONTHLY_SUMMARY)
            .build()

    fun ensureAllPeriodicWorkScheduled(context: Context): Boolean = runCatching {
        val workManager = WorkManager.getInstance(context)
        workManager.enqueueUniquePeriodicWork(
            WORK_UPCOMING_BILLS_EMI,
            ExistingPeriodicWorkPolicy.KEEP,
            buildUpcomingBillsRequest(),
        )
        workManager.enqueueUniquePeriodicWork(
            WORK_BUDGET_ALERTS,
            ExistingPeriodicWorkPolicy.KEEP,
            buildBudgetAlertRequest(),
        )
        workManager.enqueueUniquePeriodicWork(
            WORK_MONTHLY_SUMMARY,
            ExistingPeriodicWorkPolicy.KEEP,
            buildMonthlySummaryRequest(),
        )
        true
    }.getOrDefault(false)
}

/**
 * Hardened boot receiver that re-registers unique periodic WorkManager schedules after reboot.
 * Strictly validates system boot actions and catches all exceptions so boot never crashes.
 */
class BootCompletedReschedulerReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val safeContext = context ?: return
        val action = intent?.action ?: return
        if (action !in ALLOWED_BOOT_ACTIONS) return
        runCatching {
            BackgroundWorkScheduler.ensureAllPeriodicWorkScheduled(safeContext.applicationContext)
        }
    }

    companion object {
        val ALLOWED_BOOT_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
        )
    }
}

private fun currentLocalDate(wallClock: WallClock): LocalDate =
    Instant.ofEpochMilli(wallClock.nowEpochMs()).atZone(ZoneId.systemDefault()).toLocalDate()
