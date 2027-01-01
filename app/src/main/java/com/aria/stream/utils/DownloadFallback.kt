package com.aria.stream.utils

/** Total size from a `Content-Range` header like "bytes 0-1023/4096", or null when absent/unknown. */
internal fun contentRangeTotal(header: String?): Long? {
    val match = Regex(
        """^\s*bytes(?:\s+\d+-\d+)?\s*/\s*(\d+)\s*$""",
        RegexOption.IGNORE_CASE
    ).matchEntire(header ?: return null) ?: return null
    return match.groupValues[1].toLongOrNull()
}

/** True when an HTTP status means "slow down / refused", not "this file does not exist". */
internal fun shouldDegrade(code: Int): Boolean =
    code == 429 || code == 503 || code == 500 || code == 502 || code == 504 || code == 408

/** Backoff before retry number [attempt] (0-based): grows, capped at 15000 ms, with jitter. */
internal fun backoffMs(attempt: Int, jitter: Long): Long {
    val exp = attempt.coerceAtLeast(0)
    val base = if (exp >= 4) 15000L else (1000L shl exp)
    return (base + jitter.coerceAtLeast(0L)).coerceAtMost(15000L)
}

/**
 * The per-part resume offsets from a progress file, or null when they
 * cannot describe this file. Each offset must lie inside its own part
 * ([part start, part end + 1]): offsets left by an attempt at a larger
 * file (a re-request at another quality or source reuses the same row
 * and files) fall past the new parts' ends, every part then reported
 * success without writing, and the preallocated file length made the
 * result look complete with holes in it.
 */
internal fun validatedResumeOffsets(
    lines: List<String>,
    numThreads: Int,
    chunkSize: Long,
    fileSize: Long
): LongArray? {
    if (numThreads <= 0 || fileSize <= 0L || lines.size != numThreads) return null
    val offsets = LongArray(numThreads)
    for (i in 0 until numThreads) {
        val offset = lines[i].trim().toLongOrNull() ?: return null
        val partStart = i * chunkSize
        val partEndExclusive = if (i == numThreads - 1) fileSize else (i + 1) * chunkSize
        if (offset < partStart || offset > partEndExclusive) return null
        offsets[i] = offset
    }
    return offsets
}

/** Offset stored in a single-connection progress file ("seq:1234"), or null when the line is not one. */
internal fun parseSeqProgress(line: String?): Long? {
    val match = Regex("""^seq:(\d+)$""").matchEntire(line ?: return null) ?: return null
    return match.groupValues[1].toLongOrNull()
}
