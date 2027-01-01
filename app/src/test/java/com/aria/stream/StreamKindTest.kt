package com.aria.stream

import com.aria.stream.utils.StreamKind
import com.aria.stream.utils.StreamKinds
import org.junit.Assert.assertEquals
import org.junit.Test

/** A declared stream type is never overruled by the URL spelling. */
class StreamKindTest {

    @Test
    fun declaredHlsWinsOverMpdInToken() {
        assertEquals(
            StreamKind.HLS,
            StreamKinds.classify("hls", "https://cdn.example/v.m3u8?sig=x.mpd")
        )
        assertEquals(
            StreamKind.HLS,
            StreamKinds.classify("m3u8", "https://cdn.example/index-v1-a1.txt")
        )
    }

    @Test
    fun declaredDashWinsOverM3u8InUrl() {
        assertEquals(
            StreamKind.DASH,
            StreamKinds.classify("dash", "https://cdn.example/manifest?f=a.m3u8")
        )
    }

    @Test
    fun declaredProgressiveWinsOverPlaylistSpelling() {
        assertEquals(
            StreamKind.PROGRESSIVE,
            StreamKinds.classify("mp4", "https://cdn.example/movie.mp4?next=a.m3u8")
        )
    }

    @Test
    fun unknownDeclaredTypeFallsBackToUrl() {
        assertEquals(
            StreamKind.HLS,
            StreamKinds.classify("", "https://cdn.example/v.m3u8")
        )
        assertEquals(
            StreamKind.DASH,
            StreamKinds.classify("video", "https://cdn.example/dash/manifest")
        )
        assertEquals(
            StreamKind.PROGRESSIVE,
            StreamKinds.classify("", "https://cdn.example/movie.mp4")
        )
    }
}
