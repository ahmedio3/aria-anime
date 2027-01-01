package com.aria.stream

import com.aria.stream.extensions.ExtensionManager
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
    fun `html pages published as links are rejected`() {
        assertFalse(
            ExtensionManager.isPlayableLinkUrl(
                "https://<!DOCTYPE html> <html><title>File not found</title>"
            )
        )
        assertFalse(ExtensionManager.isPlayableLinkUrl(""))
        assertFalse(ExtensionManager.isPlayableLinkUrl("not a url"))
        assertTrue(
            ExtensionManager.isPlayableLinkUrl(
                "https://cdn.example.com/video.mp4"
            )
        )
        assertTrue(
            ExtensionManager.isPlayableLinkUrl(
                "http://127.0.0.1:40197/stream/abc"
            )
        )
    }

    @Test
    fun `real failures are still reported`() {
        assertTrue(CrashReporter.shouldReport(IllegalStateException("boom")))
        assertTrue(CrashReporter.shouldReport(java.io.IOException("reset")))
    }
}
