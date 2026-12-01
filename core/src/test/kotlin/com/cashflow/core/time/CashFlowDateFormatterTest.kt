package com.cashflow.core.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class CashFlowDateFormatterTest {

    @Test
    fun `formatDisplay converts ISO yyyy-MM-dd to dd MM yyyy`() {
        assertEquals("05/12/2026", CashFlowDateFormatter.formatDisplay("2026-12-05"))
        assertEquals("01/01/2026", CashFlowDateFormatter.formatDisplay(LocalDate.of(2026, 1, 1)))
    }

    @Test
    fun `formatRelativeOrDisplay returns Today Yesterday or dd MM yyyy`() {
        val today = LocalDate.of(2026, 12, 1)
        assertEquals("Today", CashFlowDateFormatter.formatRelativeOrDisplay("2026-12-01", today))
        assertEquals("Yesterday", CashFlowDateFormatter.formatRelativeOrDisplay("2026-11-30", today))
        assertEquals("25/11/2026", CashFlowDateFormatter.formatRelativeOrDisplay("2026-11-25", today))
    }

    @Test
    fun `parseToIso accepts dd MM yyyy, d M yyyy, dd-MM-yyyy and ISO`() {
        assertEquals("2026-12-05", CashFlowDateFormatter.parseToIso("05/12/2026"))
        assertEquals("2026-03-07", CashFlowDateFormatter.parseToIso("7/3/2026"))
        assertEquals("2026-12-05", CashFlowDateFormatter.parseToIso("05-12-2026"))
        assertEquals("2026-12-05", CashFlowDateFormatter.parseToIso("2026-12-05"))
    }

    @Test
    fun `parseToIso rejects invalid calendar dates and blanks`() {
        assertNull(CashFlowDateFormatter.parseToIso(""))
        assertNull(CashFlowDateFormatter.parseToIso("31/02/2026"))
        assertNull(CashFlowDateFormatter.parseToIso("not-a-date"))
    }

    @Test
    fun `toUtcMillis and utcMillisToIso round-trip without timezone shift`() {
        val millis = CashFlowDateFormatter.toUtcMillis("2026-12-01")!!
        assertEquals("2026-12-01", CashFlowDateFormatter.utcMillisToIso(millis))
        val ddmmyyyyMillis = CashFlowDateFormatter.toUtcMillis("01/12/2026")!!
        assertEquals(millis, ddmmyyyyMillis)
    }
}
