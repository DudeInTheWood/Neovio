package com.nuvio.tv.core.searchsources

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.usenet.ImdbEquivalent
import com.nuvio.tv.core.usenet.UsenetSearchRequest
import com.nuvio.tv.core.usenet.animeMetaId
import com.nuvio.tv.core.usenet.builtInUsenetCanSearch
import com.nuvio.tv.core.usenet.contentImdbEquivalent
import com.nuvio.tv.core.usenet.episodeNumbers
import com.nuvio.tv.core.usenet.imdbEquivalent
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.repository.MetaRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** What a movie or episode is called, as release names give it: what it is searched and recognized by. */
@Singleton
class TitleLookup @Inject constructor(private val metas: MetaRepository) {
    /** Null when it is no movie or episode, or neither its name nor its IMDb id is known. */
    suspend fun find(type: String, videoId: String, season: Int?, episode: Int?, contentId: String?): UsenetSearchRequest? {
        val meta = ids(type, videoId, contentId).let { ids -> ids.firstNotNullOfOrNull { held(type, it) } ?: ids.firstOrNull()?.let { fetched(type, it) } }
        return request(type, videoId, season, episode, contentId, meta)
    }

    /** [find] from what the details page already holds, without asking anyone. */
    fun findHeld(type: String, videoId: String, contentId: String?): UsenetSearchRequest? {
        val meta = ids(type, videoId, contentId).firstNotNullOfOrNull { held(type, it) } ?: return null
        return request(type, videoId, null, null, contentId, meta)
    }

    private fun ids(type: String, videoId: String, contentId: String?): List<String> {
        val series = type.lowercase() != "movie"
        val own = when {
            !series -> videoId
            else -> animeMetaId(videoId, true) ?: videoId.split(':').let { parts ->
                if (videoId.startsWith("tmdb:")) parts.take(2).joinToString(":") else parts.first()
            }
        }
        return listOfNotNull(contentId?.takeIf { it.isNotBlank() }, own).distinct()
    }

    private fun held(type: String, id: String): Meta? = try { metas.getCachedMeta(type, id) } catch (_: Exception) { null }

    private suspend fun fetched(type: String, id: String): Meta? = try {
        withTimeoutOrNull(META_TIMEOUT_MS) {
            (metas.getMetaFromAllAddons(type, id).first { it !is NetworkResult.Loading } as? NetworkResult.Success)?.data
        }
    } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    internal companion object {
        private const val META_TIMEOUT_MS = 8_000L
        private val IMDB_ID = Regex("tt\\d+")

        fun request(type: String, videoId: String, season: Int?, episode: Int?, contentId: String?, meta: Meta?): UsenetSearchRequest? {
            val series = type.lowercase() != "movie"
            val anime = animeMetaId(videoId, series) != null
            if (!anime && !builtInUsenetCanSearch(type, videoId) && (!series || season == null || episode == null)) return null
            val (idSeason, idEpisode) = episodeNumbers(videoId)
            val ownImdb = videoId.substringBefore(':').takeIf { IMDB_ID.matches(it) }
            val known: ImdbEquivalent? = when {
                ownImdb != null -> ImdbEquivalent(ownImdb, season ?: idSeason, episode ?: idEpisode)
                else -> contentImdbEquivalent(contentId, meta?.videos?.firstOrNull { it.id == videoId.trim() }, series,
                    season ?: idSeason, episode ?: idEpisode) ?: meta?.let { imdbEquivalent(it, videoId, series) }
            }
            val title = meta?.name?.trim()?.takeIf { it.isNotEmpty() }
            val imdb = known?.imdbId ?: meta?.imdbId?.trim()?.takeIf { IMDB_ID.matches(it) }
            if (title == null && imdb == null) return null
            val request = UsenetSearchRequest(
                imdbId = imdb, title = title, series = series,
                year = (meta?.releaseInfo?.take(4) ?: meta?.released?.take(4))?.toIntOrNull(),
                season = if (series) known?.season ?: season ?: idSeason else null,
                episode = if (series) known?.episode ?: episode ?: idEpisode else null
            )
            return request.takeIf { !series || (it.season != null && it.season >= 0 && it.episode != null && it.episode >= 1) }
        }

        fun query(request: UsenetSearchRequest): TorrentQuery {
            val title = request.title?.let(::searchable)
            return TorrentQuery(request.imdbId, request.series, request.season, request.episode, queries = when {
                title.isNullOrEmpty() -> emptyList()
                !request.series -> listOf(listOfNotNull(title, request.year).joinToString(" "))
                else -> listOf("%s S%02dE%02d".format(java.util.Locale.ROOT, title, request.season, request.episode),
                    "%s S%02d".format(java.util.Locale.ROOT, title, request.season))
            })
        }

        /** Without the marks release names leave out: "Dune: Part Two" is posted as Dune.Part.Two. */
        private fun searchable(title: String) =
            title.replace(Regex("['’`]"), "").replace(Regex("[^\\p{L}\\p{N}&]+"), " ").trim()
    }
}
