package com.nuvio.tv.data.repository

import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.dto.SubtitleResponseDto
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.AddonResource
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Response

class SubtitleRepositoryOnlineTest {
    private val asked = mutableListOf<String>()
    private val api = mockk<AddonApi> {
        coEvery { getSubtitles(any()) } answers {
            synchronized(asked) { asked += firstArg<String>() }
            Response.success(SubtitleResponseDto(emptyList()))
        }
    }

    private fun addon(url: String) = mockk<Addon>(relaxed = true) {
        every { baseUrl } returns url
        every { enabled } returns true
        every { idPrefixes } returns emptyList()
        every { resources } returns listOf(AddonResource("subtitles", listOf("movie"), null))
    }

    private val repository = SubtitleRepositoryImpl(
        mockk(relaxed = true),
        api,
        mockk {
            every { getInstalledAddons() } returns
                flowOf(listOf(addon("https://opensubtitles-v3.strem.io"), addon("https://mine.example")))
        }
    )

    @Test
    fun `OpenSubtitles is left alone until online subtitles are asked for`() = runTest {
        repository.getSubtitles("movie", "tt1")
        assertEquals(listOf("https://mine.example/subtitles/movie/tt1.json"), asked)
    }

    @Test
    fun `OpenSubtitles is asked when the viewer wants online subtitles`() = runTest {
        repository.getSubtitles("movie", "tt1", includeOnline = true)
        assertEquals(
            listOf("https://mine.example/subtitles/movie/tt1.json", "https://opensubtitles-v3.strem.io/subtitles/movie/tt1.json"),
            asked.sorted()
        )
    }
}
