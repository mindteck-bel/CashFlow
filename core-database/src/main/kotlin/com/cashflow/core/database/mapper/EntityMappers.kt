package com.cashflow.core.database.mapper

import com.cashflow.core.database.entity.AccountEntity
import com.cashflow.core.database.entity.BackupMetadataEntity
import com.cashflow.core.database.entity.BalanceSnapshotEntity
import com.cashflow.core.database.entity.BudgetEntity
import com.cashflow.core.database.entity.CustomAccountTypeEntity
import com.cashflow.core.database.entity.DepositTermsEntity
import com.cashflow.core.database.entity.FinancialGoalEntity
import com.cashflow.core.database.entity.FinancialObligationEntity
import com.cashflow.core.database.entity.FnoPositionEntity
import com.cashflow.core.database.entity.FnoTradeEntity
import com.cashflow.core.database.entity.HoldingValuationEntity
import com.cashflow.core.database.entity.IgnoredAccountReferenceEntity
import com.cashflow.core.database.entity.InvestmentHoldingEntity
import com.cashflow.core.database.entity.MerchantAliasEntity
import com.cashflow.core.database.entity.MerchantEntity
import com.cashflow.core.database.entity.MerchantRuleEntity
import com.cashflow.core.database.entity.PendingClarificationEntity
import com.cashflow.core.database.entity.RecurringPaymentPatternEntity
import com.cashflow.core.database.entity.RetirementSchemeDetailsEntity
import com.cashflow.core.database.entity.SipScheduleEntity
import com.cashflow.core.database.entity.SmsMessageEntity
import com.cashflow.core.database.entity.SmsProcessingHistoryEntity
import com.cashflow.core.database.entity.SubscriptionEntity
import com.cashflow.core.database.entity.TransactionCategoryEntity
import com.cashflow.core.database.entity.TransactionEntity
import com.cashflow.core.database.entity.UserSecurityEntity
import com.cashflow.core.model.Account
import com.cashflow.core.model.BackupMetadataRecord
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.Budget
import com.cashflow.core.model.CustomAccountType
import com.cashflow.core.model.DepositTerms
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialObligation
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.FnoPosition
import com.cashflow.core.model.FnoTrade
import com.cashflow.core.model.HoldingValuation
import com.cashflow.core.model.IgnoredAccountReference
import com.cashflow.core.model.InvestmentHolding
import com.cashflow.core.model.Merchant
import com.cashflow.core.model.MerchantAlias
import com.cashflow.core.model.MerchantRule
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.RetirementSchemeDetails
import com.cashflow.core.model.SipSchedule
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.SmsProcessingHistoryRecord
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.model.UserSecurityProfile
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal object EntityMappers {
    private val json = Json { ignoreUnknownKeys = true }

    private fun encodeStringList(items: List<String>): String = json.encodeToString(items)

    private fun decodeStringList(raw: String): List<String> =
        runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())

    fun UserSecurityEntity.toDomain(): UserSecurityProfile = UserSecurityProfile(
        id = id,
        pinVerifierHash = pinVerifierHash.copyOf(),
        pinSalt = pinSalt.copyOf(),
        kdfAlgorithm = kdfAlgorithm,
        kdfMemoryKib = kdfMemoryKib,
        kdfIterations = kdfIterations,
        kdfParallelism = kdfParallelism,
        minPinLength = minPinLength,
        failedAttempts = failedAttempts,
        lockoutUntilElapsedMs = lockoutUntilElapsedMs,
        lockoutUntilEpochMs = lockoutUntilEpochMs,
        biometricEnabled = biometricEnabled,
        deviceCredentialFallbackEnabled = deviceCredentialFallbackEnabled,
        inactivityTimeoutSec = inactivityTimeoutSec,
        keyVersion = keyVersion,
        recoveryKeyConfigured = recoveryKeyConfigured,
        recoveryKeyCreatedAtEpochMs = recoveryKeyCreatedAtEpochMs,
        dbKeyRotatedAtEpochMs = dbKeyRotatedAtEpochMs,
        intakePublicKeySpki = intakePublicKeySpki?.copyOf(),
        wrappedIntakePrivateKey = wrappedIntakePrivateKey?.copyOf(),
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun UserSecurityProfile.toEntity(): UserSecurityEntity = UserSecurityEntity(
        id = id,
        pinVerifierHash = pinVerifierHash.copyOf(),
        pinSalt = pinSalt.copyOf(),
        kdfAlgorithm = kdfAlgorithm,
        kdfMemoryKib = kdfMemoryKib,
        kdfIterations = kdfIterations,
        kdfParallelism = kdfParallelism,
        minPinLength = minPinLength,
        failedAttempts = failedAttempts,
        lockoutUntilElapsedMs = lockoutUntilElapsedMs,
        lockoutUntilEpochMs = lockoutUntilEpochMs,
        biometricEnabled = biometricEnabled,
        deviceCredentialFallbackEnabled = deviceCredentialFallbackEnabled,
        inactivityTimeoutSec = inactivityTimeoutSec,
        keyVersion = keyVersion,
        recoveryKeyConfigured = recoveryKeyConfigured,
        recoveryKeyCreatedAtEpochMs = recoveryKeyCreatedAtEpochMs,
        dbKeyRotatedAtEpochMs = dbKeyRotatedAtEpochMs,
        intakePublicKeySpki = intakePublicKeySpki?.copyOf(),
        wrappedIntakePrivateKey = wrappedIntakePrivateKey?.copyOf(),
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun AccountEntity.toDomain(): Account = Account(
        id = id,
        name = name,
        accountType = accountType,
        institutionName = institutionName,
        maskedNumber = maskedNumber,
        upiHandleSuffix = upiHandleSuffix,
        currency = currencyCode,
        openingBalanceMinor = openingBalanceMinor,
        calculatedBalanceMinor = calculatedBalanceMinor,
        lastReportedBalanceMinor = lastReportedBalanceMinor,
        lastReportedBalanceAtEpochMs = lastReportedBalanceAtEpochMs,
        creditLimitMinor = creditLimitMinor,
        trackCardPurchasesIndividually = trackCardPurchasesIndividually,
        billingCycleDay = billingCycleDay,
        isArchived = isArchived,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
        ownershipStatus = ownershipStatus,
        isAutoCreated = isAutoCreated,
        canonicalInstitutionKey = canonicalInstitutionKey,
        availableCreditLimitMinor = availableCreditLimitMinor,
        creditCardOutstandingMinor = creditCardOutstandingMinor,
        loanOriginalPrincipalMinor = loanOriginalPrincipalMinor,
        loanInterestRateBps = loanInterestRateBps,
        loanEmiAmountMinor = loanEmiAmountMinor,
        loanEmiDay = loanEmiDay,
        loanKind = loanKind,
        customAccountTypeId = customAccountTypeId,
    )

    fun Account.toEntity(): AccountEntity = AccountEntity(
        id = id,
        name = name,
        accountType = accountType,
        institutionName = institutionName,
        maskedNumber = maskedNumber,
        upiHandleSuffix = upiHandleSuffix,
        currencyCode = currency,
        openingBalanceMinor = openingBalanceMinor,
        calculatedBalanceMinor = calculatedBalanceMinor,
        lastReportedBalanceMinor = lastReportedBalanceMinor,
        lastReportedBalanceAtEpochMs = lastReportedBalanceAtEpochMs,
        creditLimitMinor = creditLimitMinor,
        trackCardPurchasesIndividually = trackCardPurchasesIndividually,
        billingCycleDay = billingCycleDay,
        isArchived = isArchived,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
        ownershipStatus = ownershipStatus,
        isAutoCreated = isAutoCreated,
        canonicalInstitutionKey = canonicalInstitutionKey,
        availableCreditLimitMinor = availableCreditLimitMinor,
        creditCardOutstandingMinor = creditCardOutstandingMinor,
        loanOriginalPrincipalMinor = loanOriginalPrincipalMinor,
        loanInterestRateBps = loanInterestRateBps,
        loanEmiAmountMinor = loanEmiAmountMinor,
        loanEmiDay = loanEmiDay,
        loanKind = loanKind,
        customAccountTypeId = customAccountTypeId,
    )

    fun IgnoredAccountReferenceEntity.toDomain(): IgnoredAccountReference = IgnoredAccountReference(
        id = id,
        canonicalInstitutionKey = canonicalInstitutionKey,
        maskedNumber = maskedNumber,
        accountType = accountType,
        createdAtEpochMs = createdAtEpochMs,
    )

    fun IgnoredAccountReference.toEntity(): IgnoredAccountReferenceEntity = IgnoredAccountReferenceEntity(
        id = id,
        canonicalInstitutionKey = canonicalInstitutionKey,
        maskedNumber = maskedNumber,
        accountType = accountType,
        createdAtEpochMs = createdAtEpochMs,
    )

    fun TransactionCategoryEntity.toDomain(): TransactionCategory = TransactionCategory(
        id = id,
        name = name,
        parentCategoryId = parentCategoryId,
        kind = kind,
        iconKey = iconKey,
        colorToken = colorToken,
        isSystemDefault = isSystemDefault,
        isArchived = isArchived,
        sortOrder = sortOrder,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun TransactionCategory.toEntity(): TransactionCategoryEntity = TransactionCategoryEntity(
        id = id,
        name = name,
        parentCategoryId = parentCategoryId,
        kind = kind,
        iconKey = iconKey,
        colorToken = colorToken,
        isSystemDefault = isSystemDefault,
        isArchived = isArchived,
        sortOrder = sortOrder,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun MerchantEntity.toDomain(): Merchant = Merchant(
        id = id,
        canonicalName = canonicalName,
        defaultCategoryId = defaultCategoryId,
        isSeeded = isSeeded,
        isAggregator = isAggregator,
        isPersonalContact = isPersonalContact,
        isSubscriptionCandidate = isSubscriptionCandidate,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun Merchant.toEntity(): MerchantEntity = MerchantEntity(
        id = id,
        canonicalName = canonicalName,
        defaultCategoryId = defaultCategoryId,
        isSeeded = isSeeded,
        isAggregator = isAggregator,
        isPersonalContact = isPersonalContact,
        isSubscriptionCandidate = isSubscriptionCandidate,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun MerchantAliasEntity.toDomain(): MerchantAlias = MerchantAlias(
        id = id,
        merchantId = merchantId,
        rawAlias = rawAlias,
        normalizedAlias = normalizedAlias,
        matchType = matchType,
        source = source,
        createdAtEpochMs = createdAtEpochMs,
    )

    fun MerchantAlias.toEntity(): MerchantAliasEntity = MerchantAliasEntity(
        id = id,
        merchantId = merchantId,
        rawAlias = rawAlias,
        normalizedAlias = normalizedAlias,
        matchType = matchType,
        source = source,
        createdAtEpochMs = createdAtEpochMs,
    )

    fun MerchantRuleEntity.toDomain(): MerchantRule = MerchantRule(
        id = id,
        ruleName = ruleName,
        matchField = matchField,
        matchOperator = matchOperator,
        matchPattern = matchPattern,
        targetMerchantId = targetMerchantId,
        targetCategoryId = targetCategoryId,
        targetTransactionType = targetTransactionType,
        minAmountMinor = minAmountMinor,
        maxAmountMinor = maxAmountMinor,
        priority = priority,
        isEnabled = isEnabled,
        isUserCreated = isUserCreated,
        hitCount = hitCount,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun MerchantRule.toEntity(): MerchantRuleEntity = MerchantRuleEntity(
        id = id,
        ruleName = ruleName,
        matchField = matchField,
        matchOperator = matchOperator,
        matchPattern = matchPattern,
        targetMerchantId = targetMerchantId,
        targetCategoryId = targetCategoryId,
        targetTransactionType = targetTransactionType,
        minAmountMinor = minAmountMinor,
        maxAmountMinor = maxAmountMinor,
        priority = priority,
        isEnabled = isEnabled,
        isUserCreated = isUserCreated,
        hitCount = hitCount,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun SmsMessageEntity.toDomain(): SmsMessageRecord = SmsMessageRecord(
        id = id,
        androidSmsId = androidSmsId,
        senderAddress = senderAddress,
        maskedAccountSuffix = maskedAccountSuffix,
        receivedAtEpochMs = receivedAtEpochMs,
        receivedMinuteBucket = receivedMinuteBucket,
        bodySha256 = bodySha256,
        redactedSnippet = redactedSnippet,
        retentionState = retentionState,
        classificationOutcome = classificationOutcome,
        createdAtEpochMs = createdAtEpochMs,
        messageCategory = messageCategory,
        sourceChannel = sourceChannel,
    )

    fun SmsMessageRecord.toEntity(): SmsMessageEntity = SmsMessageEntity(
        id = id,
        androidSmsId = androidSmsId,
        senderAddress = senderAddress,
        maskedAccountSuffix = maskedAccountSuffix,
        receivedAtEpochMs = receivedAtEpochMs,
        receivedMinuteBucket = receivedMinuteBucket,
        bodySha256 = bodySha256,
        redactedSnippet = redactedSnippet,
        retentionState = retentionState,
        classificationOutcome = classificationOutcome,
        createdAtEpochMs = createdAtEpochMs,
        messageCategory = messageCategory,
        sourceChannel = sourceChannel,
    )

    fun SmsProcessingHistoryEntity.toDomain(): SmsProcessingHistoryRecord = SmsProcessingHistoryRecord(
        id = id,
        smsMessageId = smsMessageId,
        processingRunId = processingRunId,
        triggerSource = triggerSource,
        parserRuleId = parserRuleId,
        parserVersion = parserVersion,
        status = status,
        extractedTxnCount = extractedTxnCount,
        confidenceScore = confidenceScore,
        errorCode = errorCode,
        processedAtEpochMs = processedAtEpochMs,
    )

    fun SmsProcessingHistoryRecord.toEntity(): SmsProcessingHistoryEntity = SmsProcessingHistoryEntity(
        id = id,
        smsMessageId = smsMessageId,
        processingRunId = processingRunId,
        triggerSource = triggerSource,
        parserRuleId = parserRuleId,
        parserVersion = parserVersion,
        status = status,
        extractedTxnCount = extractedTxnCount,
        confidenceScore = confidenceScore,
        errorCode = errorCode,
        processedAtEpochMs = processedAtEpochMs,
    )

    fun TransactionEntity.toDomain(): FinancialTransaction = FinancialTransaction(
        id = id,
        amountMinor = amountMinor,
        currency = currencyCode,
        transactionType = transactionType,
        direction = direction,
        occurredAtEpochMs = occurredAtEpochMs,
        localDate = localDate,
        accountId = accountId,
        counterpartyAccountId = counterpartyAccountId,
        merchantId = merchantId,
        rawMerchantText = rawMerchantText,
        recipientName = recipientName,
        recipientUpiVpa = recipientUpiVpa,
        categoryId = categoryId,
        description = description,
        referenceNumber = referenceNumber,
        sourceSmsId = sourceSmsId,
        sourceAppCode = sourceAppCode,
        sourceType = sourceType,
        confidenceLevel = confidenceLevel,
        confidenceScore = confidenceScore,
        verificationStatus = verificationStatus,
        linkedTransactionId = linkedTransactionId,
        subscriptionId = subscriptionId,
        dedupFingerprint = dedupFingerprint,
        isExcludedFromTotals = isExcludedFromTotals,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
        counterpartyName = counterpartyName,
        matchedContactName = matchedContactName,
        upiNarration = upiNarration,
        userNote = userNote,
        principalMinor = principalMinor,
        interestMinor = interestMinor,
        detectedAccountHint = detectedAccountHint,
        messageCategory = messageCategory,
    )

    fun FinancialTransaction.toEntity(): TransactionEntity = TransactionEntity(
        id = id,
        amountMinor = amountMinor,
        currencyCode = currency,
        transactionType = transactionType,
        direction = direction,
        occurredAtEpochMs = occurredAtEpochMs,
        localDate = localDate,
        accountId = accountId,
        counterpartyAccountId = counterpartyAccountId,
        merchantId = merchantId,
        rawMerchantText = rawMerchantText,
        recipientName = recipientName,
        recipientUpiVpa = recipientUpiVpa,
        categoryId = categoryId,
        description = description,
        referenceNumber = referenceNumber,
        sourceSmsId = sourceSmsId,
        sourceAppCode = sourceAppCode,
        sourceType = sourceType,
        confidenceLevel = confidenceLevel,
        confidenceScore = confidenceScore,
        verificationStatus = verificationStatus,
        linkedTransactionId = linkedTransactionId,
        subscriptionId = subscriptionId,
        dedupFingerprint = dedupFingerprint,
        isExcludedFromTotals = isExcludedFromTotals,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
        counterpartyName = counterpartyName,
        matchedContactName = matchedContactName,
        upiNarration = upiNarration,
        userNote = userNote,
        principalMinor = principalMinor,
        interestMinor = interestMinor,
        detectedAccountHint = detectedAccountHint,
        messageCategory = messageCategory,
    )

    fun PendingClarificationEntity.toDomain(): PendingClarification = PendingClarification(
        id = id,
        transactionId = transactionId,
        promptReason = promptReason,
        suggestedCategoryIds = decodeStringList(suggestedCategoryIdsJson),
        status = status,
        interactionChannel = interactionChannel,
        snoozeUntilEpochMs = snoozeUntilEpochMs,
        promptCount = promptCount,
        lastPromptedAtEpochMs = lastPromptedAtEpochMs,
        resolvedAtEpochMs = resolvedAtEpochMs,
        createdAtEpochMs = createdAtEpochMs,
    )

    fun PendingClarification.toEntity(): PendingClarificationEntity = PendingClarificationEntity(
        id = id,
        transactionId = transactionId,
        promptReason = promptReason,
        suggestedCategoryIdsJson = encodeStringList(suggestedCategoryIds),
        status = status,
        interactionChannel = interactionChannel,
        snoozeUntilEpochMs = snoozeUntilEpochMs,
        promptCount = promptCount,
        lastPromptedAtEpochMs = lastPromptedAtEpochMs,
        resolvedAtEpochMs = resolvedAtEpochMs,
        createdAtEpochMs = createdAtEpochMs,
    )

    fun SubscriptionEntity.toDomain(): Subscription = Subscription(
        id = id,
        name = name,
        merchantId = merchantId,
        categoryId = categoryId,
        accountId = accountId,
        amountMinor = amountMinor,
        currency = currencyCode,
        billingCycle = billingCycle,
        customIntervalDays = customIntervalDays,
        status = status,
        startDateLocal = startDateLocal,
        nextDueDateLocal = nextDueDateLocal,
        lastChargedAtEpochMs = lastChargedAtEpochMs,
        reminderDaysBefore = reminderDaysBefore,
        remindersEnabled = remindersEnabled,
        isAutoDetected = isAutoDetected,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun Subscription.toEntity(): SubscriptionEntity = SubscriptionEntity(
        id = id,
        name = name,
        merchantId = merchantId,
        categoryId = categoryId,
        accountId = accountId,
        amountMinor = amountMinor,
        currencyCode = currency,
        billingCycle = billingCycle,
        customIntervalDays = customIntervalDays,
        status = status,
        startDateLocal = startDateLocal,
        nextDueDateLocal = nextDueDateLocal,
        lastChargedAtEpochMs = lastChargedAtEpochMs,
        reminderDaysBefore = reminderDaysBefore,
        remindersEnabled = remindersEnabled,
        isAutoDetected = isAutoDetected,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun RecurringPaymentPatternEntity.toDomain(): RecurringPaymentPattern = RecurringPaymentPattern(
        id = id,
        clusterKey = clusterKey,
        merchantId = merchantId,
        normalizedDescriptor = normalizedDescriptor,
        accountId = accountId,
        detectedCadence = detectedCadence,
        intervalDaysMedian = intervalDaysMedian,
        intervalJitterDays = intervalJitterDays,
        expectedAmountMinor = expectedAmountMinor,
        amountToleranceBps = amountToleranceBps,
        occurrenceCount = occurrenceCount,
        sampleTransactionIds = decodeStringList(sampleTransactionIdsJson),
        firstSeenAtEpochMs = firstSeenAtEpochMs,
        lastSeenAtEpochMs = lastSeenAtEpochMs,
        nextExpectedDateLocal = nextExpectedDateLocal,
        approvalStatus = approvalStatus,
        promotedSubscriptionId = promotedSubscriptionId,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun RecurringPaymentPattern.toEntity(): RecurringPaymentPatternEntity = RecurringPaymentPatternEntity(
        id = id,
        clusterKey = clusterKey,
        merchantId = merchantId,
        normalizedDescriptor = normalizedDescriptor,
        accountId = accountId,
        detectedCadence = detectedCadence,
        intervalDaysMedian = intervalDaysMedian,
        intervalJitterDays = intervalJitterDays,
        expectedAmountMinor = expectedAmountMinor,
        amountToleranceBps = amountToleranceBps,
        occurrenceCount = occurrenceCount,
        sampleTransactionIdsJson = encodeStringList(sampleTransactionIds),
        firstSeenAtEpochMs = firstSeenAtEpochMs,
        lastSeenAtEpochMs = lastSeenAtEpochMs,
        nextExpectedDateLocal = nextExpectedDateLocal,
        approvalStatus = approvalStatus,
        promotedSubscriptionId = promotedSubscriptionId,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun BudgetEntity.toDomain(): Budget = Budget(
        id = id,
        name = name,
        categoryId = categoryId,
        periodType = periodType,
        periodKey = periodKey,
        isRecurringTemplate = isRecurringTemplate,
        limitAmountMinor = limitAmountMinor,
        currency = currencyCode,
        warningThresholdPct = warningThresholdPct,
        alertsEnabled = alertsEnabled,
        isActive = isActive,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun Budget.toEntity(): BudgetEntity = BudgetEntity(
        id = id,
        name = name,
        categoryId = categoryId,
        periodType = periodType,
        periodKey = periodKey,
        isRecurringTemplate = isRecurringTemplate,
        limitAmountMinor = limitAmountMinor,
        currencyCode = currency,
        warningThresholdPct = warningThresholdPct,
        alertsEnabled = alertsEnabled,
        isActive = isActive,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun FinancialGoalEntity.toDomain(): FinancialGoal = FinancialGoal(
        id = id,
        name = name,
        targetAmountMinor = targetAmountMinor,
        currentAmountMinor = currentAmountMinor,
        currency = currencyCode,
        linkedAccountId = linkedAccountId,
        targetDateLocal = targetDateLocal,
        status = status,
        iconKey = iconKey,
        colorToken = colorToken,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun FinancialGoal.toEntity(): FinancialGoalEntity = FinancialGoalEntity(
        id = id,
        name = name,
        targetAmountMinor = targetAmountMinor,
        currentAmountMinor = currentAmountMinor,
        currencyCode = currency,
        linkedAccountId = linkedAccountId,
        targetDateLocal = targetDateLocal,
        status = status,
        iconKey = iconKey,
        colorToken = colorToken,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun FinancialObligationEntity.toDomain(): FinancialObligation = FinancialObligation(
        id = id,
        title = title,
        kind = kind,
        status = status,
        amountMinor = amountMinor,
        currency = currencyCode,
        dueDateLocal = dueDateLocal,
        accountId = accountId,
        linkedTransactionId = linkedTransactionId,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
        paidAtEpochMs = paidAtEpochMs,
    )

    fun FinancialObligation.toEntity(): FinancialObligationEntity = FinancialObligationEntity(
        id = id,
        title = title,
        kind = kind,
        status = status,
        amountMinor = amountMinor,
        currencyCode = currency,
        dueDateLocal = dueDateLocal,
        accountId = accountId,
        linkedTransactionId = linkedTransactionId,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
        paidAtEpochMs = paidAtEpochMs,
    )

    fun BalanceSnapshotEntity.toDomain(): BalanceSnapshot = BalanceSnapshot(
        id = id,
        accountId = accountId,
        reportedBalanceMinor = reportedBalanceMinor,
        calculatedBalanceAtTimeMinor = calculatedBalanceAtTimeMinor,
        discrepancyMinor = discrepancyMinor,
        currency = currencyCode,
        source = source,
        sourceSmsId = sourceSmsId,
        recordedAtEpochMs = recordedAtEpochMs,
    )

    fun BalanceSnapshot.toEntity(): BalanceSnapshotEntity = BalanceSnapshotEntity(
        id = id,
        accountId = accountId,
        reportedBalanceMinor = reportedBalanceMinor,
        calculatedBalanceAtTimeMinor = calculatedBalanceAtTimeMinor,
        discrepancyMinor = discrepancyMinor,
        currencyCode = currency,
        source = source,
        sourceSmsId = sourceSmsId,
        recordedAtEpochMs = recordedAtEpochMs,
    )

    fun BackupMetadataEntity.toDomain(): BackupMetadataRecord = BackupMetadataRecord(
        id = id,
        operationType = operationType,
        formatVersion = formatVersion,
        fileDisplayName = fileDisplayName,
        fileSha256 = fileSha256,
        kdfParamsJson = kdfParamsJson,
        includesSmsHistory = includesSmsHistory,
        recordCountSummaryJson = recordCountSummaryJson,
        verificationStatus = verificationStatus,
        createdAtEpochMs = createdAtEpochMs,
    )

    fun BackupMetadataRecord.toEntity(): BackupMetadataEntity = BackupMetadataEntity(
        id = id,
        operationType = operationType,
        formatVersion = formatVersion,
        fileDisplayName = fileDisplayName,
        fileSha256 = fileSha256,
        kdfParamsJson = kdfParamsJson,
        includesSmsHistory = includesSmsHistory,
        recordCountSummaryJson = recordCountSummaryJson,
        verificationStatus = verificationStatus,
        createdAtEpochMs = createdAtEpochMs,
    )

    fun CustomAccountTypeEntity.toDomain(): CustomAccountType = CustomAccountType(
        id = id,
        name = name,
        accountGroup = accountGroup,
        assetLiabilityKind = assetLiabilityKind,
        isPaymentSourceEligible = isPaymentSourceEligible,
        iconKey = iconKey,
        colorToken = colorToken,
        parentTypeId = parentTypeId,
        isSystemDefault = isSystemDefault,
        isArchived = isArchived,
        sortOrder = sortOrder,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun CustomAccountType.toEntity(): CustomAccountTypeEntity = CustomAccountTypeEntity(
        id = id,
        name = name,
        accountGroup = accountGroup,
        assetLiabilityKind = assetLiabilityKind,
        isPaymentSourceEligible = isPaymentSourceEligible,
        iconKey = iconKey,
        colorToken = colorToken,
        parentTypeId = parentTypeId,
        isSystemDefault = isSystemDefault,
        isArchived = isArchived,
        sortOrder = sortOrder,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun DepositTermsEntity.toDomain(): DepositTerms = DepositTerms(
        accountId = accountId,
        principalMinor = principalMinor,
        interestRateBps = interestRateBps,
        startDateLocal = startDateLocal,
        maturityDateLocal = maturityDateLocal,
        compounding = compounding,
        rdInstallmentMinor = rdInstallmentMinor,
        bankName = bankName,
        notes = notes,
        currency = currencyCode,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun DepositTerms.toEntity(): DepositTermsEntity = DepositTermsEntity(
        accountId = accountId,
        principalMinor = principalMinor,
        interestRateBps = interestRateBps,
        startDateLocal = startDateLocal,
        maturityDateLocal = maturityDateLocal,
        compounding = compounding,
        rdInstallmentMinor = rdInstallmentMinor,
        bankName = bankName,
        notes = notes,
        currencyCode = currency,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun RetirementSchemeDetailsEntity.toDomain(): RetirementSchemeDetails = RetirementSchemeDetails(
        accountId = accountId,
        schemeAccountNumber = schemeAccountNumber,
        employerName = employerName,
        contributionDay = contributionDay,
        notes = notes,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun RetirementSchemeDetails.toEntity(): RetirementSchemeDetailsEntity = RetirementSchemeDetailsEntity(
        accountId = accountId,
        schemeAccountNumber = schemeAccountNumber,
        employerName = employerName,
        contributionDay = contributionDay,
        notes = notes,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun InvestmentHoldingEntity.toDomain(): InvestmentHolding = InvestmentHolding(
        id = id,
        accountId = accountId,
        instrumentKind = instrumentKind,
        displayName = displayName,
        symbolOrIsin = symbolOrIsin,
        folioOrDematRef = folioOrDematRef,
        quantityMicro = quantityMicro,
        costBasisMinor = costBasisMinor,
        currency = currencyCode,
        isArchived = isArchived,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun InvestmentHolding.toEntity(): InvestmentHoldingEntity = InvestmentHoldingEntity(
        id = id,
        accountId = accountId,
        instrumentKind = instrumentKind,
        displayName = displayName,
        symbolOrIsin = symbolOrIsin,
        folioOrDematRef = folioOrDematRef,
        quantityMicro = quantityMicro,
        costBasisMinor = costBasisMinor,
        currencyCode = currency,
        isArchived = isArchived,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun HoldingValuationEntity.toDomain(): HoldingValuation = HoldingValuation(
        id = id,
        holdingId = holdingId,
        asOfEpochMs = asOfEpochMs,
        valueMinor = valueMinor,
        unitPriceMinor = unitPriceMinor,
        source = source,
        notes = notes,
        currency = currencyCode,
        recordedAtEpochMs = recordedAtEpochMs,
    )

    fun HoldingValuation.toEntity(): HoldingValuationEntity = HoldingValuationEntity(
        id = id,
        holdingId = holdingId,
        asOfEpochMs = asOfEpochMs,
        valueMinor = valueMinor,
        unitPriceMinor = unitPriceMinor,
        source = source,
        notes = notes,
        currencyCode = currency,
        recordedAtEpochMs = recordedAtEpochMs,
    )

    fun SipScheduleEntity.toDomain(): SipSchedule = SipSchedule(
        id = id,
        accountId = accountId,
        holdingId = holdingId,
        amountMinor = amountMinor,
        currency = currencyCode,
        cadence = cadence,
        dayOfPeriod = dayOfPeriod,
        nextDueDateLocal = nextDueDateLocal,
        status = status,
        fundingAccountId = fundingAccountId,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun SipSchedule.toEntity(): SipScheduleEntity = SipScheduleEntity(
        id = id,
        accountId = accountId,
        holdingId = holdingId,
        amountMinor = amountMinor,
        currencyCode = currency,
        cadence = cadence,
        dayOfPeriod = dayOfPeriod,
        nextDueDateLocal = nextDueDateLocal,
        status = status,
        fundingAccountId = fundingAccountId,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun FnoPositionEntity.toDomain(): FnoPosition = FnoPosition(
        id = id,
        accountId = accountId,
        underlyingSymbol = underlyingSymbol,
        instrumentLabel = instrumentLabel,
        quantity = quantity,
        averagePriceMinor = averagePriceMinor,
        marginBlockedMinor = marginBlockedMinor,
        status = status,
        currency = currencyCode,
        openedAtEpochMs = openedAtEpochMs,
        closedAtEpochMs = closedAtEpochMs,
        notes = notes,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun FnoPosition.toEntity(): FnoPositionEntity = FnoPositionEntity(
        id = id,
        accountId = accountId,
        underlyingSymbol = underlyingSymbol,
        instrumentLabel = instrumentLabel,
        quantity = quantity,
        averagePriceMinor = averagePriceMinor,
        marginBlockedMinor = marginBlockedMinor,
        status = status,
        currencyCode = currency,
        openedAtEpochMs = openedAtEpochMs,
        closedAtEpochMs = closedAtEpochMs,
        notes = notes,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    fun FnoTradeEntity.toDomain(): FnoTrade = FnoTrade(
        id = id,
        accountId = accountId,
        positionId = positionId,
        tradeSide = tradeSide,
        underlyingSymbol = underlyingSymbol,
        instrumentLabel = instrumentLabel,
        quantity = quantity,
        priceMinor = priceMinor,
        brokerageMinor = brokerageMinor,
        chargesMinor = chargesMinor,
        realizedPnlMinor = realizedPnlMinor,
        tradedAtEpochMs = tradedAtEpochMs,
        currency = currencyCode,
        linkedTransactionId = linkedTransactionId,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
    )

    fun FnoTrade.toEntity(): FnoTradeEntity = FnoTradeEntity(
        id = id,
        accountId = accountId,
        positionId = positionId,
        tradeSide = tradeSide,
        underlyingSymbol = underlyingSymbol,
        instrumentLabel = instrumentLabel,
        quantity = quantity,
        priceMinor = priceMinor,
        brokerageMinor = brokerageMinor,
        chargesMinor = chargesMinor,
        realizedPnlMinor = realizedPnlMinor,
        tradedAtEpochMs = tradedAtEpochMs,
        currencyCode = currency,
        linkedTransactionId = linkedTransactionId,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
    )
}
