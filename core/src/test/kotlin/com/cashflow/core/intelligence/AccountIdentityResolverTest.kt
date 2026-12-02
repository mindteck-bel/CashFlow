package com.cashflow.core.intelligence

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.IgnoredAccountReference
import com.cashflow.core.sms.SmsSenderClassifier
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AccountIdentityResolverTest {

    private fun account(
        id: String,
        name: String,
        type: AccountType,
        institution: String? = null,
        canonicalKey: String? = null,
        mask: String? = null,
        ownership: AccountOwnershipStatus = AccountOwnershipStatus.CONFIRMED,
        archived: Boolean = false,
    ) = Account(
        id = id,
        name = name,
        accountType = type,
        institutionName = institution,
        canonicalInstitutionKey = canonicalKey,
        maskedNumber = mask,
        ownershipStatus = ownership,
        isArchived = archived,
        createdAtEpochMs = 1_700_000_000_000L,
        updatedAtEpochMs = 1_700_000_000_000L,
    )

    @Test
    fun `canonicalizeInstitutionKey unifies common Indian bank aliases`() {
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("HDFC")).isEqualTo("hdfc_bank")
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("HDFC Bank")).isEqualTo("hdfc_bank")
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("HDFCBK")).isEqualTo("hdfc_bank")
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("HDFC Bank MobileBanking")).isEqualTo("hdfc_bank")

        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("SBI")).isEqualTo("sbi")
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("State Bank of India")).isEqualTo("sbi")
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("SBIINB")).isEqualTo("sbi")
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("YONO SBI")).isEqualTo("sbi")
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("SBI Card")).isEqualTo("sbi_card")

        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("ICICI")).isEqualTo("icici_bank")
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("ICICI Bank")).isEqualTo("icici_bank")
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("Axis Bank")).isEqualTo("axis_bank")
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("Kotak Mahindra Bank")).isEqualTo("kotak_bank")
        assertThat(SmsSenderClassifier.canonicalizeInstitutionKey("Bajaj Finserv")).isEqualTo("bajaj_finserv")
    }

    @Test
    fun `matches HDFC Salary account when alert arrives as HDFC Bank or HDFCBK SAVINGS`() {
        val hdfcSalary = account(
            id = "acc_hdfc_salary",
            name = "HDFC Salary",
            type = AccountType.SALARY,
            institution = "HDFC",
            mask = "4821",
        )

        val res = AccountIdentityResolver.resolve(
            institutionName = "HDFC Bank",
            canonicalInstitutionKey = null,
            maskedSuffix = "XX4821",
            accountTypeHint = AccountType.SAVINGS,
            accounts = listOf(hdfcSalary),
            ignoredReferences = emptyList(),
        )

        assertThat(res).isInstanceOf(AccountResolutionResult.MatchedConfirmed::class.java)
        val matched = res as AccountResolutionResult.MatchedConfirmed
        assertThat(matched.account.id).isEqualTo("acc_hdfc_salary")
        assertThat(matched.matchTier).isEqualTo(AccountMatchTier.EXACT_INSTITUTION_AND_MASK)
    }

    @Test
    fun `does not confuse credit card with bank account sharing same institution and mask`() {
        val hdfcBank = account(
            id = "acc_hdfc_bank",
            name = "HDFC Savings",
            type = AccountType.SAVINGS,
            institution = "HDFC Bank",
            mask = "4821",
        )

        val res = AccountIdentityResolver.resolve(
            institutionName = "HDFC Bank",
            canonicalInstitutionKey = null,
            maskedSuffix = "4821",
            accountTypeHint = AccountType.CREDIT_CARD,
            accounts = listOf(hdfcBank),
            ignoredReferences = emptyList(),
        )

        assertThat(res).isInstanceOf(AccountResolutionResult.UnconfirmedNeedsStaging::class.java)
        val staged = res as AccountResolutionResult.UnconfirmedNeedsStaging
        assertThat(staged.reference.accountType).isEqualTo(AccountType.CREDIT_CARD)
        assertThat(staged.reference.canonicalInstitutionKey).isEqualTo("hdfc_bank")
        assertThat(staged.reference.maskedNumber).isEqualTo("4821")
    }

    @Test
    fun `matches unique confirmed account by institution only when alert omits mask`() {
        val sbiSavings = account(
            id = "acc_sbi_1",
            name = "SBI Savings",
            type = AccountType.SAVINGS,
            institution = "State Bank of India",
            mask = "9876",
        )

        // Alert has no mask -> matches unique SBI bank account
        val noMask = AccountIdentityResolver.resolve(
            institutionName = "SBI",
            canonicalInstitutionKey = null,
            maskedSuffix = null,
            accountTypeHint = AccountType.BANK,
            accounts = listOf(sbiSavings),
            ignoredReferences = emptyList(),
        )
        assertThat(noMask).isInstanceOf(AccountResolutionResult.MatchedConfirmed::class.java)
        assertThat((noMask as AccountResolutionResult.MatchedConfirmed).matchTier)
            .isEqualTo(AccountMatchTier.UNIQUE_INSTITUTION_IN_CLASS)

        // Alert has a DIFFERENT mask -> must NOT match sbiSavings (prevents merging sibling account or beneficiary!)
        val differentMask = AccountIdentityResolver.resolve(
            institutionName = "SBI",
            canonicalInstitutionKey = null,
            maskedSuffix = "5555",
            accountTypeHint = AccountType.BANK,
            accounts = listOf(sbiSavings),
            ignoredReferences = emptyList(),
        )
        assertThat(differentMask).isInstanceOf(AccountResolutionResult.UnconfirmedNeedsStaging::class.java)
    }

    @Test
    fun `never matches archived or UNASSIGNED_SYSTEM staging account`() {
        val staging = AccountIdentityResolver.createUnassignedStagingAccount(nowEpochMs = 1_700_000_000_000L)
        val archived = account(
            id = "acc_old",
            name = "Old HDFC",
            type = AccountType.SAVINGS,
            institution = "HDFC Bank",
            mask = "4821",
            archived = true,
        )

        val res = AccountIdentityResolver.resolve(
            institutionName = "HDFC Bank",
            canonicalInstitutionKey = null,
            maskedSuffix = "4821",
            accountTypeHint = AccountType.SAVINGS,
            accounts = listOf(staging, archived),
            ignoredReferences = emptyList(),
        )

        assertThat(res).isInstanceOf(AccountResolutionResult.UnconfirmedNeedsStaging::class.java)
    }

    @Test
    fun `suppresses ignored unowned account reference`() {
        val ignored = IgnoredAccountReference(
            id = "ign_1",
            canonicalInstitutionKey = "icici_bank",
            maskedNumber = "7777",
            accountType = AccountType.BANK,
            createdAtEpochMs = 1_700_000_000_000L,
        )

        val res = AccountIdentityResolver.resolve(
            institutionName = "ICICI",
            canonicalInstitutionKey = null,
            maskedSuffix = "XX7777",
            accountTypeHint = AccountType.SAVINGS,
            accounts = emptyList(),
            ignoredReferences = listOf(ignored),
        )

        assertThat(res).isInstanceOf(AccountResolutionResult.SuppressedIgnored::class.java)
        assertThat((res as AccountResolutionResult.SuppressedIgnored).ignoredReference.id).isEqualTo("ign_1")
    }

    @Test
    fun `detectedAccountHint builds and parses cleanly`() {
        val hint = AccountIdentityResolver.buildDetectedAccountHint(
            institutionName = "Axis Bank",
            maskedNumber = "3344",
            accountType = AccountType.CREDIT_CARD,
        )
        val parsed = AccountIdentityResolver.parseDetectedAccountHint(hint)
        assertThat(parsed).isNotNull()
        assertThat(parsed!!.institutionName).isEqualTo("Axis Bank")
        assertThat(parsed.canonicalInstitutionKey).isEqualTo("axis_bank")
        assertThat(parsed.maskedNumber).isEqualTo("3344")
        assertThat(parsed.accountType).isEqualTo(AccountType.CREDIT_CARD)
    }

    @Test
    fun `resolves generic bank card alert to confirmed MEAL_BENEFIT account with matching institution and mask`() {
        val mealCard = account(
            id = "acc_meal_1",
            name = "HDFC FoodPlus",
            type = AccountType.MEAL_BENEFIT,
            institution = "HDFC Bank",
            mask = "9012",
        )

        val res = AccountIdentityResolver.resolve(
            institutionName = "HDFC Bank",
            canonicalInstitutionKey = null,
            maskedSuffix = "9012",
            accountTypeHint = AccountType.CREDIT_CARD, // generic "Card ending 9012" phrasing
            accounts = listOf(mealCard),
            ignoredReferences = emptyList(),
        )
        assertThat(res).isInstanceOf(AccountResolutionResult.MatchedConfirmed::class.java)
        assertThat((res as AccountResolutionResult.MatchedConfirmed).account.id).isEqualTo("acc_meal_1")

        val mealHint = AccountIdentityResolver.buildDetectedAccountHint("ICICI Bank", "4411", AccountType.MEAL_BENEFIT)
        val parsedMeal = AccountIdentityResolver.parseDetectedAccountHint(mealHint)
        assertThat(parsedMeal?.accountType).isEqualTo(AccountType.MEAL_BENEFIT)
    }
}
