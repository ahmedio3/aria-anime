package com.aria.stream

import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.ui.viewmodel.completedDownloadFileExists
import com.aria.stream.utils.validatedResumeOffsets
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Downloads audit (2027-01-01): resume offsets from another file must
 * not declare holes complete, and DASH segments named by the manifest
 * template must count as a finished download.
 */
class DownloadAuditTest {

    @Test
    fun `resume offsets inside their parts are kept`() {
        // 8 parts of 1000 over an 8500-byte file; last part is longer.
        val lines = listOf("500", "1000", "2500", "3000", "4000", "5000", "6000", "8500")
        val offsets = validatedResumeOffsets(lines, 8, 1000L, 8500L)
        assertArrayEquals(
            longArrayOf(500, 1000, 2500, 3000, 4000, 5000, 6000, 8500),
            offsets
        )
    }

    @Test
    fun `resume offsets from a larger file are rejected`() {
        // Left by an attempt at a bigger file: past every part's end.
        val lines = listOf("9000", "10000", "11000", "12000", "13000", "14000", "15000", "16000")
        assertNull(validatedResumeOffsets(lines, 8, 1000L, 8500L))
    }

    @Test
    fun `resume offsets outside one part are rejected`() {
        val lines = listOf("0", "1000", "2000", "3000", "4000", "5000", "6000", "8501")
        assertNull(validatedResumeOffsets(lines, 8, 1000L, 8500L))
        val negative = listOf("-1", "1000", "2000", "3000", "4000", "5000", "6000", "7000")
        assertNull(validatedResumeOffsets(negative, 8, 1000L, 8500L))
    }

    @Test
    fun `malformed resume offsets are rejected`() {
        assertNull(validatedResumeOffsets(listOf("0", "x"), 2, 1000L, 2000L))
        assertNull(validatedResumeOffsets(listOf("0"), 2, 1000L, 2000L))
        assertNull(validatedResumeOffsets(emptyList(), 0, 0L, 0L))
    }

    @Test
    fun `tiny file resume offsets still validate`() {
        // chunkSize is 0 when the file is smaller than the part count:
        // every part but the last must sit at 0, the last may finish it.
        val lines = listOf("0", "0", "0", "0", "0", "0", "0", "5")
        assertArrayEquals(
            longArrayOf(0, 0, 0, 0, 0, 0, 0, 5),
            validatedResumeOffsets(lines, 8, 0L, 5L)
        )
    }

    private fun dashRow(dir: File) = DownloadEntity(
        id = "mal1-s1-e1-ext",
        mediaId = "mal1",
        title = "episode",
        posterPath = "",
        mediaType = "tv",
        season = 1,
        episode = 1,
        status = "completed",
        localFilePath = File(dir, "index.mpd").absolutePath
    )

    @Test
    fun `template-named dash segments count as downloaded`() {
        val dir = Files.createTempDirectory("dash-audit").toFile()
        try {
            File(dir, "index.mpd").writeText("<MPD/>")
            // SegmentTemplate naming, not the chunk- convention.
            File(dir, "seg-00001.m4s").writeBytes(byteArrayOf(1, 2, 3))
            assertTrue(completedDownloadFileExists(dashRow(dir)))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `dash folder with only manifest and tmp files is not downloaded`() {
        val dir = Files.createTempDirectory("dash-audit").toFile()
        try {
            File(dir, "index.mpd").writeText("<MPD/>")
            File(dir, "seg-00001.m4s.tmp").writeBytes(byteArrayOf(1, 2, 3))
            assertFalse(completedDownloadFileExists(dashRow(dir)))
            File(dir, "seg-00002.m4s").writeBytes(ByteArray(0))
            assertFalse(completedDownloadFileExists(dashRow(dir)))
        } finally {
            dir.deleteRecursively()
        }
    }
}
