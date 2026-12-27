package com.mushafqiyam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLoggerTest {

    @Test
    fun testCopyBufferHolds1500EntriesWhileUiCapsAt150() {
        AppLogger.clear()
        for (i in 1..1600) {
            AppLogger.i("TestTag", "line-$i")
        }

        val uiLogs = AppLogger.logs.value
        assertEquals(AppLogger.MAX_UI_ENTRIES, uiLogs.size)
        assertEquals("line-1451", uiLogs.first().message)
        assertEquals("line-1600", uiLogs.last().message)

        val copiedLines = AppLogger.getAllLogsText().lineSequence().toList()
        assertEquals(AppLogger.MAX_COPY_ENTRIES, copiedLines.size)
        assertTrue(copiedLines.first().contains("line-101"))
        assertTrue(copiedLines.last().contains("line-1600"))
        assertFalse(copiedLines.any { it.contains("line-100]") || it.endsWith(": line-100") })

        AppLogger.clear()
        assertTrue(AppLogger.logs.value.isEmpty())
        assertEquals("", AppLogger.getAllLogsText())
    }
}
