package com.nuvio.tv.core.network

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Keeps one service's login from reaching another. A stream's headers can hold a token or cookie for the
 * service that issued the link, and OkHttp drops only Authorization when a redirect leaves that host.
 *
 * Add as a network interceptor. Credentials must never cross an insecure redirect or a different
 * service boundary, even if the host name itself is unchanged.
 */
object CredentialRedirectGuard : Interceptor {
    private val credentialHeaders = setOf(
        "authorization", "proxy-authorization", "cookie", "x-plex-token", "x-emby-token",
        "x-emby-authorization", "x-mediabrowser-token", "x-api-key", "api-key", "apikey",
        "x-auth-token", "x-access-token", "trakt-api-key"
    )

    fun isCredential(name: String): Boolean = name.lowercase() in credentialHeaders

    /** Same origin, or HTTPS hosts of one registered domain on the same port (e.g. a trusted CDN). */
    fun isSameService(first: HttpUrl, second: HttpUrl): Boolean {
        if (first.scheme != second.scheme || first.port != second.port) return false
        if (first.host == second.host) return true
        if (!first.isHttps) return false
        // Without the public suffix list, treat them as different and keep the login back.
        return runCatching {
            first.topPrivateDomain()?.let { it == second.topPrivateDomain() } ?: false
        }.getOrDefault(false)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val original = chain.call().request()
        if (isSameService(original.url, request.url)) return chain.proceed(request)
        val leaked = request.headers.names().filter(::isCredential)
        if (leaked.isEmpty()) return chain.proceed(request)
        return chain.proceed(request.newBuilder().apply { leaked.forEach { removeHeader(it) } }.build())
    }
}
