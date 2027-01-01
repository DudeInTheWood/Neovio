package com.nuvio.tv.core.searchsources

import com.nuvio.tv.core.cloud.CloudLibraryFile
import com.nuvio.tv.core.cloud.CloudLibraryItem
import com.nuvio.tv.core.cloud.CloudLibraryItemType
import com.nuvio.tv.core.usenet.UsenetSearchRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchSourceServiceTest {
    private val movie = UsenetSearchRequest(imdbId = "tt1", title = "Dune: Part Two", year = 2024)
    private val episode = UsenetSearchRequest(imdbId = "tt2", title = "Some Show", season = 1, episode = 2, series = true)

    private fun hash(n: Int) = "%040x".format(n)

    @Test
    fun `text searches use the words release names use`() {
        assertEquals(listOf("Dune Part Two 2024"), TitleLookup.query(movie).queries)
        assertEquals(listOf("Some Show S01E02", "Some Show S01"), TitleLookup.query(episode).queries)
    }

    @Test
    fun `an episode is read from its id, and a whole series is not searched`() {
        val request = TitleLookup.request("series", "tt2:1:2", null, null, null, null)!!
        assertEquals(Triple("tt2", 1, 2), Triple(request.imdbId, request.season, request.episode))
        assertNull(TitleLookup.request("series", "tt2", null, null, null, null))
        assertNull(TitleLookup.request("movie", "custom:1", null, null, null, null))
    }

    @Test
    fun `only releases of the title stay, best seeded first and once each`() {
        fun release(n: Int, title: String, seeders: Int, byId: Boolean = false) = TorrentRelease(title, hash(n), seeders = seeders, byId = byId)
        val wanted = SearchSourceService.wanted(listOf(
            release(1, "Dune.Part.Two.2024.1080p.WEB", 5), release(2, "Dune.Part.Two.2024.2160p", 50), release(1, "Dune Part Two 2024 1080p", 4),
            release(3, "Dune.Part.One.2021.1080p", 99), release(4, "Duna.Parte.Dos.2024.1080p\n👤 9 💾 2 GB", 9, byId = true),
            release(5, "Duna.Parte.Dos.2024", 9)
        ), movie)
        assertEquals(listOf(hash(2), hash(4), hash(1)), wanted.map { it.infoHash })
        assertEquals("Duna.Parte.Dos.2024.1080p", wanted[1].title)

        val shows = SearchSourceService.wanted(listOf(release(1, "Some.Show.S01E02.720p", 1), release(2, "Some.Show.S01E03.720p", 9),
            release(3, "Some.Show.S01.1080p", 5), release(4, "Some.Show.S02.1080p", 5)), episode)
        assertEquals(listOf(hash(3), hash(1)), shows.map { it.infoHash })
    }

    @Test
    fun `a pack keeps its size out of the episode's`() {
        val (pack, single) = SearchSourceService.streams(listOf(TorrentRelease("Some.Show.S01.1080p", hash(1), size = 10),
            TorrentRelease("Some.Show.S01E02.2160p", hash(2), size = 10)), episode)
        assertNull(pack.behaviorHints?.videoSize)
        assertEquals(10L, single.behaviorHints?.videoSize)
        assertEquals("4K", single.quality)
        assertEquals(SearchSourceService.bingeGroup("Some.Show.S01E03.2160p", true), single.behaviorHints?.bingeGroup)
    }

    private fun item(name: String, vararg files: Pair<String, Long>, progress: Float? = 1f) = CloudLibraryItem("torbox", "Torbox", name,
        CloudLibraryItemType.Torrent, name, progressFraction = progress, hash = hash(name.hashCode() and 0xff),
        files = files.mapIndexed { i, (file, size) -> CloudLibraryFile("$i", file, size, playable = !file.endsWith("nfo")) })

    @Test
    fun `account files are matched by their own name or their folder's`() {
        fun found(request: UsenetSearchRequest, vararg items: CloudLibraryItem) =
            TorboxAccountFiles.files(items.toList(), request).map { it.file.name }
        assertEquals(listOf("abc.mkv"), found(movie, item("Dune.Part.Two.2024.1080p", "sample.mkv" to 1, "abc.mkv" to 9, "x.nfo" to 99)))
        assertEquals(emptyList<String>(), found(movie, item("Dune.Part.Two.2024.1080p", "abc.mkv" to 9, progress = 0.5f)))
        assertEquals(listOf("Dune.Part.Two.2024.mkv"), found(movie, item("Dune Collection", "Dune.2021.mkv" to 90, "Dune.Part.Two.2024.mkv" to 9)))
        assertEquals(listOf("S01E02.mkv"), found(episode, item("Some.Show.S01.1080p", "S01E01.mkv" to 9, "S01E02.mkv" to 5)))
        assertEquals(emptyList<String>(), found(episode, item("Other.Show.S01", "S01E02.mkv" to 5)))
        assertEquals(listOf("obfuscated.mkv"), found(episode, item("Some.Show.S01E02.1080p", "obfuscated.mkv" to 5)))
        assertEquals(emptyList<String>(), found(episode, item("Some.Show.S01.1080p", "extras.mkv" to 5)))
    }
}
