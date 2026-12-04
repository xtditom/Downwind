package me.ditom.downwind

import me.ditom.downwind.storage.PublicationName
import org.junit.Assert.*
import org.junit.Test

class PublicationNameTest {
    @Test fun normalizesUnicodeAndSelectsMimeTypeFromSupportedExtension() {
        val video = PublicationName.parse("Cafe\u0301 (2).MP4")!!
        assertEquals("Café (2).MP4", video.displayName)
        assertEquals("video/mp4", video.mimeType)
        assertEquals("audio/mp4", PublicationName.parse("Recording.m4a")?.mimeType)
    }

    @Test fun rejectsTraversalHiddenNamesAndUnsafeExtensions() {
        listOf("../movie.mp4", "sub/movie.mp4", "sub\\movie.mp4", "/movie.mp4", "C:movie.mp4", ".hidden.mp4",
            "movie\u202E.mp4", "movie\n.mp4", "movie\u0000.mp4", "movie .mp4", "movie..mp4", "movie.mp4 ",
            "movie.html", "movie", ".mp4", "").forEach { assertNull(PublicationName.parse(it)) }
    }

    @Test fun boundsUtf8LengthBeforeUsingProvider() {
        assertNotNull(PublicationName.parse("é".repeat(58) + ".mp4"))
        assertNull(PublicationName.parse("é".repeat(59) + ".mp4"))
        assertNull(PublicationName.parse("x".repeat(117) + ".mp4"))
    }
}
