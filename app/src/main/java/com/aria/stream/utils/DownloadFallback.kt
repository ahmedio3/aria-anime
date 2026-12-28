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

/** Offset stored in a single-connection progress file ("seq:1234"), or null when the line is not one. */
internal fun parseSeqProgress(line: String?): Long? {
    val match = Regex("""^seq:(\d+)$""").matchEntire(line ?: return null) ?: return null
    return match.groupValues[1].toLongOrNull()
}
