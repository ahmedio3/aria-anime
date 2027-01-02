package com.aria.stream

import com.aria.stream.data.local.PlaybackPositionStore
import com.aria.stream.mal.MalClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Round 7 (performance/memory/threads): the player tick reports
 * the same position twice, and expired MAL relations entries
 * must not accumulate in the main prefs file forever.
 */
class PerformanceAuditTest {

    @Test
    fun identicalPositionRewriteIsSkipped() {
        // Unique id: the store is a process-wide object and other
        // tests share it.
        val id = "perf-audit-identical-rewrite"
        PlaybackPositionStore.put(id, 60_000L, 1_200_000L)
        val afterFirst = PlaybackPositionStore.positions.value
        // The tick's second, identical report must not copy the
        // map (nor rewrite prefs/Room behind it).
        PlaybackPositionStore.put(id, 60_000L, 1_200_000L)
        assertSame(afterFirst, PlaybackPositionStore.positions.value)
        // A real move still lands.
        PlaybackPositionStore.put(id, 70_000L, 1_200_000L)
        assertNotSame(afterFirst, PlaybackPositionStore.positions.value)
        assertEquals(70_000L, PlaybackPositionStore.position(id))
    }

    @Test
    fun expiredRelationsKeysArePrunedFreshOnesKept() {
        val now = 1_800_000_000_000L
        val weekMs = 7L * 24 * 60 * 60 * 1000
        val entries = mapOf<String, Any>(
            "mal_relations_1" to "${now - weekMs - 1}|{}",
            "mal_relations_2" to "${now - 1_000}|{}",
            "mal_relations_3" to "not-a-timestamp|{}",
            "mal_relations_4" to 42,
            "watch_stats" to "{}",
            "dark_mode" to true
        )
        assertEquals(
            listOf("mal_relations_1", "mal_relations_3", "mal_relations_4"),
            MalClient.expiredRelationsKeys(entries, now)
        )
    }
}
