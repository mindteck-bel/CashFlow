package com.cashflow.core.intelligence

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.IgnoredAccountReference
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.sms.SmsSenderClassifier

/**
 * Coarse compatibility class used when matching an incoming financial alert against owned accounts:
 * - Bank asset variants (`BANK`, `SAVINGS`, `SALARY`, `UPI_LINKED`) are mutually compatible so a
 *   user's `SALARY` account ••••4821 matches SMS alerts parsed as `SAVINGS` / `BANK` ••••4821.
 * - `CREDIT_CARD`, `LOAN`, `WALLET`, `CASH`, and `CUSTOM` only match their own class.
 */
enum class AccountMatchClass {
    BANK,
    CREDIT_CARD,
    LOAN,
    WALLET,
    MEAL_BENEFIT,
    CASH,
    CUSTOM,
}

enum class AccountMatchTier {
    EXACT_INSTITUTION_AND_MASK,
    UNIQUE_MASK_IN_CLASS,
    UNIQUE_INSTITUTION_IN_CLASS,
}

data class DetectedAccountReference(
    val institutionName: String?,
    val canonicalInstitutionKey: String?,
    val maskedNumber: String?,
    val accountType: AccountType,
    val displayHint: String,
)

sealed interface AccountResolutionResult {
    data class MatchedConfirmed(
        val account: Account,
        val matchTier: AccountMatchTier,
    ) : AccountResolutionResult

    data class SuppressedIgnored(
        val ignoredReference: IgnoredAccountReference,
        val reference: DetectedAccountReference,
    ) : AccountResolutionResult

    data class UnconfirmedNeedsStaging(
        val reference: DetectedAccountReference,
    ) : AccountResolutionResult
}

/**
 * Deterministic, pure-Kotlin account identity resolver that eliminates duplicate auto-created
 * accounts and guarantees unverified SMS/notification references never silently pollute the user's
 * owned account list or net worth.
 *
 * Matching hierarchy against active `CONFIRMED` accounts:
 * 1. Exact `(canonicalInstitutionKey, exact4DigitMask, compatibleAccountClass)`.
 * 2. Unique exact 4-digit mask in `compatibleAccountClass` (handles accounts created without bank name).
 * 3. Unique `canonicalInstitutionKey` in `compatibleAccountClass` ONLY when alert omits mask AND user
 *    has exactly one confirmed account of that institution + class.
 * 4. Check `ignored_account_references` -> suppress cleanly if marked "Not my account".
 * 5. Otherwise stage in deterministic hidden `acc_unassigned_inbox` (`UNASSIGNED_SYSTEM`) with
 *    `ClarificationPromptReason.CONFIRM_ACCOUNT_OWNERSHIP`.
 */
object AccountIdentityResolver {

    const val UNASSIGNED_STAGING_ACCOUNT_ID = "acc_unassigned_inbox"
    const val UNASSIGNED_STAGING_ACCOUNT_NAME = "Unconfirmed Account"

    private val HINT_PARSE_REGEX = Regex(
        """^(.*?)(?:\s*•{2,4}(\d{3,4}))?(?:\s*\(([^)]+)\))?$""",
    )

    fun AccountType.matchClass(): AccountMatchClass = when (this) {
        AccountType.BANK,
        AccountType.SAVINGS,
        AccountType.SALARY,
        AccountType.CURRENT,
        AccountType.FIXED_DEPOSIT,
        AccountType.RECURRING_DEPOSIT,
        AccountType.UPI_LINKED,
        -> AccountMatchClass.BANK
        AccountType.CREDIT_CARD -> AccountMatchClass.CREDIT_CARD
        AccountType.LOAN,
        AccountType.OTHER_BORROWING,
        -> AccountMatchClass.LOAN
        AccountType.WALLET -> AccountMatchClass.WALLET
        AccountType.MEAL_BENEFIT -> AccountMatchClass.MEAL_BENEFIT
        AccountType.CASH -> AccountMatchClass.CASH
        AccountType.EPF,
        AccountType.VPF,
        AccountType.PPF,
        AccountType.NPS,
        AccountType.APY,
        AccountType.SSY,
        AccountType.OTHER_PENSION,
        AccountType.MUTUAL_FUND,
        AccountType.BROKERAGE,
        AccountType.BOND,
        AccountType.SGB,
        AccountType.GOLD,
        AccountType.FNO_DERIVATIVES,
        AccountType.OTHER_INVESTMENT,
        AccountType.CUSTOM,
        -> AccountMatchClass.CUSTOM
    }

