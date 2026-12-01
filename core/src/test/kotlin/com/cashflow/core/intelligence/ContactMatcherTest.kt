package com.cashflow.core.intelligence

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ContactMatcherTest {

    private val sampleContacts = listOf(
        LocalContactEntry("Ravi Kumar", listOf("+91 98765-43210")),
        LocalContactEntry("Ananya Sharma", listOf("09811223344")),
        LocalContactEntry("Rajesh Verma", listOf("919900112233")),
        LocalContactEntry("Rajesh Nair", listOf("9988776655")),
        LocalContactEntry("Swiggy Delivery", listOf("9123456789")),
    )

    @Test
    fun `normalizes Indian mobile phone numbers across +91, 0, and punctuation variants`() {
        assertThat(ContactMatcher.normalizeIndianPhone("+91 98765-43210")).isEqualTo("9876543210")
        assertThat(ContactMatcher.normalizeIndianPhone("09876543210")).isEqualTo("9876543210")
        assertThat(ContactMatcher.normalizeIndianPhone("919876543210")).isEqualTo("9876543210")
        assertThat(ContactMatcher.normalizeIndianPhone("0091 9876543210")).isEqualTo("9876543210")
        assertThat(ContactMatcher.normalizeIndianPhone("12345")).isNull()
    }

    @Test
    fun `matches phone-based UPI VPA to local contact with highest priority`() {
        val result = ContactMatcher.match(
            rawCounterpartyName = "9876543210",
            upiVpa = "9876543210@ybl",
            contacts = sampleContacts,
        )
        assertThat(result).isNotNull()
        assertThat(result!!.matchedDisplayName).isEqualTo("Ravi Kumar")
        assertThat(result.reason).isEqualTo(ContactMatchReason.EXACT_PHONE)

        val prefixed = ContactMatcher.match(
            rawCounterpartyName = null,
            upiVpa = "919811223344@okicici",
            contacts = sampleContacts,
        )
        assertThat(prefixed?.matchedDisplayName).isEqualTo("Ananya Sharma")
        assertThat(prefixed?.reason).isEqualTo(ContactMatchReason.EXACT_PHONE)
    }

    @Test
    fun `matches exact normalized name and consumer VPA local-part`() {
        val byName = ContactMatcher.match(
            rawCounterpartyName = "RAVI KUMAR",
            upiVpa = "ravi.k@okaxis",
            contacts = sampleContacts,
        )
        assertThat(byName?.matchedDisplayName).isEqualTo("Ravi Kumar")
        assertThat(byName?.reason).isEqualTo(ContactMatchReason.EXACT_NAME)

        val byVpa = ContactMatcher.match(
            rawCounterpartyName = null,
            upiVpa = "ananya.sharma92@okhdfcbank",
            contacts = sampleContacts,
        )
        assertThat(byVpa?.matchedDisplayName).isEqualTo("Ananya Sharma")
        assertThat(byVpa?.reason).isEqualTo(ContactMatchReason.EXACT_NAME)
    }

    @Test
    fun `matches unambiguous multi-token name and rejects ambiguous single-token names`() {
        val multiToken = ContactMatcher.match(
            rawCounterpartyName = "RAVI KUMAR BENGALURU",
            upiVpa = null,
            contacts = sampleContacts,
        )
        assertThat(multiToken?.matchedDisplayName).isEqualTo("Ravi Kumar")
        assertThat(multiToken?.reason).isEqualTo(ContactMatchReason.MULTI_TOKEN_NAME)

        val singleWordAmbiguous = ContactMatcher.match(
            rawCounterpartyName = "Rajesh",
            upiVpa = null,
            contacts = sampleContacts,
        )
        assertThat(singleWordAmbiguous).isNull()
    }

    @Test
    fun `never matches commercial merchants or payment gateways against personal contacts`() {
        val swiggy = ContactMatcher.match(
            rawCounterpartyName = "Swiggy Delivery",
            upiVpa = "swiggy@axisbank",
            contacts = sampleContacts,
        )
        assertThat(swiggy).isNull()
    }
}
