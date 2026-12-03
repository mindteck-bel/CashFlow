package com.cashflow.core.intelligence

import com.cashflow.core.model.SmsSourceChannel
import com.cashflow.core.sms.SmsSenderCategory
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class UpiAppAttributionTest {

    @Test
    fun `display names resolve for major UPI apps`() {
        assertThat(UpiAppAttribution.displayNameForSourceAppCode("PHONPE")).isEqualTo("PhonePe")
        assertThat(UpiAppAttribution.displayNameForSourceAppCode("GPAY")).isEqualTo("Google Pay")
        assertThat(UpiAppAttribution.displayNameForSourceAppCode("PAYTM")).isEqualTo("Paytm")
        assertThat(UpiAppAttribution.displayNameForSourceAppCode(null)).isNull()
        assertThat(UpiAppAttribution.displayNameForSourceAppCode("HDFCBK")).isNull()
    }

    @Test
    fun `resolveSourceAppCode accepts UPI and wallet senders`() {
        assertThat(
            UpiAppAttribution.resolveSourceAppCode(
                senderCategory = SmsSenderCategory.UPI_APP,
                normalizedSenderCode = "PHONPE",
                sourceChannel = SmsSourceChannel.NOTIFICATION_UPI,
            ),
        ).isEqualTo("PHONPE")

        assertThat(
            UpiAppAttribution.resolveSourceAppCode(
                senderCategory = SmsSenderCategory.WALLET,
                normalizedSenderCode = "PAYTM",
                sourceChannel = SmsSourceChannel.NOTIFICATION_UPI,
            ),
        ).isEqualTo("PAYTM")

        assertThat(
            UpiAppAttribution.resolveSourceAppCode(
                senderCategory = SmsSenderCategory.BANK,
                normalizedSenderCode = "HDFCBK",
                sourceChannel = SmsSourceChannel.NOTIFICATION_SMS,
            ),
        ).isNull()
    }

    @Test
    fun `formatAccountWithApp appends via label only when known`() {
        assertThat(UpiAppAttribution.formatAccountWithApp("HDFC ••••4821", "PHONPE"))
            .isEqualTo("HDFC ••••4821 via PhonePe")
        assertThat(UpiAppAttribution.formatAccountWithApp("HDFC ••••4821", null))
            .isEqualTo("HDFC ••••4821")
    }
}
