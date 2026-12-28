package com.aria.stream

import com.aria.stream.utils.backoffMs
import com.aria.stream.utils.contentRangeTotal
import com.aria.stream.utils.parseSeqProgress
import com.aria.stream.utils.shouldDegrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFallbackTest {

    @Test
    fun `contentRangeTotal parses a total and rejects unknown or invalid values`() {
        assertEquals(4096L, contentRangeTotal("bytes 0-1023/4096"))
        assertNull(contentRangeTotal("bytes 0-1023/*"))
        assertNull(contentRangeTotal(null))
        assertNull(contentRangeTotal("garbage"))
        assertEquals(4096L, contentRangeTotal("bytes 0-1023 / 4096"))
    }

    @Test
    fun `shouldDegrade matches slow down and refused status codes only`() {
        assertTrue(shouldDegrade(408))
        assertTrue(shouldDegrade(429))
        assertTrue(shouldDegrade(500))
        assertTrue(shouldDegrade(502))
        assertTrue(shouldDegrade(503))
        assertTrue(shouldDegrade(504))

        assertFalse(shouldDegrade(200))
        assertFalse(shouldDegrade(206))
        assertFalse(shouldDegrade(403))
        assertFalse(shouldDegrade(404))
        assertFalse(shouldDegrade(416))
    }

    @Test
    fun `backoffMs grows, clamps at 15000 and includes jitter`() {
        assertEquals(1000L, backoffMs(0, 0L))
        assertEquals(4000L, backoffMs(2, 0L))
        assertEquals(15000L, backoffMs(10, 0L))

        var previous = 0L
        for (attempt in 0..6) {
            val current = backoffMs(attempt, 0L)
            assertTrue(current >= previous)
            previous = current
        }

        for (attempt in 0..10) {
            for (jitter in 0L..999L) {
                assertTrue(backoffMs(attempt, jitter) <= 15000L)
            }
        }
    }

    @Test
    fun `parseSeqProgress accepts only single seq lines`() {
        assertEquals(1234L, parseSeqProgress("seq:1234"))
        assertEquals(0L, parseSeqProgress("seq:0"))
        assertNull(parseSeqProgress("100\n200"))
        assertNull(parseSeqProgress("seq:abc"))
        assertNull(parseSeqProgress(null))
    }
}
