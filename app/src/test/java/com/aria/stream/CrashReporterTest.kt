package com.aria.stream

import com.aria.stream.utils.CrashReporter
import com.aria.stream.utils.UserMessageException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReporterTest {

    @Test
    fun `expected user messages are not reported`() {
        assertFalse(
            CrashReporter.shouldReport(
                UserMessageException("هذه الإضافة غير متاحة حاليًا")
            )
        )
    }

    @Test
    fun `wrapped user messages are not reported`() {
        assertFalse(
            CrashReporter.shouldReport(
                IllegalStateException(
                    "offline player",
                    UserMessageException("هذه الإضافة غير متاحة حاليًا")
                )
            )
        )
    }

    @Test
    fun `real failures are still reported`() {
        assertTrue(CrashReporter.shouldReport(IllegalStateException("boom")))
        assertTrue(CrashReporter.shouldReport(java.io.IOException("reset")))
    }
}
