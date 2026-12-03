package com.cashflow.core.branding

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class InstitutionBrandCatalogTest {

    @Test
    fun resolves_upi_source_app_codes_and_bank_names() {
        assertThat(InstitutionBrandCatalog.resolve(senderOrSourceCode = "PHONPE")?.iconKey)
            .isEqualTo("phonepe")
        assertThat(InstitutionBrandCatalog.resolve(senderOrSourceCode = "GPAY")?.displayName)
            .isEqualTo("Google Pay")
        assertThat(InstitutionBrandCatalog.resolve(institutionName = "HDFC Savings")?.iconKey)
            .isEqualTo("hdfc")
        assertThat(InstitutionBrandCatalog.resolve(packageName = "com.phonepe.app")?.iconKey)
            .isEqualTo("phonepe")
        assertThat(InstitutionBrandCatalog.resolve(institutionName = "Mystery Credit Union"))
            .isNull()
    }
}