    fun normalizeMask(rawMask: String?): String? {
        if (rawMask.isNullOrBlank()) return null
        val digits = rawMask.filter { it.isDigit() }
        if (digits.length < 3) return null
        return digits.takeLast(4)
    }

    fun canonicalKeyForAccount(account: Account): String? =
        account.canonicalInstitutionKey?.takeIf { it.isNotBlank() }
            ?: SmsSenderClassifier.canonicalizeInstitutionKey(account.institutionName)
            ?: SmsSenderClassifier.canonicalizeInstitutionKey(account.name)

    fun buildDetectedAccountHint(
        institutionName: String?,
        maskedNumber: String?,
        accountType: AccountType,
    ): String {
        val bank = institutionName?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown Institution"
        val mask = normalizeMask(maskedNumber)
        val typeLabel = when {
            accountType.isBankAccount || accountType.isDeposit -> "Bank"
            accountType == AccountType.CREDIT_CARD -> "Credit Card"
            accountType.isLiability -> "Loan"
            accountType == AccountType.WALLET -> "Wallet"
            accountType == AccountType.MEAL_BENEFIT -> "Meal / Benefit Card"
            accountType == AccountType.CASH -> "Cash"
            accountType.isRetirement -> "Retirement"
            accountType.isInvestment -> "Investment"
            else -> "Account"
        }
        return buildString {
            append(bank)
            if (mask != null) append(" ••••$mask")
            append(" ($typeLabel)")
        }
    }

    fun parseDetectedAccountHint(hint: String?): DetectedAccountReference? {
        val raw = hint?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = HINT_PARSE_REGEX.matchEntire(raw) ?: return DetectedAccountReference(
            institutionName = raw,
            canonicalInstitutionKey = SmsSenderClassifier.canonicalizeInstitutionKey(raw),
            maskedNumber = null,
            accountType = AccountType.BANK,
            displayHint = raw,
        )
        val bankRaw = match.groupValues[1].trim().takeIf { it.isNotEmpty() && !it.equals("Unknown Institution", ignoreCase = true) }
        val maskRaw = match.groupValues[2].trim().takeIf { it.isNotEmpty() }
        val typeRaw = match.groupValues[3].trim().lowercase()
        val accountType = when {
            typeRaw.contains("meal") || typeRaw.contains("food") || typeRaw.contains("benefit") || typeRaw.contains("prepaid") ->
                AccountType.MEAL_BENEFIT
            typeRaw.contains("credit") || typeRaw.contains("card") -> AccountType.CREDIT_CARD
            typeRaw.contains("loan") -> AccountType.LOAN
            typeRaw.contains("wallet") -> AccountType.WALLET
            typeRaw.contains("cash") -> AccountType.CASH
            typeRaw.contains("salary") -> AccountType.SALARY
            typeRaw.contains("savings") -> AccountType.SAVINGS
            else -> AccountType.BANK
        }
        return DetectedAccountReference(
            institutionName = bankRaw,
            canonicalInstitutionKey = SmsSenderClassifier.canonicalizeInstitutionKey(bankRaw),
            maskedNumber = normalizeMask(maskRaw),
            accountType = accountType,
            displayHint = raw,
        )
    }

    fun createUnassignedStagingAccount(
        currency: CurrencyCode = CurrencyCode.INR,
        nowEpochMs: Long,
    ): Account = Account(
        id = UNASSIGNED_STAGING_ACCOUNT_ID,
        name = UNASSIGNED_STAGING_ACCOUNT_NAME,
        accountType = AccountType.BANK,
        institutionName = null,
        canonicalInstitutionKey = null,
        maskedNumber = null,
        currency = currency,
        openingBalanceMinor = 0L,
        calculatedBalanceMinor = 0L,
        ownershipStatus = AccountOwnershipStatus.UNASSIGNED_SYSTEM,
        isAutoCreated = true,
        isArchived = false,
        createdAtEpochMs = nowEpochMs,
        updatedAtEpochMs = nowEpochMs,
    )

