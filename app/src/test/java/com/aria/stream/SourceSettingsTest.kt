package com.aria.stream

import com.aria.stream.utils.SourceSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceSettingsTest {

    private fun snapshot(
        mode: SourceSettings.Mode = SourceSettings.Mode.DEFAULT_ONE,
        defaultProvider: String = "Anime3rb",
        autoFallback: Boolean = true,
        fallbackOrder: List<String> = listOf("AnimeSlayer"),
    ) = SourceSettings.Snapshot(mode, defaultProvider, autoFallback, fallbackOrder)

    @Test
    fun `always ask tries nothing by itself`() {
        assertEquals(
            emptyList<String>(),
            SourceSettings.attemptChain(
                snapshot(mode = SourceSettings.Mode.ALWAYS_ASK),
                available = listOf("Anime3rb", "AnimeSlayer"),
            ),
        )
    }

    @Test
    fun `default one tries the default then fallbacks in user order`() {
        assertEquals(
            listOf("Anime3rb", "AnimeWitcher", "AnimeSlayer"),
            SourceSettings.attemptChain(
                snapshot(fallbackOrder = listOf("AnimeWitcher", "AnimeSlayer")),
                available = listOf("AnimeSlayer", "Anime3rb", "AnimeWitcher"),
            ),
        )
    }

    @Test
    fun `without auto fallback only the default is tried`() {
        assertEquals(
            listOf("Anime3rb"),
            SourceSettings.attemptChain(
                snapshot(autoFallback = false),
                available = listOf("Anime3rb", "AnimeSlayer"),
            ),
        )
    }

    @Test
    fun `missing default with auto fallback tries the available fallbacks`() {
        assertEquals(
            listOf("AnimeSlayer", "AnimeWitcher"),
            SourceSettings.attemptChain(
                snapshot(fallbackOrder = listOf("AnimeSlayer", "AnimeWitcher")),
                available = listOf("AnimeWitcher", "AnimeSlayer"),
            ),
        )
    }

    @Test
    fun `missing default without auto fallback tries nothing`() {
        assertEquals(
            emptyList<String>(),
            SourceSettings.attemptChain(
                snapshot(autoFallback = false),
                available = listOf("AnimeSlayer"),
            ),
        )
    }

    @Test
    fun `unavailable fallbacks are skipped and nothing repeats`() {
        assertEquals(
            listOf("Anime3rb", "AnimeSlayer"),
            SourceSettings.attemptChain(
                snapshot(
                    fallbackOrder = listOf(
                        "NotInstalled",
                        "AnimeSlayer",
                        "Anime3rb",
                        "AnimeSlayer",
                    ),
                ),
                available = listOf("Anime3rb", "AnimeSlayer"),
            ),
        )
    }

    @Test
    fun `matching ignores case and keeps the available spelling`() {
        assertEquals(
            listOf("anime3rb", "ANIMESLAYER"),
            SourceSettings.attemptChain(
                snapshot(),
                available = listOf("anime3rb", "ANIMESLAYER"),
            ),
        )
    }

    @Test
    fun `no available providers means an empty chain`() {
        assertEquals(
            emptyList<String>(),
            SourceSettings.attemptChain(snapshot(), available = emptyList()),
        )
    }

    @Test
    fun `defaults are Anime3rb with AnimeSlayer as the fallback`() {
        assertEquals("Anime3rb", SourceSettings.DEFAULT_PROVIDER)
        assertEquals(listOf("AnimeSlayer"), SourceSettings.DEFAULT_FALLBACK_ORDER)
        assertEquals(
            SourceSettings.Mode.DEFAULT_ONE,
            SourceSettings.parseOpenMode(null),
        )
        assertEquals(
            SourceSettings.Mode.DEFAULT_ONE,
            SourceSettings.parseOpenMode("something-else"),
        )
        assertEquals(
            SourceSettings.Mode.ALWAYS_ASK,
            SourceSettings.parseOpenMode("ALWAYS_ASK"),
        )
    }

    @Test
    fun `fallback order parses one name per line without repeats`() {
        assertEquals(
            listOf("AnimeSlayer", "AnimeWitcher"),
            SourceSettings.parseFallbackOrder(
                " AnimeSlayer \n\nAnimeWitcher\nanimeslayer\n"
            ),
        )
        assertEquals(emptyList<String>(), SourceSettings.parseFallbackOrder(""))
        assertEquals(emptyList<String>(), SourceSettings.parseFallbackOrder(null))
    }

    @Test
    fun `moved swaps neighbours and clamps at the ends`() {
        val names = listOf("A", "B", "C")
        assertEquals(listOf("B", "A", "C"), SourceSettings.moved(names, 1, -1))
        assertEquals(listOf("A", "C", "B"), SourceSettings.moved(names, 1, 1))
        assertEquals(names, SourceSettings.moved(names, 0, -1))
        assertEquals(names, SourceSettings.moved(names, 2, 1))
        assertEquals(names, SourceSettings.moved(names, 5, -1))
    }
}
