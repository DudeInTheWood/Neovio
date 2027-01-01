package com.nuvio.tv.core.server

import com.nuvio.tv.core.searchsources.SearchSourceKind
import fi.iki.elonen.NanoHTTPD
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** How a change asked for on the phone went, as a message in the app's language. */
@Serializable
data class SearchSourceOutcome(val ok: Boolean, val message: String)

/** A source as the phone sees it: never with its key. */
@Serializable
data class PhoneSearchSource(val id: String, val name: String, val detail: String)

/** What the phone page may do. Implemented by the sources screen while its QR code is shown. */
interface SearchSourcesPhoneSetup {
    fun sources(): List<PhoneSearchSource>
    fun import(link: String): SearchSourceOutcome
    fun addServer(kind: SearchSourceKind, url: String, apiKey: String): SearchSourceOutcome
    fun remove(id: String): SearchSourceOutcome
    /** For a request without the QR code's token, or one that cannot be read. */
    fun refused(): SearchSourceOutcome
}

/**
 * Lets a phone on the same network add search sources. Every request needs the random token from the
 * QR code, so only someone who can see the TV screen gets in.
 */
class SearchSourcesConfigServer(
    private val setup: SearchSourcesPhoneSetup,
    private val page: () -> String,
    port: Int
) : NanoHTTPD(port) {
    val token: String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun serve(session: IHTTPSession): Response {
        // The page holds no data; it reads the token from the QR code's link.
        if (session.method == Method.GET && session.uri == "/") {
            return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", page())
        }
        // Read the whole body before any answer: an unread body would corrupt the next request on this connection.
        val body = read(session) ?: return answer(setup.refused(), Response.Status.BAD_REQUEST).apply { closeConnection(true) }
        val given = session.headers[TOKEN_HEADER]
        if (given == null || !MessageDigest.isEqual(given.toByteArray(), token.toByteArray())) {
            return answer(setup.refused(), Response.Status.FORBIDDEN)
        }
        if (session.method == Method.GET && session.uri == "/api/sources") {
            return newFixedLengthResponse(Response.Status.OK, JSON, json.encodeToString(setup.sources()))
        }
        val input = runCatching { json.decodeFromString<Input>(body) }.getOrNull()
        if (session.method != Method.POST || input == null) return answer(setup.refused(), Response.Status.BAD_REQUEST)
        return when (session.uri) {
            "/api/import" -> answer(setup.import(input.link))
            "/api/server" -> when (input.kind) {
                SearchSourceKind.JACKETT, SearchSourceKind.PROWLARR -> answer(setup.addServer(input.kind, input.url, input.key))
                else -> answer(setup.refused(), Response.Status.BAD_REQUEST)
            }
            "/api/remove" -> answer(setup.remove(input.id))
            else -> answer(setup.refused(), Response.Status.NOT_FOUND)
        }
    }

    private fun answer(outcome: SearchSourceOutcome, status: Response.Status = Response.Status.OK) =
        newFixedLengthResponse(status, JSON, json.encodeToString(outcome))

    /** Null when the body is too large to read. */
    private fun read(session: IHTTPSession): String? {
        val length = session.headers["content-length"]?.toIntOrNull() ?: return ""
        if (length !in 0..MAX_BODY) return null
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = session.inputStream.read(buffer, offset, length - offset)
            if (read <= 0) break
            offset += read
        }
        return String(buffer, 0, offset, Charsets.UTF_8)
    }

    @Serializable
    private data class Input(val link: String = "", val kind: SearchSourceKind? = null, val url: String = "",
        val key: String = "", val id: String = "")

    companion object {
        const val TOKEN_HEADER = "x-setup-token"
        private const val JSON = "application/json; charset=utf-8"
        private const val MAX_BODY = 16 * 1024
        private const val FIRST_PORT = 8120

        fun startOnAvailablePort(setup: SearchSourcesPhoneSetup, page: () -> String): SearchSourcesConfigServer? =
            (FIRST_PORT until FIRST_PORT + 10).firstNotNullOfOrNull { port ->
                // A port in use fails to start: the next one is tried.
                runCatching { SearchSourcesConfigServer(setup, page, port).apply { start(SOCKET_READ_TIMEOUT, false) } }.getOrNull()
            }
    }
}