    fun resolve(
        institutionName: String?,
        canonicalInstitutionKey: String?,
        maskedSuffix: String?,
        accountTypeHint: AccountType,
        accounts: Collection<Account>,
        ignoredReferences: Collection<IgnoredAccountReference> = emptyList(),
    ): AccountResolutionResult {
        val cleanInst = institutionName?.trim()?.takeIf { it.isNotEmpty() }
        val canonicalKey = canonicalInstitutionKey?.trim()?.takeIf { it.isNotEmpty() }
            ?: SmsSenderClassifier.canonicalizeInstitutionKey(cleanInst)
        val cleanMask = normalizeMask(maskedSuffix)
        val targetClass = accountTypeHint.matchClass()

        val reference = DetectedAccountReference(
            institutionName = cleanInst,
            canonicalInstitutionKey = canonicalKey,
            maskedNumber = cleanMask,
            accountType = accountTypeHint,
            displayHint = buildDetectedAccountHint(cleanInst, cleanMask, accountTypeHint),
        )

        val confirmedCompatible = accounts.filter { acc ->
            !acc.isArchived &&
                acc.ownershipStatus == AccountOwnershipStatus.CONFIRMED &&
                acc.accountType.matchClass() == targetClass
        }

        // Tier 1: Exact (canonicalInstitutionKey, exact4DigitMask, compatibleAccountClass)
        if (canonicalKey != null && cleanMask != null) {
            val tier1 = confirmedCompatible.firstOrNull { acc ->
                normalizeMask(acc.maskedNumber) == cleanMask &&
                    canonicalKeyForAccount(acc) == canonicalKey
            }
            if (tier1 != null) {
                return AccountResolutionResult.MatchedConfirmed(tier1, AccountMatchTier.EXACT_INSTITUTION_AND_MASK)
            }
        }

        // Tier 2: Unique exact 4-digit mask in compatibleAccountClass (handles blank institution name)
        if (cleanMask != null) {
            val maskMatches = confirmedCompatible.filter { acc ->
                normalizeMask(acc.maskedNumber) == cleanMask &&
                    (canonicalKey == null || canonicalKeyForAccount(acc) == null || canonicalKeyForAccount(acc) == canonicalKey)
            }
            if (maskMatches.size == 1) {
                return AccountResolutionResult.MatchedConfirmed(maskMatches.first(), AccountMatchTier.UNIQUE_MASK_IN_CLASS)
            }
        }

        // Tier 3: Unique canonicalInstitutionKey in compatibleAccountClass ONLY when SMS omits mask
        if (cleanMask == null && canonicalKey != null) {
            val instMatches = confirmedCompatible.filter { acc ->
                canonicalKeyForAccount(acc) == canonicalKey
            }
            if (instMatches.size == 1) {
                return AccountResolutionResult.MatchedConfirmed(
                    instMatches.first(),
                    AccountMatchTier.UNIQUE_INSTITUTION_IN_CLASS,
                )
            }
        }

        // Tier 3b: Generic Meal / Benefit / Prepaid Card fallback when an institution+mask alert
        // used a generic card/bank wording (e.g. "HDFC Card XX1234" without saying "meal") and the
        // user already confirmed a MEAL_BENEFIT account with that exact institution + 4-digit mask.
        if (cleanMask != null && targetClass != AccountMatchClass.MEAL_BENEFIT) {
            val mealMatches = accounts.filter { acc ->
                !acc.isArchived &&
                    acc.ownershipStatus == AccountOwnershipStatus.CONFIRMED &&
                    acc.accountType == AccountType.MEAL_BENEFIT &&
                    normalizeMask(acc.maskedNumber) == cleanMask &&
                    (canonicalKey == null || canonicalKeyForAccount(acc) == null || canonicalKeyForAccount(acc) == canonicalKey)
            }
            if (mealMatches.size == 1) {
                return AccountResolutionResult.MatchedConfirmed(
                    mealMatches.first(),
                    AccountMatchTier.EXACT_INSTITUTION_AND_MASK,
                )
            }
        }

        // Tier 4: Ignored account reference check ("Not my account")
        val matchedIgnored = ignoredReferences.firstOrNull { ignored ->
            val sameClass = ignored.accountType.matchClass() == targetClass
            val ignoredMask = normalizeMask(ignored.maskedNumber)
            val ignoredKey = ignored.canonicalInstitutionKey?.takeIf { it.isNotBlank() }
            when {
                cleanMask != null && ignoredMask != null ->
                    sameClass && ignoredMask == cleanMask &&
                        (ignoredKey == null || canonicalKey == null || ignoredKey == canonicalKey)
                cleanMask == null && ignoredMask == null && canonicalKey != null && ignoredKey != null ->
                    sameClass && ignoredKey == canonicalKey
                else -> false
            }
        }
        if (matchedIgnored != null) {
            return AccountResolutionResult.SuppressedIgnored(matchedIgnored, reference)
        }

        // Tier 5: Never auto-create an unverified owned account — stage for explicit ownership confirmation
        return AccountResolutionResult.UnconfirmedNeedsStaging(reference)
    }
}
