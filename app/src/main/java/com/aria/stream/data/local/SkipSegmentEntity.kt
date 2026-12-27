package com.aria.stream.data.local

import androidx.room.Entity

/**
 * The opening, recap and credits of one episode, kept on the device so a
 * downloaded episode can be skipped with no network at all. A MAL film stores
 * season 0 / episode 0. [workId] is the MAL id (negative for
 * a Kitsu-only work).
 */
@Entity(tableName = "skip_segments", primaryKeys = ["workId", "season", "episode"])
data class SkipSegmentEntity(
    val workId: Int,
    val season: Int,
    val episode: Int,
    val introStart: Long?,
    val introEnd: Long?,
    val recapStart: Long?,
    val recapEnd: Long?,
    val creditsStart: Long?,
    val creditsEnd: Long?,
    val fetchedAt: Long
)
