package com.nuvio.tv.core.searchsources

import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/**
 * Finds the hash of results that came with only a download link. Torbox is asked by hash, and many
 * indexers behind Jackett and Prowlarr give just a link, which leads to a magnet or a .torrent file.
 */
@Singleton
class TorrentLinks @Inject constructor(private val http: SearchHttp) {
    /** The best seeded [MAX_LINKS] of [releases] with their hash; those whose link gave none are left out. */
    suspend fun resolve(releases: List<TorrentRelease>): List<TorrentRelease> = coroutineScope {
        val permits = Semaphore(PARALLEL)
        releases.sortedByDescending { it.seeders }.take(MAX_LINKS).map { release ->
            async {
                permits.withPermit {
                    try { withTimeoutOrNull(LINK_TIMEOUT_MS) { resolve(release) } }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { null }
                }
            }
        }.awaitAll().filterNotNull()
    }

    private suspend fun resolve(release: TorrentRelease): TorrentRelease? {
        var url = release.torrentUrl?.toHttpUrlOrNull() ?: return null
        repeat(MAX_REDIRECTS) {
            val answer = http.send(Request.Builder().url(url).build(), followRedirects = false)
            if (answer.code in 300..399) {
                val location = answer.location ?: return null
                IndexerManagerClient.magnetHash(location)?.let {
                    return release.copy(infoHash = it, magnet = location, torrentUrl = null)
                }
                url = url.resolve(location) ?: return null
            } else {
                if (answer.code !in 200..299) return null
                return infoHash(answer.body)?.let { release.copy(infoHash = it, torrentUrl = null) }
            }
        }
        return null
    }

    internal companion object {
        private const val MAX_LINKS = 30
        private const val PARALLEL = 6
        private const val MAX_REDIRECTS = 5
        private const val LINK_TIMEOUT_MS = 8_000L

        /** The SHA-1 of the "info" dictionary of a .torrent file, or null when [file] is not one. */
        fun infoHash(file: ByteArray): String? = try {
            var found: String? = null
            if (file.firstOrNull() == 'd'.code.toByte()) {
                var at = 1
                while (found == null && file[at] != 'e'.code.toByte()) {
                    val keyEnd = end(file, at)
                    val valueEnd = end(file, keyEnd)
                    if (String(file, at, keyEnd - at, Charsets.ISO_8859_1) == "4:info" && file[keyEnd] == 'd'.code.toByte()) {
                        found = MessageDigest.getInstance("SHA-1").apply { update(file, keyEnd, valueEnd - keyEnd) }.digest()
                            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    }
                    at = valueEnd
                }
            }
            found
        } catch (_: IndexOutOfBoundsException) { null } catch (_: IllegalArgumentException) { null }

        /** Where the bencoded value that starts at [start] ends. */
        private fun end(data: ByteArray, start: Int, depth: Int = 0): Int {
            require(depth < 32)
            return when (val type = data[start].toInt().toChar()) {
                'i' -> indexOf(data, 'e', start) + 1
                'l', 'd' -> {
                    var at = start + 1
                    while (data[at] != 'e'.code.toByte()) at = end(data, at, depth + 1)
                    at + 1
                }
                else -> {
                    require(type.isDigit())
                    val colon = indexOf(data, ':', start)
                    val length = String(data, start, colon - start, Charsets.ISO_8859_1).toInt()
                    val next = colon + 1L + length
                    require(length >= 0 && next <= data.size)
                    next.toInt()
                }
            }
        }

        private fun indexOf(data: ByteArray, char: Char, from: Int): Int {
            for (i in from until data.size) if (data[i] == char.code.toByte()) return i
            throw IllegalArgumentException("Truncated")
        }
    }
}
