package `in`.suneha.app

import `in`.suneha.app.ui.theme.daysUntilDate
import `in`.suneha.app.ui.theme.deadlineCountdownText
import `in`.suneha.app.ui.theme.formatDisplayDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class DateHelpersTest {
    private val today = LocalDate.of(2026, 12, 29)

    @Test
    fun formatDisplayDateHandlesValidIsoAndInvalidInputs() {
        assertEquals("28 Feb 2027", formatDisplayDate("2027-02-28"))
        assertEquals("28 Feb", formatDisplayDate("2027-02-28T10:15:30Z", short = true))
        assertNull(formatDisplayDate(null))
        assertNull(formatDisplayDate(""))
        assertNull(formatDisplayDate("not-a-date"))
    }

    @Test
    fun daysUntilDateComputesExactDayDeltas() {
        assertEquals(-1L, daysUntilDate("2026-12-28", today))
        assertEquals(0L, daysUntilDate("2026-12-29", today))
        assertEquals(1L, daysUntilDate("2026-12-30", today))
        assertEquals(10L, daysUntilDate("2027-01-08T00:00:00Z", today))
        assertNull(daysUntilDate(null, today))
        assertNull(daysUntilDate("invalid", today))
    }

    @Test
    fun deadlineCountdownTextFormatsAllRanges() {
        assertEquals("Closed", deadlineCountdownText("2026-12-28", today))
        assertEquals("Closes today", deadlineCountdownText("2026-12-29", today))
        assertEquals("Closes tomorrow", deadlineCountdownText("2026-12-30", today))
        assertEquals("5 days left", deadlineCountdownText("2027-01-03", today))
        assertEquals("30 days left", deadlineCountdownText("2027-01-28", today))
        assertEquals("Closes 29 Jan", deadlineCountdownText("2027-01-29", today))
        assertNull(deadlineCountdownText(null, today))
    }
}
