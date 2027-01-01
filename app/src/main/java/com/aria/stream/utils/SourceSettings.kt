package com.aria.stream.utils

import android.content.Context

/**
 * Episode source settings: which extension an episode opens with,
 * and which ones are tried, in the user's order, when that one
 * cannot serve it. One place reads and writes them, so Settings
 * and the episode flow can never disagree about a default.
 *
 * Defaults: open the bundled Anime3rb directly, and fall back to
 * the bundled AnimeSlayer automatically when it fails.
 */
object SourceSettings {

    /** How tapping an episode picks its extension source. */
    enum class Mode {
        /** Always show every installed anime extension to choose from. */
        ALWAYS_ASK,

        /** Open the default extension directly. */
        DEFAULT_ONE,
    }


    /** Provider name of the bundled default source. */
    const val DEFAULT_PROVIDER: String = "Anime3rb"

    /** Fallback order before the user changes it: the bundled alternative. */
    val DEFAULT_FALLBACK_ORDER: List<String> = listOf("AnimeSlayer")

    /** All four settings as one value, for the episode flow. */
    data class Snapshot(
        val mode: Mode,
        val defaultProvider: String,
        val autoFallback: Boolean,
        val fallbackOrder: List<String>,
    )

    private fun prefs(context: Context) = AriaPrefs.get(context)

    fun snapshot(context: Context): Snapshot = Snapshot(
        mode = openMode(context),
        defaultProvider = defaultProvider(context),
        autoFallback = autoFallback(context),
        fallbackOrder = fallbackOrder(context),
    )

    // --- Open mode ---

    fun openMode(context: Context): Mode =
        parseOpenMode(prefs(context).getString(PrefsKeys.SOURCE_OPEN_MODE, null))

    fun setOpenMode(context: Context, mode: Mode) {
        prefs(context).edit().putString(PrefsKeys.SOURCE_OPEN_MODE, mode.name).apply()
    }

    /** Anything unrecognised (including never set) reads as the default. */
    fun parseOpenMode(raw: String?): Mode =
        Mode.entries.firstOrNull { it.name == raw }
            ?: Mode.DEFAULT_ONE

    // --- Default provider ---

    fun defaultProvider(context: Context): String =
        prefs(context).getString(PrefsKeys.SOURCE_DEFAULT_PROVIDER, null)
            ?.trim()?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_PROVIDER

    fun setDefaultProvider(context: Context, providerName: String) {
        val name = providerName.trim()
        if (name.isEmpty()) return
        prefs(context).edit()
            .putString(PrefsKeys.SOURCE_DEFAULT_PROVIDER, name)
            .apply()
    }

    // --- Automatic fallback ---

    fun autoFallback(context: Context): Boolean =
        prefs(context).getBoolean(PrefsKeys.SOURCE_AUTO_FALLBACK, true)

    fun setAutoFallback(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean(PrefsKeys.SOURCE_AUTO_FALLBACK, enabled)
            .apply()
    }

    // --- Fallback order ---

    /**
     * The fallback providers in the user's try order. Never set
     * reads as [DEFAULT_FALLBACK_ORDER]; an explicitly emptied
     * list stays empty.
     */
    fun fallbackOrder(context: Context): List<String> {
        val prefs = prefs(context)
        if (!prefs.contains(PrefsKeys.SOURCE_FALLBACK_ORDER)) {
            return DEFAULT_FALLBACK_ORDER
        }
        return parseFallbackOrder(
            prefs.getString(PrefsKeys.SOURCE_FALLBACK_ORDER, null)
        )
    }

    fun setFallbackOrder(context: Context, providerNames: List<String>) {
        prefs(context).edit()
            .putString(
                PrefsKeys.SOURCE_FALLBACK_ORDER,
                sanitizeNames(providerNames).joinToString("\n"),
            )
            .apply()
    }

    /** One provider name per line; blanks and repeats drop out. */
    fun parseFallbackOrder(raw: String?): List<String> =
        sanitizeNames(raw?.lines().orEmpty())

    /** Trims, drops blanks, and keeps the first of any repeat. */
    fun sanitizeNames(names: List<String>): List<String> {
        val seen = mutableSetOf<String>()
        return names.map { it.trim() }
            .filter { it.isNotEmpty() && seen.add(it.lowercase()) }
    }

    /** [names] with the entry at [index] moved by [delta], clamped. */
    fun moved(names: List<String>, index: Int, delta: Int): List<String> {
        if (index !in names.indices) return names
        val target = (index + delta).coerceIn(names.indices)
        if (target == index) return names
        val next = names.toMutableList()
        next.add(target, next.removeAt(index))
        return next
    }

    // --- The attempt chain ---

    /**
     * Provider names to try, in order, for one episode tap.
     *
     * [Mode.ALWAYS_ASK] tries nothing by itself: the
     * user picks from every available source. In
     * [Mode.DEFAULT_ONE] the chain is the default
     * provider when it is among [available], then — only when
     * automatic fallback is on — the fallback providers in the
     * user's order. When the default is not available and
     * fallback is on, the available fallbacks are the chain.
     *
     * Matching ignores case and the returned names keep the
     * spelling [available] uses; nothing repeats.
     */
    fun attemptChain(snapshot: Snapshot, available: List<String>): List<String> {
        if (snapshot.mode == Mode.ALWAYS_ASK) return emptyList()
        val chain = mutableListOf<String>()
        fun add(name: String) {
            val match = available.firstOrNull { it.equals(name, ignoreCase = true) }
                ?: return
            if (chain.none { it.equals(match, ignoreCase = true) }) {
                chain.add(match)
            }
        }
        add(snapshot.defaultProvider)
        if (snapshot.autoFallback) {
            snapshot.fallbackOrder.forEach(::add)
        }
        return chain
    }
}
