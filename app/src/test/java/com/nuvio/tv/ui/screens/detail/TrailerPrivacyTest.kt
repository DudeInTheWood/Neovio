package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaTrailer
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrailerPrivacyTest {
    @Test
    fun `no YouTube thumbnail is used while trailers wait for the user`() {
        assertNull(trailerThumbnail("abc", null, loadFromYouTube = false))
        assertNull(trailerThumbnail("abc", "https://i.ytimg.com/vi/abc/hq.jpg", loadFromYouTube = false))
        assertEquals("https://addon.example/t.jpg", trailerThumbnail("abc", "https://addon.example/t.jpg", loadFromYouTube = false))
        assertEquals("https://img.youtube.com/vi/abc/hqdefault.jpg", trailerThumbnail("abc", null, loadFromYouTube = true))
    }

    @Test
    fun `the trailer button still has something to play`() {
        fun meta(urls: List<String> = emptyList(), ids: List<String> = emptyList(), list: List<MetaTrailer> = emptyList()) =
            mockk<Meta> {
                every { trailerUrls } returns urls
                every { trailerYtIds } returns ids
                every { trailers } returns list
            }

        assertEquals("u", meta(urls = listOf("u"), ids = listOf("abc")).firstPlayableTrailer()?.url)
        assertEquals("abc", meta(ids = listOf("", "abc")).firstPlayableTrailer()?.ytId)
        assertEquals("xyz", meta(list = listOf(MetaTrailer(name = "x"), MetaTrailer(ytId = "xyz"))).firstPlayableTrailer()?.ytId)
        assertNull(meta().firstPlayableTrailer())
    }
}
