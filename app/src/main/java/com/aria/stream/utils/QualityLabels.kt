package com.aria.stream.utils

/**
 * One place that turns a stream's name and height into the words the
 * quality button and the quality menu show, portrait and landscape
 * alike.
 *
 * Extension links carry their quality in the link name ("Anime3rb
 * 480p", "VOE 472p") and may report no numeric height at all. The
 * small button shows the quality only — never a truncated link name
 * like "Anim" — while the expanded menu keeps the full name. A
 * stream with no usable quality says so; it never shows "0p".
 */
object QualityLabels {

    private val QUALITY_IN_NAME = Regex("""(\d{3,4})\s*p\b""", RegexOption.IGNORE_CASE)

    // Named heights extensions put in the link name instead of a
    // number ("FHD", "UHD"); same mapping CloudStream's own
    // getQualityFromName uses, applied here to the whole name.
    private val NAMED_QUALITY_IN_NAME = Regex(
        """\b(full\s*hd|uhd|fhd|qhd|hd|sd|4k|2k)\b""",
        RegexOption.IGNORE_CASE
    )

    /** CloudStream's Qualities.Unknown sentinel; never a real height. */
    private const val UNKNOWN_QUALITY = 400

    /**
     * The height a link name declares, numeric ("480p") or named
     * ("FHD"), else null. An explicit "400p" in the name is a real
     * height; only the numeric sentinel 400 means unknown.
     */
    fun heightFromName(name: String): Int? {
        QUALITY_IN_NAME.find(name)?.groupValues?.get(1)?.toIntOrNull()
            ?.takeIf { it > 0 }?.let { return it }
        val named = NAMED_QUALITY_IN_NAME.find(name)?.groupValues?.get(1)
            ?.lowercase()?.replace(Regex("""\s+"""), "") ?: return null
        return when (named) {
            "4k", "uhd" -> 2160
            "qhd", "2k" -> 1440
            "fhd", "fullhd" -> 1080
            "hd" -> 720
            "sd" -> 480
            else -> null
        }
    }

    /**
     * The quality text for one stream ("480p"), from its numeric
     * height when it has one, else from its name, else null.
     */
    fun qualityText(name: String, resolution: Int): String? {
        if (resolution > 0 && resolution != UNKNOWN_QUALITY) return "${resolution}p"
        return heightFromName(name)?.let { "${it}p" }
    }

    /** What the small quality button shows: the quality, or a plain word. */
    fun compactLabel(name: String, resolution: Int): String =
        qualityText(name, resolution) ?: "الجودة"

    /**
     * What one row of the expanded quality menu shows: the full link
     * name when there is one, with the quality in front when the name
     * does not already carry it.
     */
    fun rowLabel(name: String, resolution: Int): String {
        val quality = qualityText(name, resolution)
        val trimmed = name.trim()
        return when {
            trimmed.isBlank() -> quality ?: "جودة غير محددة"
            quality != null && trimmed.contains(quality, ignoreCase = true) -> trimmed
            quality != null -> "$quality · $trimmed"
            else -> trimmed
        }
    }

    /** The stream-resolution line under the title; empty when unknown. */
    fun streamResolutionText(name: String, resolution: Int): String =
        qualityText(name, resolution).orEmpty()
}
